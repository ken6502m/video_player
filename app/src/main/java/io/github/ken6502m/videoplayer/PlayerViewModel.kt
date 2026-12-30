package io.github.ken6502m.videoplayer

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Screen { LIST, PLAYER, SETTINGS, FOLDER_PICKER }

/** 화면에 보이는 재생 상태 */
data class NowPlaying(
    val item: MediaItem,
    /** 버퍼링 중에도 true */
    val playing: Boolean,
    val duration: Long,
    val repeatMode: Int,
    val shuffle: Boolean,
) {
    /** 재생 중인 동영상이 있는 폴더 */
    val folder: File? = videoFile(item.mediaId)?.parentFile
}

/** [Video.id] 가 가리키는 파일 */
private fun videoFile(id: String) = Uri.parse(id).path?.let(::File)

@OptIn(UnstableApi::class)
class PlayerViewModel(app: Application) : AndroidViewModel(app), Player.Listener {
    val settings = AppSettings(app)

    var screen by mutableStateOf(Screen.LIST)
        private set
    var hasAccess by mutableStateOf(false)
        private set

    /** 목록에 보이는 폴더. null 이면 저장소(내장/SD) 선택 목록 */
    var folder by mutableStateOf<File?>(settings.defaultFolder)
        private set
    var storages by mutableStateOf(findStorages(app))
        private set
    var listing by mutableStateOf<Listing?>(null)
        private set
    var now by mutableStateOf<NowPlaying?>(null)
        private set
    var position by mutableLongStateOf(0)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var showSubtitles by mutableStateOf(settings.subtitles)
        private set

    /** 동영상 옆에 있는 자막 파일의 내용 */
    var subtitle by mutableStateOf<List<SubtitleCue>>(emptyList())
        private set

    /** 세로로 찍은 동영상인지. 아직 모르면 null */
    var portrait by mutableStateOf<Boolean?>(null)
        private set

    private var listJob: Job? = null
    private var subtitleJob: Job? = null
    private var restored = false
    private var savedAt = 0L

    /** 직접 고르지 않고 앞 동영상에 이어서 넘어온 동영상인지 */
    private var continued = false
    private var skipping = false

    /** 한 편도 재생하지 못한 채 연달아 건너뛴 횟수 */
    private var skips = 0
    private var exitHintAt = Long.MIN_VALUE / 2

