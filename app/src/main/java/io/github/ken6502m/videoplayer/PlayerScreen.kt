package io.github.ken6502m.videoplayer

import android.content.pm.ActivityInfo
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import kotlin.math.abs
import kotlinx.coroutines.delay

private const val SKIP_MS = 10_000L
private const val HIDE_AFTER_MS = 3000L
/** 1dp 를 드래그했을 때 옮기는 시간. 가로 화면 전체가 1분 20초쯤 된다. */
private const val SCRUB_MS_PER_DP = 100f
private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

/** 전체 화면 재생. 한 번 누르면 조작 버튼을 보이거나 숨기고, 왼쪽/오른쪽을 두 번 누르면 10초씩, 좌우로 드래그하면 끈 만큼 옮긴다. */
@Composable
fun PlayerScreen(vm: PlayerViewModel, now: NowPlaying) {
    FullScreen(vm.portrait)
    LaunchedEffect(Unit) {
        while (true) {
            vm.updatePosition()
            delay(100) // 자막이 제때 바뀌도록 목록 화면보다 자주
        }
    }

    var controls by remember { mutableStateOf(true) }
    var pressed by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(now.playing) { if (!now.playing) controls = true }
    // 재생 중에 손을 떼고 잠시 지나면 숨긴다.
    LaunchedEffect(controls, pressed, menu, now.playing) {
        if (controls && !pressed && !menu && now.playing) {
            delay(HIDE_AFTER_MS)
            controls = false
        }
    }

    // 연달아 두 번씩 누르면 옮긴 시간을 합쳐서 보여 준다.
    var skipped by remember { mutableLongStateOf(0) }
    LaunchedEffect(skipped) {
        if (skipped != 0L) {
            delay(800)
            skipped = 0
        }
    }

    MaterialTheme(darkColorScheme()) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Box(
                Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) pressed = awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed }
                    }
                }
            ) {
                VideoSurface(vm, now.playing)
                Box(
                    Modifier.fillMaxSize().pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { controls = !controls },
                            onDoubleTap = {
                                val step = if (it.x < size.width / 2) -SKIP_MS else SKIP_MS
                                vm.seekBy(step)
                                skipped = if (skipped * step > 0) skipped + step else step
                            },
                        )
                    }.pointerInput(Unit) {
                        var dragged = 0f
                        detectHorizontalDragGestures(
                            onDragStart = {
                                dragged = 0f
                                vm.startScrub()
                            },
                            onDragEnd = vm::endScrub,
                            onDragCancel = vm::endScrub,
                        ) { change, amount ->
                            change.consume()
                            dragged += amount
                            vm.scrubBy((dragged / density * SCRUB_MS_PER_DP).toLong())
                        }
                    }
                )
                vm.scrubFrom?.let { from ->
                    val moved = vm.position - from
                    Text(
                        "${formatTime(vm.position)}\n${if (moved <= -1000) "-" else "+"}${formatTime(abs(moved))}",
                        Modifier.align(Alignment.Center),
                        style = OUTLINED.copy(fontSize = 28.sp, lineHeight = 36.sp),
                    )
                }
                if (skipped != 0L) Text(
                    "%+d초".format(skipped / 1000),
                    Modifier.align(if (skipped < 0) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 64.dp),
                    style = OUTLINED.copy(fontSize = 24.sp),
                )
                AnimatedVisibility(controls, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut()) {
                    TopControls(vm, now, menu) { menu = it }
                }
                // 조작 버튼이 보이는 동안에는 자막이 그 위로 올라간다.
                Column(Modifier.align(Alignment.BottomCenter)) {
                    if (vm.showSubtitles) SubtitleText(vm)
                    AnimatedVisibility(controls, enter = fadeIn(), exit = fadeOut()) {
                        Column(
                            Modifier.fillMaxWidth()
                                .background(Brush.verticalGradient(listOf(Color.Transparent, SHADE)))
                                .safeDrawingPadding()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) { PlayerControls(vm, now) { vm.togglePlay() } }
                    }
                }
            }
        }
    }
}

private val SHADE = Color.Black.copy(alpha = 0.75f)
private val OUTLINED = TextStyle(
    color = Color.White,
    fontWeight = FontWeight.Medium,
    textAlign = TextAlign.Center,
    shadow = Shadow(Color.Black, Offset(0f, 0f), 8f),
)

@Composable
private fun TopControls(vm: PlayerViewModel, now: NowPlaying, menu: Boolean, showMenu: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth()
        .background(Brush.verticalGradient(listOf(SHADE, Color.Transparent)))
        .safeDrawingPadding()
        .padding(horizontal = 4.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    IconButton({ vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로") }
    Column(Modifier.weight(1f).padding(horizontal = 4.dp)) { Title(now) }
    Box {
        TextButton({ showMenu(true) }) { Text(speedLabel(vm.speed), color = Color.White) }
        DropdownMenu(menu, { showMenu(false) }) {
            SPEEDS.forEach {
                DropdownMenuItem(
                    { Text(speedLabel(it), fontWeight = if (it == vm.speed) FontWeight.Bold else null) },
                    {
                        vm.changeSpeed(it)
                        showMenu(false)
                    },
                )
            }
        }
    }
    PanelButton(R.drawable.ic_subtitles, "자막", vm.showSubtitles) { vm.toggleSubtitles() }
}

private fun speedLabel(speed: Float) = "${speed.toString().removeSuffix(".0")}배속"

@OptIn(UnstableApi::class)
@Composable
private fun VideoSurface(vm: PlayerViewModel, playing: Boolean) = AndroidView(
    factory = { context ->
        PlayerView(context).apply {
            useController = false
            setEnableComposeSurfaceSyncWorkaround(true)
            player = vm.player
        }
    },
    modifier = Modifier.fillMaxSize(),
    update = { it.keepScreenOn = playing },
    onRelease = { it.player = null },
)

/** 자막 파일의 내용. 동영상에 들어 있는 자막은 [PlayerView] 가 그린다. */
@Composable
private fun SubtitleText(vm: PlayerViewModel) {
    val text by remember { derivedStateOf { vm.subtitle.textAt(vm.position) } }
    if (text.isNotEmpty()) Text(
        text,
        Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 20.dp),
        style = OUTLINED.copy(fontSize = 22.sp, lineHeight = 30.sp),
    )
}

/** 시스템 막대를 숨기고 동영상 방향에 맞춰 화면을 돌린다. 나가면 원래대로 돌린다. */
@Composable
private fun FullScreen(portrait: Boolean?) {
    val activity = LocalActivity.current ?: return
    LaunchedEffect(portrait) {
        if (portrait != null) activity.requestedOrientation =
            if (portrait) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }
    DisposableEffect(Unit) {
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            bars.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
}
