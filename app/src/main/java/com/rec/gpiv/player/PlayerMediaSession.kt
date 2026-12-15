package com.rec.gpiv.player

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build

/** Routes Android media controls to the same actions as the player UI. */
internal class PlayerMediaSession(
    context: Context,
    private val onTogglePlayPause: () -> Unit,
    private val onNextFile: () -> Unit,
    private val onPreviousFile: () -> Unit
) {
    private var playing = false

    @Suppress("DEPRECATION")
    private val session = MediaSession(context, "GPIV").apply {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
        }
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() {
                if (!playing) onTogglePlayPause()
            }

            override fun onPause() {
                if (playing) onTogglePlayPause()
            }

            override fun onSkipToNext() = onNextFile()

            override fun onSkipToPrevious() = onPreviousFile()
        })
    }

    fun update(filename: String?, playing: Boolean) {
        this.playing = playing
        val state = when {
            filename == null -> PlaybackState.STATE_NONE
            playing -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        session.setMetadata(filename?.let {
            MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, it).build()
        })
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS
                )
                .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, if (playing) 1f else 0f)
                .build()
        )
        // Keep the session available for Play after pausing with the screen off.
        session.isActive = filename != null
    }

    fun release() = session.release()
}
