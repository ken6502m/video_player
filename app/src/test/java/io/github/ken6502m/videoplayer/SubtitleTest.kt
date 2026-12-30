package io.github.ken6502m.videoplayer

import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleTest {
    @Test
    fun smi() {
        val cues = parseSubtitle(
            """
            <SAMI><HEAD><STYLE TYPE="text/css"><!-- P { font-size:20pt } .KRCC { Name:한국어 } --></STYLE></HEAD><BODY>
            <SYNC Start=1000><P Class=KRCC>
            <font color="#ffff00">안녕</font> 하세요<br>둘째 &lt;줄&gt; &amp; 끝
            <SYNC Start=3000><P Class=KRCC>&nbsp;
            <SYNC Start="4000"><P Class="KRCC">마지막
            </BODY></SAMI>
            """
        )
        assertEquals(
            listOf(SubtitleCue(1000, 3000, "안녕 하세요\n둘째 <줄> & 끝"), SubtitleCue(4000, 9000, "마지막")),
            cues,
        )
    }

    @Test
    fun smiWithTwoLanguagesShowsKorean() {
        val cues = parseSubtitle(
            "<SYNC Start=0><P Class=ENCC>Hi<SYNC Start=10><P Class=KRCC>안녕<SYNC Start=20><P Class=ENCC>Bye" +
                "<SYNC Start=30><P Class=ENCC>x<P Class=KRCC>&nbsp;"
        )
        assertEquals(listOf(SubtitleCue(10, 30, "안녕")), cues)
    }

    @Test
    fun srt() {
        val cues = parseSubtitle(
            "2\r\n00:01:02,500 --> 01:00:00,000\r\n<i>둘째</i>\r\n줄 3 < 4\r\n\r\n1\r\n00:00:01,000 --> 00:01:03,000\r\n{\\an8}첫째\r\n"
        )
        assertEquals(
            listOf(SubtitleCue(1000, 63000, "첫째"), SubtitleCue(62500, 3600000, "둘째\n줄 3 < 4")),
            cues,
        )
        assertEquals("", cues.textAt(999))
        assertEquals("첫째", cues.textAt(1000))
        assertEquals("첫째\n둘째\n줄 3 < 4", cues.textAt(62500))
        assertEquals("", cues.textAt(3600000))
    }

    @Test
    fun brokenSubtitleIsEmpty() {
        assertEquals(emptyList<SubtitleCue>(), parseSubtitle("\u0000 아무 내용 --> 없음"))
        assertEquals(emptyList<SubtitleCue>(), parseSubtitle(""))
    }

    @Test
    fun koreanEncodings() {
        for (name in listOf("UTF-8", "x-windows-949")) {
            assertEquals("자막 테스트", decodeText("자막 테스트".toByteArray(Charset.forName(name))))
        }
    }
}
