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
        handler.removeCallbacks(gone)
        goneSoon = false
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

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var goneSoon = false
    private val gone = Runnable { goneSoon = false; onChange(null) }

    private fun publish() {
        val c = controller
        val pb = c?.playbackState
        val playing = pb?.state == PlaybackState.STATE_PLAYING
        val paused = pb?.state == PlaybackState.STATE_PAUSED
        val meta = c?.metadata
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
        // A stopped or empty player shows nothing. A paused one is kept, so the pause can be shown.
        if (c == null || pb == null || (!playing && !paused) || title.isNullOrBlank()) {
            // Players briefly report "nothing" between songs or while buffering. Wait a moment before believing it,
            // or the island would fold away and come back each time.
            if (!goneSoon) {
                goneSoon = true
                handler.postDelayed(gone, GONE_DELAY_MS)
            }
            return
        }
        handler.removeCallbacks(gone)
        goneSoon = false
        val art = meta.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: artFromUri(meta)
        val artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
        onChange(
            IslandContent(
                id = MUSIC_ID,
                kind = ActivityKind.MUSIC,
                title = title,
                subtitle = artist,
                icon = art?.let { BitmapDrawable(context.resources, it) },
                accent = art?.let { CoverColor.of(it) },
                artKey = art?.let { System.identityHashCode(it) },
                media = MediaInfo(
                    playing = playing,
                    previous = { c.transportControls.skipToPrevious() },
                    // Read at the moment of the touch, not when this was built: the state may have changed since.
                    playPause = {
                        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
                    },
                    next = { c.transportControls.skipToNext() },
                    seekTo = { ms -> c.transportControls.seekTo(ms) },
                    positionMs = pb.position,
                    reportedAtMs = pb.lastPositionUpdateTime,
                    speed = if (playing) pb.playbackSpeed else 0f,
                    durationMs = meta.getLong(MediaMetadata.METADATA_KEY_DURATION),
                ),
                open = c.sessionActivity,
            ),
        )
    }

    // Spotify and others give the cover as an address, not a bitmap. Local content addresses only: no network.
    private var uriKey: String? = null
    private var uriBitmap: android.graphics.Bitmap? = null

    private fun artFromUri(meta: MediaMetadata): android.graphics.Bitmap? {
        val s = meta.getString(MediaMetadata.METADATA_KEY_ART_URI) ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
            ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI) ?: return null
        if (s == uriKey) return uriBitmap
        uriKey = s
        uriBitmap = runCatching {
            val u = android.net.Uri.parse(s)
            if (u.scheme != "content" && u.scheme != "file") null
            else context.contentResolver.openInputStream(u)?.use { android.graphics.BitmapFactory.decodeStream(it) }
        }.getOrNull()
        return uriBitmap
    }

    companion object {
        const val MUSIC_ID = "music"
        private const val GONE_DELAY_MS = 800L
    }
}
