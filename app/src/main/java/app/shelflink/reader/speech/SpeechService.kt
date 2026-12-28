package app.shelflink.reader.speech

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.AudioAttributesCompat
import androidx.media.AudioFocusRequestCompat
import androidx.media.AudioManagerCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import app.shelflink.reader.R
import app.shelflink.reader.ShelfLinkApp
import app.shelflink.reader.reading.ReaderActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the app running while a book is read aloud, with controls in the notification, on the lock
 * screen and on headphones.
 */
class SpeechService : Service() {

    private val player get() = (application as ShelfLinkApp).speech
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audio by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
    private lateinit var session: MediaSessionCompat
    private var hasFocus = false
    private var resumeOnFocus = false
    private var shown: Pair<SpeechStatus, String>? = null

    private val focusRequest by lazy {
        AudioFocusRequestCompat.Builder(AudioManagerCompat.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributesCompat.Builder()
                    .setUsage(AudioAttributesCompat.USAGE_MEDIA)
                    .setContentType(AudioAttributesCompat.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener(::onFocusChange)
            .build()
    }

    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = player.pause()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManager.IMPORTANCE_LOW)
                .setName(getString(R.string.read_aloud))
                .build()
        )
        session = MediaSessionCompat(this, "ShelfLink").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = player.play()
                override fun onPause() = player.pause()
                override fun onStop() = player.stop()
                override fun onSkipToNext() = player.next()
                override fun onSkipToPrevious() = player.previous()
            })
            isActive = true
        }
        ContextCompat.registerReceiver(
            this, unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        scope.launch {
            player.state.collect { state ->
                if (state == null) stopSelf() else if (state.status != SpeechStatus.PREPARING) show(state)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android closes the app if this isn't called soon, even when there's nothing to read any more.
        val state = player.state.value
        ServiceCompat.startForeground(this, NOTIFICATION, notification(state), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        if (state == null) stopSelf() else MediaButtonReceiver.handleIntent(session, intent)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        unregisterReceiver(unplugged)
        AudioManagerCompat.abandonAudioFocusRequest(audio, focusRequest)
        session.release()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Swiping the app away while it's paused means that listening is over.
        if (player.state.value?.status != SpeechStatus.PLAYING) player.stop()
    }

    private fun show(state: SpeechState) {
        val playing = state.status == SpeechStatus.PLAYING
        if (playing && !hasFocus) {
            hasFocus = AudioManagerCompat.requestAudioFocus(audio, focusRequest) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        // Each sentence changes the state, but not what the notification says.
        val now = state.status to state.book.id
        if (shown == now) return
        shown = now
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, state.book.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, state.book.author)
                .build()
        )
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setState(
                    if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f,
                )
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
                )
                .build()
        )
        ServiceCompat.startForeground(this, NOTIFICATION, notification(state), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
    }

    private fun notification(state: SpeechState?): Notification {
        fun button(action: Long) = MediaButtonReceiver.buildMediaButtonPendingIntent(this, action)
        val playing = state?.status == SpeechStatus.PLAYING
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(state?.book?.title)
            .setContentText(getString(R.string.read_aloud))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setDeleteIntent(button(PlaybackStateCompat.ACTION_STOP))
            .addAction(android.R.drawable.ic_media_previous, getString(R.string.previous_sentence), button(PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS))
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                getString(if (playing) R.string.pause else R.string.play),
                button(if (playing) PlaybackStateCompat.ACTION_PAUSE else PlaybackStateCompat.ACTION_PLAY),
            )
            .addAction(android.R.drawable.ic_media_next, getString(R.string.next_sentence), button(PlaybackStateCompat.ACTION_SKIP_TO_NEXT))
            .setStyle(MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
        if (state != null) {
            builder.setContentIntent(
                PendingIntent.getActivity(
                    this, 0,
                    ReaderActivity.intent(this, state.book.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            )
        }
        return builder.build()
    }

    private fun onFocusChange(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnFocus) {
                resumeOnFocus = false
                player.play()
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                hasFocus = false
                player.pause()
            }
            // A call or a spoken direction. Go on afterwards, if it was reading before.
            else -> {
                resumeOnFocus = player.state.value?.status == SpeechStatus.PLAYING
                player.pause()
            }
        }
    }

    companion object {
        private const val CHANNEL = "read-aloud"
        private const val NOTIFICATION = 1

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, SpeechService::class.java))
            } catch (e: IllegalStateException) {
                // The app went to the background in the meantime. Reading still works while it runs.
                Log.w("ShelfLink", "Can't keep reading in the background", e)
            }
        }
    }
}
