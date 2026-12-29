package app.shelflink.reader.reading

import android.content.ActivityNotFoundException
import android.content.Intent
import android.text.format.DateFormat
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shelflink.reader.R
import app.shelflink.reader.speech.SpeechPlayer
import app.shelflink.reader.speech.SpeechProblem
import app.shelflink.reader.speech.SpeechState
import app.shelflink.reader.speech.SpeechStatus
import app.shelflink.reader.ui.ChoiceRow
import app.shelflink.reader.ui.SectionTitle
import app.shelflink.reader.ui.SheetBars
import java.util.Date
import kotlin.math.roundToInt

@Composable
fun SpeechBar(state: SpeechState, player: SpeechPlayer, hasBarsBelow: Boolean, onMore: () -> Unit) {
    val buttons = @Composable {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onMore) { Icon(Icons.Filled.Tune, stringResource(R.string.voice_settings)) }
            IconButton(onClick = player::previous) { Icon(Icons.Filled.SkipPrevious, stringResource(R.string.previous_sentence)) }
            when (state.status) {
                SpeechStatus.PREPARING -> CircularProgressIndicator(Modifier.padding(10.dp).size(28.dp))
                SpeechStatus.PLAYING -> FilledIconButton(onClick = player::pause) { Icon(Icons.Filled.Pause, stringResource(R.string.pause)) }
                SpeechStatus.PAUSED -> FilledIconButton(onClick = player::play) { Icon(Icons.Filled.PlayArrow, stringResource(R.string.play)) }
            }
            IconButton(onClick = player::next) { Icon(Icons.Filled.SkipNext, stringResource(R.string.next_sentence)) }
            IconButton(onClick = player::stop) { Icon(Icons.Filled.Close, stringResource(R.string.stop_reading)) }
        }
    }
    if (hasBarsBelow) {
        Surface(
            Modifier.padding(bottom = 12.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 4.dp,
            content = buttons,
        )
    } else {
        FloatingBar(buttons)
    }
}

@Composable
fun SpeechSheet(model: ReaderViewModel, onClose: () -> Unit) {
    val settings by model.settings.collectAsStateWithLifecycle()
    val state by model.speech.collectAsStateWithLifecycle()
    val voices = remember { model.voices() }
    val speech = settings.speech

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SheetBars()
        Column(Modifier.fillMaxHeight(0.75f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Rate(stringResource(R.string.speed), speech.speed, 0.5f..3f) { value ->
                model.updateSettings { it.copy(speech = it.speech.copy(speed = value)) }
            }
            Rate(stringResource(R.string.pitch), speech.pitch, 0.5f..1.5f) { value ->
                model.updateSettings { it.copy(speech = it.speech.copy(pitch = value)) }
            }

            SectionTitle(stringResource(R.string.sleep_timer))
            val until = state?.sleepAt
            val context = LocalContext.current
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(until == null, onClick = { model.player().sleepAfter(null) }, label = { Text(stringResource(R.string.off)) })
                for (minutes in listOf(5, 10, 15, 30, 45, 60)) {
                    FilterChip(
                        selected = false,
                        onClick = { model.player().sleepAfter(minutes) },
                        label = { Text(stringResource(R.string.minutes, minutes)) },
                    )
                }
            }
            if (until != null) {
                Text(
                    stringResource(R.string.stops_at, DateFormat.getTimeFormat(context).format(Date(until))),
                    Modifier.padding(20.dp, 6.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionTitle(stringResource(R.string.voice))
            ChoiceRow(stringResource(R.string.voice_default), speech.voice == null || voices.none { it.name == speech.voice }) {
                model.updateSettings { it.copy(speech = it.speech.copy(voice = null)) }
            }
            for (voice in voices) {
                val detail = if (voice.needsConnection) stringResource(R.string.voice_online) else null
                ChoiceRow(voice.label, speech.voice == voice.name, detail) {
                    model.updateSettings { it.copy(speech = it.speech.copy(voice = voice.name)) }
                }
            }
            PhoneVoicesButton()
        }
    }
}

/** Changes when the finger is lifted, because each change makes the voice start its sentence again. */
@Composable
private fun Rate(title: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    var dragged by remember(value) { mutableFloatStateOf(value) }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Text(title, Modifier.weight(1f))
            Text(stringResource(R.string.times, "%.1f".format(dragged)), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            dragged,
            onValueChange = { dragged = (it * 10).roundToInt() / 10f },
            onValueChangeFinished = { onChange(dragged) },
            valueRange = range,
            modifier = Modifier.semantics { contentDescription = title },
        )
    }
}

@Composable
private fun PhoneVoicesButton() {
    val context = LocalContext.current
    var isMissing by remember { mutableStateOf(false) }
    if (!isMissing) {
        TextButton(
            onClick = {
                try {
                    context.startActivity(Intent("com.android.settings.TTS_SETTINGS"))
                } catch (e: ActivityNotFoundException) {
                    isMissing = true
                }
            },
            Modifier.padding(start = 8.dp),
        ) { Text(stringResource(R.string.phone_voices)) }
    }
}

@Composable
fun SpeechProblemDialog(model: ReaderViewModel) {
    val problem by model.speechProblem.collectAsStateWithLifecycle()
    val shown = problem ?: return
    AlertDialog(
        onDismissRequest = model.player()::problemShown,
        title = { Text(stringResource(R.string.read_aloud)) },
        text = {
            Text(
                stringResource(
                    when (shown) {
                        SpeechProblem.NO_ENGINE -> R.string.speech_no_engine
                        SpeechProblem.NO_VOICE -> R.string.speech_no_voice
                        SpeechProblem.NO_TEXT -> R.string.speech_no_text
                        SpeechProblem.FAILED -> R.string.speech_failed
                    }
                )
            )
        },
        confirmButton = { TextButton(onClick = model.player()::problemShown) { Text(stringResource(R.string.ok)) } },
        dismissButton = { if (shown != SpeechProblem.NO_TEXT) PhoneVoicesButton() },
    )
}
