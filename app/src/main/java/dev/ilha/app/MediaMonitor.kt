package dev.ilha.app

import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import dev.ilha.core.ActivityKind

/**
 * Follows the app that is playing and offers play, pause and skip.
 * Needs the notification access the app already asks for: it is what lets a listener read media sessions.
 */
class MediaMonitor(
    private val context: Context,
    listener: ComponentName,
    private val onChange: (IslandContent?) -> Unit,
) {
    private val manager = context.getSystemService(MediaSessionManager::class.java)
    private var controller: MediaController? = null

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list.orEmpty()) }
    private val component = listener

    fun start() {
        runCatching {
            manager.addOnActiveSessionsChangedListener(sessionsListener, component)
            pick(manager.getActiveSessions(component))
        }
    }

    fun stop() {
        runCatching { manager.removeOnActiveSessionsChangedListener(sessionsListener) }
        controller?.unregisterCallback(callback)
        controller = null
    }

    private fun pick(list: List<MediaController>) {
        // Prefer one that is playing; otherwise the most recent one.
        val next = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
        if (next?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = next
            next?.registerCallback(callback)
        }
        publish()
    }

    private fun publish() {
        val c = controller
        val playing = c?.playbackState?.state == PlaybackState.STATE_PLAYING
        val meta = c?.metadata
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
        if (c == null || !playing || title.isNullOrBlank()) {
            onChange(null)
            return
        }
        val art = meta.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
        val artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
        onChange(
            IslandContent(
                id = MUSIC_ID,
                kind = ActivityKind.MUSIC,
                title = title,
                subtitle = artist,
                icon = art?.let { BitmapDrawable(context.resources, it) },
                media = MediaInfo(
                    playing = true,
                    previous = { c.transportControls.skipToPrevious() },
                    playPause = { c.transportControls.pause() },
                    next = { c.transportControls.skipToNext() },
                ),
                open = c.sessionActivity,
            ),
        )
    }

    companion object {
        const val MUSIC_ID = "music"
    }
}
