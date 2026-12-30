package io.github.ken6502m.videoplayer

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun App(vm: PlayerViewModel, requestAccess: () -> Unit) {
    when (vm.screen) {
        Screen.LIST -> ListScreen(vm, requestAccess)
        Screen.PLAYER -> vm.now?.let { PlayerScreen(vm, it) }
        Screen.SETTINGS -> SettingsScreen(vm)
        Screen.FOLDER_PICKER -> FolderPickerScreen(vm)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Page(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) = Scaffold(
    topBar = {
        TopAppBar(
            title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = {
                if (onBack != null) IconButton(onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "뒤로")
                }
            },
            actions = actions,
        )
    },
    bottomBar = bottomBar,
    content = content,
)

// ---------- 폴더 목록 ----------

@Composable
private fun ListScreen(vm: PlayerViewModel, requestAccess: () -> Unit) {
    val folder = vm.folder
    Page(
        title = folderTitle(folder, vm.storages),
        actions = { IconButton(vm::openSettings) { Icon(Icons.Default.Settings, "설정") } },
        bottomBar = { vm.now?.let { PlayerPanel(vm, it) } },
    ) { padding ->
        val listing = vm.listing
        when {
            !vm.hasAccess -> Message(padding, "동영상 파일을 읽으려면 파일 접근 권한이 필요합니다.") {
                Button(requestAccess) { Text("권한 허용하기") }
            }
            folder == null -> LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                items(vm.storages) { EntryRow("💾", it.label) { vm.showFolder(it.dir) } }
                item { DefaultFolderRow(vm) }
            }
            listing == null -> Unit // 읽는 중 (보통 순식간)
            else -> FileList(vm, listing, Modifier.fillMaxSize().padding(padding))
        }
    }
}

@Composable
private fun FileList(vm: PlayerViewModel, listing: Listing, modifier: Modifier) {
    val playingId = vm.now?.item?.mediaId
    val showDefault = listing.dir != vm.settings.defaultFolder
    val state = rememberLazyListState()

    // 폴더를 열었을 때 보던 동영상이 화면 밖이면 보이게 한다.
    LaunchedEffect(listing.dir, playingId != null) {
        val index = listing.videos.indexOfFirst { it.id == playingId }
        val item = index + listing.folders.size + if (showDefault) 2 else 1
        if (index >= 0 && state.layoutInfo.visibleItemsInfo.let { v -> v.isEmpty() || item >= v.last().index }) {
            state.scrollToItem((item - 3).coerceAtLeast(0))
        }
    }

    LazyColumn(modifier, state) {
        item { EntryRow("📁", "..", onClick = vm::showParent) }
        if (showDefault) item { DefaultFolderRow(vm) }
        items(listing.folders) { EntryRow("📁", it.name) { vm.showFolder(it) } }
        items(listing.videos) { video ->
            val type = video.file.extension.uppercase()
            EntryRow(
                icon = "🎬",
                name = video.file.nameWithoutExtension,
                trailing = if (video.subtitle != null) "자막 · $type" else type,
                highlighted = video.id == playingId,
            ) { vm.play(video) }
        }
        if (listing.folders.isEmpty() && listing.videos.isEmpty()) item {
            Message(
                PaddingValues(top = 48.dp),
                if (listing.dir.isDirectory) "이 폴더에 동영상 파일이 없습니다."
                else "폴더를 찾을 수 없습니다:\n${listing.dir.path}",
            ) {
                OutlinedButton(vm::openFolderPicker) { Text("기본 폴더 바꾸기") }
            }
        }
    }
}

/** 설정의 기본 폴더로 바로 이동하는 링크 */
@Composable
private fun DefaultFolderRow(vm: PlayerViewModel) {
    val target = vm.settings.defaultFolder
    EntryRow("🏠", "기본 폴더 (${folderTitle(target, vm.storages)})") { vm.showFolder(target) }
}

private fun folderTitle(folder: File?, storages: List<Storage>) =
    if (folder == null) "저장소 선택" else storages.find { it.dir == folder }?.label ?: folder.name

