package com.choflix.clock.data

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import androidx.core.app.NotificationManagerCompat
import com.choflix.clock.service.MediaListener
import kotlinx.coroutines.flow.MutableStateFlow

/** 지금 재생 중인 곡. remote 면 크롬캐스트(구글TV)로 보내고 있는 중 — 볼륨도 TV 쪽 볼륨이다. */
data class Track(
    val title: String,
    val artist: String,
    val album: String,
    val art: Bitmap?,
    val playing: Boolean,
    val app: String,
    val remote: Boolean,
    val volume: Int,
    val maxVolume: Int,
)

/**
 * 폰에서 도는 음악 앱(애플뮤직 등)의 '지금 재생 중'을 읽고 조작한다. 안드로이드 표준 미디어 세션을
 * 쓰는데, 다른 앱의 세션을 보려면 사용자가 이 앱에 '알림 접근'을 허용해 줘야 한다([MediaListener]).
 * 애플뮤직이 TV로 캐스트 중이어도 세션은 폰에 남아 있어 그대로 조작된다.
 */
object NowPlaying {
    const val APPLE_MUSIC = "com.apple.android.music"

    val track = MutableStateFlow<Track?>(null)
    private var controller: MediaController? = null
    private var manager: MediaSessionManager? = null

    fun hasAccess(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onAudioInfoChanged(info: MediaController.PlaybackInfo) = publish()
        override fun onSessionDestroyed() {
            controller?.unregisterCallback(this)
            controller = null
            track.value = null
        }
    }

    /** 세션 목록을 듣기 시작한다. 권한이 없으면 아무것도 안 한다(메인 스레드에서 부를 것). */
    fun start(context: Context) {
        if (manager != null || !hasAccess(context)) return
        val m = context.getSystemService(MediaSessionManager::class.java) ?: return
        val comp = ComponentName(context, MediaListener::class.java)
        runCatching {
            m.addOnActiveSessionsChangedListener(sessionsChanged, comp)
            manager = m
            pick(m.getActiveSessions(comp))
        }
    }

    fun stop() {
        manager?.removeOnActiveSessionsChangedListener(sessionsChanged)
        manager = null
    }

    /** 애플뮤직을 먼저, 없으면 재생 중인 것, 그것도 없으면 맨 앞 세션. */
    private fun pick(list: List<MediaController>) {
        val c = list.firstOrNull { it.packageName == APPLE_MUSIC }
            ?: list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: list.firstOrNull()
        if (c?.sessionToken == controller?.sessionToken) return publish()
        controller?.unregisterCallback(callback)
        controller = c
        c?.registerCallback(callback)
        publish()
    }

    private fun publish() {
        val c = controller ?: run { track.value = null; return }
        val md = c.metadata
        val info = c.playbackInfo
        track.value = Track(
            title = md?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(),
            artist = (md?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)).orEmpty(),
            album = md?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
            art = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART),
            playing = c.playbackState?.state == PlaybackState.STATE_PLAYING,
            app = c.packageName,
            remote = info?.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE,
            volume = info?.currentVolume ?: 0,
            maxVolume = info?.maxVolume ?: 0,
        )
    }

    fun playPause() {
        val t = controller?.transportControls ?: return
        if (track.value?.playing == true) t.pause() else t.play()
    }

    /** 지금 재생 중인 앱의 '재생 중' 화면을 연다(앱이 세션에 걸어 둔 화면). 못 열면 false. */
    fun openPlayer(): Boolean {
        val pi = controller?.sessionActivity ?: return false
        return runCatching { pi.send() }.isSuccess
    }

    fun pause() { controller?.transportControls?.pause() }

    fun next() { controller?.transportControls?.skipToNext() }
    fun previous() { controller?.transportControls?.skipToPrevious() }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var pendingVolume = -1
    private var pendingAt = 0L

    /**
     * 볼륨 1단위. 캐스트 중이면 TV(스피커) 볼륨이 움직인다. 한 칸 올리기(adjustVolume)는 앱이 정한 폭
     * (애플뮤직 캐스트는 5% 남짓)으로 움직여 값을 직접 정한다. 빨리 여러 번 누르면 세션 값이 늦게
     * 따라오므로 방금 정한 값에서 이어 센다.
     */
    fun volume(context: Context, up: Boolean) {
        val c = controller ?: return
        // 캐스트 중이고 셋탑 리모컨이 있으면 셋탑 볼륨 키로 — 캐스트 세션 볼륨은 20단계(5%)라 1% 씩 못 움직인다.
        // 연결이 안 되면 세션 볼륨으로 물러선다.
        val settings = Settings(context)
        if (c.playbackInfo?.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE && settings.tvPaired) {
            TvRemote.volumeKey(context, settings, up) { ok -> if (!ok) handler.post { sessionVolume(up) } }
            return
        }
        sessionVolume(up)
    }

    private fun sessionVolume(up: Boolean) {
        val c = controller ?: return
        val info = c.playbackInfo ?: return
        if (info.volumeControl == android.media.VolumeProvider.VOLUME_CONTROL_FIXED || info.maxVolume <= 0) {
            c.adjustVolume(if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, 0)
            return
        }
        val now = System.currentTimeMillis()
        val base = if (pendingVolume >= 0 && now - pendingAt < 1500) pendingVolume else info.currentVolume
        val v = (base + if (up) 1 else -1).coerceIn(0, info.maxVolume)
        pendingVolume = v
        pendingAt = now
        c.setVolumeTo(v, 0)
        track.value = track.value?.copy(volume = v)
    }
}
