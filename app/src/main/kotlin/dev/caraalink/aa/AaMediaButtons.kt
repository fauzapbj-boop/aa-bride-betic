package dev.caraalink.aa

import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import dev.caraalink.diagnostics.DiagnosticLogger

/**
 * Steering-wheel media buttons, received and handed to the caller.
 *
 * The CarbitLink link carries **touch only** -- a real log from the head unit shows zero key
 * events across a whole session, while the unit's own `bluetoothPolicy` was 0 and its BT address
 * empty. The buttons therefore cannot arrive over USB; if the head unit forwards them at all it is
 * over Bluetooth (AVRCP) to the phone. And since this app is the thing playing Android Auto's audio
 * (see [AaAudioPlayer]), Android routes media buttons here -- where, without a session, they were
 * simply dropped: the wheel's Next did nothing.
 *
 * This holds one active [MediaSession] for the length of a car session and reports each press
 * through [onKey]. It is released with the session, so it never takes media buttons away from other
 * apps while the bridge is idle.
 *
 * [SUPPORTED_KEYCODES] is also what gets advertised to Android Auto in
 * `InputSourceService.keycodes_supported`: AA discards a key event it was not told to expect.
 */
class AaMediaButtons(
    private val context: Context,
    private val logger: DiagnosticLogger,
    private val onKey: (Int) -> Unit,
) {

    companion object {
        val SUPPORTED_KEYCODES = intArrayOf(
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE,
        )

        @Volatile private var activeInstance: AaMediaButtons? = null

        /** Re-asserts our MediaSession as active so WebView audio does not steal AVRCP steering-wheel keys. */
        fun refreshIfActive() {
            activeInstance?.refreshActive()
        }
    }

    private val main = Handler(Looper.getMainLooper())

    @Volatile private var session: MediaSession? = null

    private fun activePlaybackState(): PlaybackState =
        PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or
                    PlaybackState.ACTION_SKIP_TO_PREVIOUS,
            )
            .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
            .build()

    fun start() {
        activeInstance = this
        main.post {
            if (session != null) return@post
            runCatching {
                val s = MediaSession(context, "aabridge-media-buttons")
                s.setCallback(callback, main)
                s.setMetadata(
                    MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE, "Android Auto")
                        .build(),
                )
                // The actions advertised over AVRCP. Without them some head units send nothing at
                // all: they only offer the transport controls the phone says it has.
                s.setPlaybackState(activePlaybackState())
                s.isActive = true
                session = s
                logger.log("media buttons: listening")
            }.onFailure { logger.log("media buttons: could not start: $it") }
        }
    }

    fun refreshActive() {
        main.post {
            val s = session ?: return@post
            runCatching {
                s.setPlaybackState(activePlaybackState())
                s.isActive = true
            }
        }
    }

    fun release() {
        if (activeInstance === this) activeInstance = null
        main.post {
            val s = session ?: return@post
            session = null
            runCatching {
                s.isActive = false
                s.release()
            }
            logger.log("media buttons: released")
        }
    }

    private fun forward(keycode: Int, source: String) {
        logger.log("media button $source -> key $keycode")
        onKey(keycode)
    }

    private val callback = object : MediaSession.Callback() {
        override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
            val event: KeyEvent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
            } else {
                @Suppress("DEPRECATION")
                mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
            }
            if (event == null) return false
            val keycode = when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> KeyEvent.KEYCODE_MEDIA_NEXT
                KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                KeyEvent.KEYCODE_MEDIA_PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
                KeyEvent.KEYCODE_MEDIA_PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
                else -> return false
            }
            // One press, one action: the first DOWN only, never the auto-repeat or the UP.
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                forward(keycode, "key ${event.keyCode}")
            }
            return true
        }

        // Some Bluetooth stacks deliver AVRCP as transport calls rather than key events.
        override fun onSkipToNext() = forward(KeyEvent.KEYCODE_MEDIA_NEXT, "skipToNext")
        override fun onSkipToPrevious() = forward(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "skipToPrevious")
        override fun onPlay() = forward(KeyEvent.KEYCODE_MEDIA_PLAY, "play")
        override fun onPause() = forward(KeyEvent.KEYCODE_MEDIA_PAUSE, "pause")
    }
}