@Composable
private fun EntryRow(
    icon: String,
    name: String,
    trailing: String? = null,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .background(if (highlighted) colors.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick)
            .heightIn(min = 46.dp)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(icon, fontSize = 18.sp)
        Text(
            name,
            Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            fontWeight = if (highlighted) FontWeight.Bold else null,
        )
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun Message(padding: PaddingValues, text: String, action: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().padding(padding).padding(32.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(16.dp),
) {
    Text(text, textAlign = TextAlign.Center)
    action()
}

// ---------- 재생 패널 ----------

/** 목록 아래에 보던 동영상을 보여 준다. 재생 버튼이나 제목을 누르면 전체 화면으로 이어서 본다. */
@Composable
private fun PlayerPanel(vm: PlayerViewModel, now: NowPlaying) =
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 8.dp) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            now.folder?.takeIf { it != vm.folder }?.let { PlayingFolderRow(folderTitle(it, vm.storages)) { vm.showFolder(it) } }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Column(Modifier.clickable(onClickLabel = "이어서 보기", onClick = vm::openPlayer)) { Title(now) }
                PlayerControls(vm, now, vm::openPlayer)
            }
        }
    }

@Composable
fun Title(now: NowPlaying) = key(now.item.mediaId) {
    val metadata = now.item.mediaMetadata
    ScrollingText(metadata.title?.toString().orEmpty(), MaterialTheme.typography.titleMedium)
    ScrollingText(
        metadata.albumTitle?.toString().orEmpty(),
        MaterialTheme.typography.bodySmall,
        MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 재생 위치와 조작 버튼. 목록 아래 패널과 전체 화면에서 함께 쓴다. */
@Composable
fun PlayerControls(vm: PlayerViewModel, now: NowPlaying, onPlay: () -> Unit) {
    var dragging by remember(now.item.mediaId) { mutableStateOf<Float?>(null) }
    val duration = now.duration.coerceAtLeast(1).toFloat()
    val shown = dragging?.toLong() ?: vm.position
    Slider(
        value = if (now.duration > 0) shown.toFloat().coerceIn(0f, duration) else 0f,
        onValueChange = { dragging = it },
        onValueChangeFinished = {
            dragging?.let { vm.seekTo(it.toLong()) }
            dragging = null
        },
        valueRange = 0f..duration,
        modifier = Modifier.height(32.dp).semantics { contentDescription = "재생 위치" },
    )
    Row {
        Text(formatTime(shown), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
        Text(formatTime(now.duration), style = MaterialTheme.typography.labelMedium)
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PanelButton(R.drawable.ic_shuffle, "섞어 보기", now.shuffle) { vm.toggleShuffle() }
        PanelButton(R.drawable.ic_previous, "이전 동영상") { vm.previous() }
        FilledIconButton(onPlay, Modifier.size(56.dp)) {
            Icon(
                painterResource(if (now.playing) R.drawable.ic_pause else R.drawable.ic_play),
                if (now.playing) "일시정지" else "재생",
                Modifier.size(32.dp),
            )
        }
        PanelButton(R.drawable.ic_next, "다음 동영상") { vm.next() }
        val one = now.repeatMode == Player.REPEAT_MODE_ONE
        PanelButton(
            if (one) R.drawable.ic_repeat_one else R.drawable.ic_repeat,
            if (one) "한 편 반복" else if (now.repeatMode == Player.REPEAT_MODE_ALL) "전체 반복" else "반복 안 함",
            now.repeatMode != Player.REPEAT_MODE_OFF,
        ) { vm.cycleRepeat() }
    }
}

/** 다른 폴더를 보고 있을 때 보던 동영상이 있는 폴더로 돌아가는 줄 */
@Composable
private fun PlayingFolderRow(name: String, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .background(colors.secondaryContainer)
            .clickable(role = Role.Button, onClickLabel = "보던 폴더로 이동", onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("📂", fontSize = 18.sp)
        Text(
            name,
            Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = colors.onSecondaryContainer,
        )
        Text("보던 폴더로 이동", style = MaterialTheme.typography.labelMedium, color = colors.onSecondaryContainer)
    }
}

/** 한 줄에 다 들어가지 않으면 끝까지 한 번 흘러갔다 돌아온다. 그 뒤로는(또는 도중에라도) 드래그해서 본다. */
@Composable
private fun ScrollingText(text: String, style: TextStyle, color: Color = Color.Unspecified) {
    val scroll = remember { ScrollState(0) }
    val pixelsPerSecond = with(LocalDensity.current) { 50.dp.toPx() }
    // 배치 전의 maxValue 는 Int.MAX_VALUE 이다.
    val end = scroll.maxValue.takeIf { it != Int.MAX_VALUE } ?: 0
    LaunchedEffect(end) {
        if (end == 0) return@LaunchedEffect
        val duration = (end / pixelsPerSecond * 1000).toInt().coerceAtLeast(500)
        delay(1500)
        if (scroll.value != 0) return@LaunchedEffect // 이미 드래그했다
        // 도중에 드래그하면 애니메이션이 취소되면서 여기서 끝난다.
        scroll.animateScrollTo(end, tween(duration, easing = LinearEasing))
        delay(1500)
        if (scroll.value == end) scroll.animateScrollTo(0, tween(500))
    }
    Text(text, Modifier.fillMaxWidth().horizontalScroll(scroll), color = color, maxLines = 1, softWrap = false, style = style)
}

/** [active] 가 null 이면 켜고 끄는 버튼이 아니다. */
@Composable
fun PanelButton(@DrawableRes icon: Int, label: String, active: Boolean? = null, onClick: () -> Unit) =
    IconButton(onClick) {
        val colors = MaterialTheme.colorScheme
        Icon(
            painterResource(icon),
            label,
            Modifier.size(if (active == null) 32.dp else 24.dp),
            tint = when (active) {
                null -> colors.onSurface
                true -> colors.primary
                false -> colors.onSurface.copy(alpha = 0.35f)
            },
        )
    }

fun formatTime(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

// ---------- 설정 ----------

@Composable
private fun SettingsScreen(vm: PlayerViewModel) {
    val s = vm.settings
    Page("설정", onBack = { vm.back() }) { padding ->
        Column(Modifier.verticalScroll(rememberScrollState()).padding(padding)) {
            ListItem(
                modifier = Modifier.clickable(onClick = vm::openFolderPicker),
                headlineContent = { Text("기본 폴더") },
                supportingContent = { Text(s.defaultFolder.path) },
            )
            ListItem(
                modifier = Modifier.toggleable(s.dark, role = Role.Switch) { s.dark = it },
                headlineContent = { Text("다크 모드") },
                trailingContent = { Switch(s.dark, null) },
            )
        }
    }
}

// ---------- 기본 폴더 선택 ----------

@Composable
private fun FolderPickerScreen(vm: PlayerViewModel) {
    val context = LocalContext.current
    val storages = remember { findStorages(context) }
    // null 이면 저장소 선택 목록
    var dir by remember { mutableStateOf(vm.settings.defaultFolder.takeIf { it.isDirectory }) }
    val folders by produceState(emptyList<File>(), dir) {
        value = emptyList()
        value = withContext(Dispatchers.IO) { dir?.let(::listFolders).orEmpty() }
    }

    Page("기본 폴더 선택", onBack = { vm.pickFolder(null) }) { padding ->
        Column(Modifier.padding(padding)) {
            Text(
                dir?.path ?: "저장소를 선택하세요",
                Modifier.padding(16.dp, 8.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
            LazyColumn(Modifier.weight(1f)) {
                val current = dir
                if (current == null) {
                    items(storages) { EntryRow("💾", it.label) { dir = it.dir } }
                } else {
                    item { EntryRow("📁", "..") { dir = storages.parentOf(current) } }
                    items(folders) { EntryRow("📁", it.name) { dir = it } }
                }
            }
            Button(
                { vm.pickFolder(dir) },
                Modifier.fillMaxWidth().padding(16.dp),
                enabled = dir != null,
            ) { Text("이 폴더 선택") }
        }
    }
}
