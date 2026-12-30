package io.github.ken6502m.videoplayer

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** 자막 한 장면. 시간 단위는 ms */
data class SubtitleCue(val start: Long, val end: Long, val text: String)

/** 확장자는 믿을 수 없는 경우가 많아 내용으로 smi 와 srt 를 구분한다. 시작 시간 순으로 돌려준다. */
fun parseSubtitle(text: String): List<SubtitleCue> =
    (if (text.contains("<sync", ignoreCase = true)) parseSmi(text) else parseSrt(text)).sortedBy { it.start }

/** 겹치는 자막은 모두 보여 준다. */
fun List<SubtitleCue>.textAt(ms: Long): String =
    filter { ms >= it.start && ms < it.end }.joinToString("\n") { it.text }

private val SYNC = Regex("<sync\\b[^>]*?start\\s*=\\s*[\"']?(-?\\d+)[^>]*>", RegexOption.IGNORE_CASE)
private val SMI_CLASS = Regex("<p\\b[^>]*?class\\s*=\\s*[\"']?(\\w+)[^>]*>", RegexOption.IGNORE_CASE)

private fun parseSmi(text: String): List<SubtitleCue> {
    val body = text.replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
    val syncs = SYNC.findAll(body).toList()
    val blocks = syncs.mapIndexed { i, m ->
        val end = syncs.getOrNull(i + 1)?.range?.first ?: body.length
        m.groupValues[1].toLong() to body.substring(m.range.last + 1, end)
    }
    // 여러 언어가 들어 있으면 한국어를, 없으면 처음 나오는 언어를 고른다.
    val classes = blocks.flatMap { b -> SMI_CLASS.findAll(b.second).map { it.groupValues[1].uppercase() } }.distinct()
    val chosen = classes.find { it.startsWith("KR") || it.startsWith("KO") } ?: classes.firstOrNull()

    // 언어가 다른 블록은 이 언어의 자막을 끝내지 않으므로 제외한 뒤에 다음 시작 시간을 끝으로 삼는다.
    val shown = blocks.mapNotNull { (start, block) ->
        val parts = SMI_CLASS.findAll(block).toList()
        if (parts.isEmpty()) return@mapNotNull start to plainText(block, html = true)
        val i = parts.indexOfFirst { it.groupValues[1].uppercase() == chosen }
        if (i < 0) null
        else start to plainText(
            block.substring(parts[i].range.last + 1, parts.getOrNull(i + 1)?.range?.first ?: block.length),
            html = true,
        )
    }.sortedBy { it.first }
    return shown.mapIndexedNotNull { i, (start, line) ->
        val end = shown.getOrNull(i + 1)?.first ?: (start + LAST_CUE_MS)
        if (line.isEmpty() || end <= start) null else SubtitleCue(start, end, line)
    }
}

/** 마지막 자막을 지우는 SYNC 가 없을 때 보여 주는 시간 */
private const val LAST_CUE_MS = 5000L

private const val CLOCK = "(?:(\\d+):)?(\\d+):(\\d+)[,.](\\d{1,3})"
private val SRT_TIME = Regex("$CLOCK\\s*-->\\s*$CLOCK.*")

private fun parseSrt(text: String): List<SubtitleCue> {
    val cues = mutableListOf<SubtitleCue>()
    val lines = text.lines()
    var i = 0
    while (i < lines.size) {
        val time = SRT_TIME.matchEntire(lines[i++].trim())?.groupValues ?: continue
        val content = mutableListOf<String>()
        while (i < lines.size && lines[i].isNotBlank()) content += lines[i++]
        val line = plainText(content.joinToString("\n"), html = false)
        val start = clock(time, 1)
        val end = clock(time, 5)
        if (line.isNotEmpty() && end > start) cues += SubtitleCue(start, end, line)
    }
    return cues
}

private fun clock(groups: List<String>, i: Int): Long =
    ((groups[i].toLongOrNull() ?: 0) * 3600 + groups[i + 1].toLong() * 60 + groups[i + 2].toLong()) * 1000 +
        groups[i + 3].padEnd(3, '0').toLong()

private val BR = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
private val TAG = Regex("</?[a-zA-Z][^>]*>")
private val ASS_TAG = Regex("\\{\\\\[^}]*\\}")
private val ENTITY = Regex("&(#\\d+|\\w+);?")

/** 태그를 없앤다. [html] 이면 원본의 줄바꿈은 무시하고 <br> 만 줄바꿈으로 본다. */
private fun plainText(source: String, html: Boolean): String {
    val lines = if (html) source.replace(Regex("\\s+"), " ") else source
    return lines.replace(BR, "\n").replace(TAG, "").replace(ASS_TAG, "")
        .replace(ENTITY) { m ->
            when (val name = m.groupValues[1].lowercase()) {
                "nbsp" -> " "
                "lt" -> "<"
                "gt" -> ">"
                "amp" -> "&"
                "quot" -> "\""
                "apos" -> "'"
                else -> name.removePrefix("#").toIntOrNull()?.takeIf { name[0] == '#' && Character.isValidCodePoint(it) }
                    ?.let { String(Character.toChars(it)) } ?: m.value
            }
        }
        .lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
}

/** BOM → UTF-8(엄격) → CP949 순으로 인코딩을 판별한다. */
fun decodeText(b: ByteArray): String {
    fun at(i: Int) = if (i < b.size) b[i].toInt() and 0xFF else -1
    val text = when {
        at(0) == 0xFF && at(1) == 0xFE -> String(b, Charsets.UTF_16LE)
        at(0) == 0xFE && at(1) == 0xFF -> String(b, Charsets.UTF_16BE)
        else -> try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b)).toString()
        } catch (e: CharacterCodingException) {
            String(b, koreanCharset)
        }
    }
    return text.removePrefix("\uFEFF")
}

private val koreanCharset: Charset =
    listOf("x-windows-949", "MS949", "EUC-KR").first { Charset.isSupported(it) }.let(Charset::forName)
