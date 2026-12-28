package app.shelflink.reader.speech

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import app.shelflink.reader.data.SpeechSettings
import kotlinx.coroutines.CompletableDeferred
import java.util.Locale

/** A voice that the phone can speak with. */
data class VoiceChoice(val name: String, val label: String, val needsConnection: Boolean)

/** Speaks with the engine that is chosen in the phone's settings. */
class PhoneSpeechEngine(private val context: Context) : SpeechEngine {

    private val main = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private var listener: SpeechEngine.Listener? = null

    override suspend fun prepare(language: String?, settings: SpeechSettings, listener: SpeechEngine.Listener): SpeechProblem? {
        this.listener = listener
        val engine = engine ?: connect()?.also { engine = it } ?: return SpeechProblem.NO_ENGINE
        val locale = locale(language)
        if (engine.setLanguage(locale) < TextToSpeech.LANG_AVAILABLE) return SpeechProblem.NO_VOICE
        // A voice for another language would read this book with the wrong sounds.
        voices().find { it.name == settings.voice && it.locale.language == locale.language }?.let { engine.voice = it }
        engine.setSpeechRate(settings.speed)
        engine.setPitch(settings.pitch)
        return null
    }

    /** The voices for a language. Empty until the engine has been used. */
    fun voicesFor(language: String?): List<VoiceChoice> {
        val wanted = locale(language).language
        return voices().filter { it.locale.language == wanted }
            .sortedWith(compareBy({ it.isNetworkConnectionRequired }, { it.locale.displayCountry }, { it.name }))
            .groupBy { it.locale }
            .flatMap { (locale, voices) ->
                voices.mapIndexed { index, voice ->
                    VoiceChoice(voice.name, "${locale.displayName} ${index + 1}", voice.isNetworkConnectionRequired)
                }
            }
    }

    override fun speak(id: String, text: String, now: Boolean) {
        val mode = if (now) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        val result = engine?.speak(text.take(TextToSpeech.getMaxSpeechInputLength()), mode, Bundle(), id)
        if (result != TextToSpeech.SUCCESS) main.post { listener?.onError(id) }
    }

    override fun stop() {
        engine?.stop()
    }

    override fun close() {
        engine?.shutdown()
        engine = null
    }

    private suspend fun connect(): TextToSpeech? {
        val ready = CompletableDeferred<Boolean>()
        val engine = TextToSpeech(context) { ready.complete(it == TextToSpeech.SUCCESS) }
        if (!ready.await()) {
            engine.shutdown()
            return null
        }
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {
                main.post { listener?.onStart(id) }
            }

            override fun onDone(id: String) {
                main.post { listener?.onDone(id) }
            }

            @Deprecated("Replaced by the one with an error code", ReplaceWith(""))
            override fun onError(id: String) {
                main.post { listener?.onError(id) }
            }
        })
        return engine
    }

    // Some engines fail here when they are being updated.
    private fun voices() = runCatching { engine?.voices.orEmpty().filterNotNull() }.getOrDefault(emptyList())

    private fun locale(language: String?): Locale =
        language?.let(Locale::forLanguageTag)?.takeIf { it.language.isNotEmpty() && it.language != "und" } ?: Locale.getDefault()
}
