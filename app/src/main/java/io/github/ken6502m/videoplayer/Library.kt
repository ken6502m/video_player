package io.github.ken6502m.videoplayer

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import java.io.File
import java.io.IOException

private val EXTENSIONS =
    setOf("mp4", "m4v", "mov", "3gp", "mkv", "webm", "avi", "ts", "flv", "mpg", "mpeg")
private val SUBTITLES = listOf("smi", "srt")

class Video(val file: File, val subtitle: File?) {
    val id: String = Uri.fromFile(file).toString()

    fun toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setUri(id)
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle(file.nameWithoutExtension).setAlbumTitle(file.parentFile?.name).build()
        )
        .build()
}

class Listing(val dir: File, val folders: List<File>, val videos: List<Video>)

private val DIGITS = Regex("\\d+")

/** "2화"가 "10화"보다 앞에 오도록 숫자를 0으로 채운 정렬 키 */
private fun sortKey(file: File) =
    file.name.lowercase().replace(DIGITS) { it.value.padStart(12, '0') }

fun listFolders(dir: File): List<File> =
    dir.listFiles().orEmpty().filter { !it.isHidden && it.isDirectory }.sortedBy(::sortKey)

fun listFolder(dir: File): Listing {
    val files = dir.listFiles().orEmpty().filter { !it.isHidden && it.isFile }.sortedBy(::sortKey)
    val subtitles = files.filter { it.extension.lowercase() in SUBTITLES }
    return Listing(
        dir,
        listFolders(dir),
        files.filter { it.extension.lowercase() in EXTENSIONS }.map { Video(it, findSubtitle(it, subtitles)) },
    )
}

/** 이름이 같은 자막, 없으면 "영화.ko.srt" 처럼 언어가 붙은 자막(한국어 우선) */
private fun findSubtitle(video: File, subtitles: List<File>): File? {
    val name = video.nameWithoutExtension
    return subtitles.find { it.nameWithoutExtension.equals(name, true) }
        ?: subtitles.filter { it.name.startsWith("$name.", true) }.let { all ->
            all.find { it.nameWithoutExtension.drop(name.length + 1).lowercase().startsWith("ko") } ?: all.firstOrNull()
        }
}

private const val MAX_SUBTITLE_BYTES = 10_000_000L

/** [video] 옆에 있는 자막을 읽는다. 없거나 읽을 수 없으면 빈 목록 */
fun loadSubtitle(video: File): List<SubtitleCue> {
    val siblings = video.parentFile?.listFiles().orEmpty().filter { it.extension.lowercase() in SUBTITLES }.sorted()
    val file = findSubtitle(video, siblings)?.takeIf { it.length() < MAX_SUBTITLE_BYTES } ?: return emptyList()
    return try { parseSubtitle(decodeText(file.readBytes())) } catch (e: IOException) { emptyList() }
}