    /** 기기의 디코더를 먼저 쓰고, 지원하지 않는 형식(10비트 HEVC, DTS 등)만 FFmpeg 으로 재생한다. */
    val player: ExoPlayer = ExoPlayer.Builder(
        app,
        NextRenderersFactory(app)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true),
    )
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            true,
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    init {
        player.repeatMode = settings.repeatMode
        player.shuffleModeEnabled = settings.shuffle
        player.addListener(this)
        applySubtitles()
    }

    override fun onCleared() {
        savePosition()
        player.release()
    }

    /** 액티비티가 화면에 나타날 때마다 호출 */
    fun onResume(access: Boolean) {
        hasAccess = access
        if (!access) return
        restoreLast()
        if (screen == Screen.LIST) showFolder(folder)
    }

    /** 처음 시작할 때 마지막에 보던 폴더를 열고, 보던 동영상을 멈춘 상태로 준비한다. */
    private fun restoreLast() {
        if (restored) return
        restored = true
        val id = settings.lastVideo ?: return
        val dir = videoFile(id)?.takeIf { it.isFile }?.parentFile ?: return
        showFolder(dir)
        viewModelScope.launch {
            val videos = withContext(Dispatchers.IO) { listFolder(dir) }.videos
            if (player.mediaItemCount == 0 && videos.any { it.id == id }) load(videos, id)
        }
    }

    // ---------- 재생 ----------

    /** 고른 동영상을 보던 위치부터 재생하고, 끝나면 같은 폴더의 다음 동영상으로 이어진다. */
    fun play(video: Video) {
        val videos = listing?.videos ?: return
        savePosition()
        val start = load(videos, video.id)
        if (start > 0) toast("${formatTime(start)}부터 이어서 재생")
        openPlayer()
    }

    private fun load(videos: List<Video>, id: String): Long {
        val start = settings.positionOf(id)
        player.setMediaItems(videos.map(Video::toMediaItem), videos.indexOfFirst { it.id == id }, start)
        player.prepare()
        return start
    }

    /** 전체 화면으로 재생한다. */
    fun openPlayer() {
        screen = Screen.PLAYER
        resume()
    }

    private fun resume() {
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
        player.play()
    }

    fun togglePlay() = if (now?.playing == true) pause() else resume()

    fun pause() {
        endScrub()
        player.pause()
        savePosition()
    }

    fun previous() = move { seekToPrevious() }
    fun next() = move { seekToNext() }

    /** 재생할 수 없는 동영상에서 멈춰 있었더라도 옮겨 간 뒤에는 재생되게 한다. */
    private fun move(seek: Player.() -> Unit) {
        player.seek()
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
    }

    fun toggleShuffle() {
        player.shuffleModeEnabled = !player.shuffleModeEnabled
        settings.shuffle = player.shuffleModeEnabled
    }

    fun seekTo(ms: Long) {
        player.seekTo(ms)
        position = ms
    }

    /** 화면을 드래그해서 장면을 찾는 동안의 시작 위치. 드래그 중이 아니면 null */
    var scrubFrom by mutableStateOf<Long?>(null)
        private set

    fun startScrub() {
        if (now?.duration?.let { it > 0 } != true) return
        scrubFrom = player.currentPosition
        player.isScrubbingModeEnabled = true // 재생을 멈추고 옮긴 자리의 장면만 빠르게 보여 준다.
    }

    /** 시작 위치에서 [ms] 만큼 떨어진 장면을 보여 준다. 끝까지 끌어도 다음 동영상으로 넘어가지는 않는다. */
    fun scrubBy(ms: Long) {
        val from = scrubFrom ?: return
        seekTo((from + ms).coerceIn(0, (player.duration - 1000).coerceAtLeast(0)))
    }

    fun endScrub() {
        if (scrubFrom == null) return
        scrubFrom = null
        player.isScrubbingModeEnabled = false
    }

    fun seekBy(ms: Long) {
        val duration = now?.duration?.takeIf { it > 0 } ?: return
        seekTo((player.currentPosition + ms).coerceIn(0, duration))
    }

    /** 전체 반복 → 한 편 반복 → 반복 안 함 */
    fun cycleRepeat() {
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_OFF
            else -> Player.REPEAT_MODE_ALL
        }
        settings.repeatMode = player.repeatMode
        toast(
            when (player.repeatMode) {
                Player.REPEAT_MODE_ALL -> "폴더 전체 반복"
                Player.REPEAT_MODE_ONE -> "한 편 반복"
                else -> "반복 안 함"
            }
        )
    }

    fun changeSpeed(value: Float) {
        speed = value
        player.setPlaybackSpeed(value)
    }

    fun toggleSubtitles() {
        showSubtitles = !showSubtitles
        settings.subtitles = showSubtitles
        applySubtitles()
        toast(if (showSubtitles) "자막 켬" else "자막 끔")
    }

    /** 자막 파일이 있으면 동영상에 들어 있는 자막은 끈다. */
    private fun applySubtitles() {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !showSubtitles || subtitle.isNotEmpty())
            .setPreferredTextLanguages("ko", "en")
            .setSelectUndeterminedTextLanguage(true)
            .build()
    }

    fun updatePosition() {
        position = player.currentPosition
        // 재생 중에 앱이 강제로 종료되어도 보던 위치를 잃지 않게 한다.
        if (player.isPlaying && SystemClock.uptimeMillis() - savedAt > AUTO_SAVE_MS) savePosition()
    }

    private fun savePosition() {
        val id = player.currentMediaItem?.mediaId ?: return
        savedAt = SystemClock.uptimeMillis()
        settings.lastVideo = id
        val nearEnd = player.duration != C.TIME_UNSET && player.currentPosition > player.duration - END_MS
        settings.savePosition(id, if (nearEnd) 0 else player.currentPosition)
    }

    override fun onEvents(player: Player, events: Player.Events) = refresh()

    override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
        val id = old.mediaItem?.mediaId ?: return
        if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) settings.savePosition(id, 0)
        else if (reason == Player.DISCONTINUITY_REASON_SEEK && id != new.mediaItem?.mediaId) {
            settings.savePosition(id, old.positionMs)
        }
    }

    override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
        continued = skipping || reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
        subtitleJob?.cancel()
        subtitle = emptyList()
        applySubtitles()
        skipping = false
        val id = item?.mediaId ?: return
        settings.lastVideo = id
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) {
            settings.positionOf(id).takeIf { it > 0 }?.let(player::seekTo)
        }
        val file = videoFile(id) ?: return
        subtitleJob = viewModelScope.launch {
            subtitle = withContext(Dispatchers.IO) { loadSubtitle(file) }
            applySubtitles()
        }
    }

    override fun onPlaybackStateChanged(state: Int) {
        if (state == Player.STATE_ENDED) savePosition()
    }

    override fun onVideoSizeChanged(size: VideoSize) {
        if (size.width > 0 && size.height > 0) portrait = size.width * size.pixelWidthHeightRatio < size.height
    }

    override fun onTracksChanged(tracks: Tracks) {
        fun unsupported(type: Int) = tracks.containsType(type) && !tracks.isTypeSupported(type)
        if (unsupported(C.TRACK_TYPE_VIDEO)) toast("이 기기가 지원하지 않는 영상 형식입니다")
        else if (unsupported(C.TRACK_TYPE_AUDIO)) toast("이 기기가 지원하지 않는 소리 형식이라 소리가 나지 않습니다")
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) skips = 0
    }

    /** 이어서 재생하다 만난 재생할 수 없는 동영상은 건너뛴다. 직접 고른 것이면 멈춰서 알린다. */
    override fun onPlayerError(error: PlaybackException) {
        toast("재생할 수 없습니다: ${player.currentMediaItem?.mediaMetadata?.title ?: ""}")
        if (continued && player.hasNextMediaItem() && ++skips < player.mediaItemCount) {
            // 콜백은 뒤늦게 올 수 있으므로 옮긴 동영상의 콜백에서 확인하도록 표시해 둔다.
            skipping = true
            player.seekToNextMediaItem()
            player.prepare()
        }
    }

    private fun refresh() {
        val state = player.playbackState
        now = player.currentMediaItem?.let {
            NowPlaying(
                it,
                player.playWhenReady && (state == Player.STATE_READY || state == Player.STATE_BUFFERING),
                player.duration.takeIf { d -> d != C.TIME_UNSET } ?: 0,
                player.repeatMode,
                player.shuffleModeEnabled,
            )
        }
        updatePosition()
    }

    // ---------- 폴더 ----------

    fun showParent() = showFolder(folder?.let(storages::parentOf))

    fun showFolder(dir: File?) {
        storages = findStorages(getApplication())
        if (dir != folder) listing = null
        folder = dir
        listJob?.cancel()
        if (dir == null) return
        listJob = viewModelScope.launch {
            listing = withContext(Dispatchers.IO) { listFolder(dir) }
        }
    }

    fun openSettings() {
        screen = Screen.SETTINGS
    }

    fun openFolderPicker() {
        screen = Screen.FOLDER_PICKER
    }

    fun pickFolder(dir: File?) {
        if (dir != null) {
            settings.defaultFolder = dir
            folder = dir
            listing = null
        }
        screen = Screen.SETTINGS
    }

    /** @return 화면을 닫아야 하면 true */
    fun back(): Boolean {
        val time = SystemClock.uptimeMillis()
        when (screen) {
            Screen.PLAYER -> {
                pause()
                screen = Screen.LIST
                showFolder(folder)
            }
            Screen.SETTINGS -> {
                screen = Screen.LIST
                showFolder(folder)
            }
            Screen.FOLDER_PICKER -> screen = Screen.SETTINGS
            Screen.LIST -> when {
                // 기본 폴더의 하위면 한 단계 위로, 기본 폴더 바깥이면 기본 폴더로
                hasAccess && folder != settings.defaultFolder ->
                    showFolder(folder?.takeIf { it.startsWith(settings.defaultFolder) }?.parentFile ?: settings.defaultFolder)
                time - exitHintAt < EXIT_HINT_MS -> {
                    pause()
                    return true
                }
                else -> {
                    exitHintAt = time
                    toast("한 번 더 누르면 종료됩니다")
                }
            }
        }
        return false
    }

    private fun toast(message: String) =
        Toast.makeText(getApplication(), message, Toast.LENGTH_SHORT).show()

    private companion object {
        const val EXIT_HINT_MS = 2000L
        const val AUTO_SAVE_MS = 5000L
        /** 끝나기 직전에 멈춘 동영상은 다 본 것으로 친다. */
        const val END_MS = 5000L
    }
}
