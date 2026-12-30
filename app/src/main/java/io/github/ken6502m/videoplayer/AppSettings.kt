package io.github.ken6502m.videoplayer

import android.content.Context
import android.content.res.Configuration
import android.os.Environment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.media3.common.Player
import java.io.File

/** SharedPreferences 에 저장되는 설정. 화면에 쓰이는 값은 Compose 상태라 즉시 반영된다. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private var _folder by mutableStateOf(
        File(
            prefs.getString("folder", null)
                ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES).path
        )
    )
    private var _dark by mutableStateOf(
        prefs.getBoolean(
            "dark",
            context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        )
    )

    var defaultFolder: File
        get() = _folder
        set(v) { _folder = v; prefs.edit { putString("folder", v.path) } }
    var dark: Boolean
        get() = _dark
        set(v) { _dark = v; prefs.edit { putBoolean("dark", v) } }

    var repeatMode: Int
        get() = prefs.getInt("repeat", Player.REPEAT_MODE_OFF)
        set(v) = prefs.edit { putInt("repeat", v) }
    var shuffle: Boolean
        get() = prefs.getBoolean("shuffle", false)
        set(v) = prefs.edit { putBoolean("shuffle", v) }

    var subtitles: Boolean
        get() = prefs.getBoolean("subtitles", true)
        set(v) = prefs.edit { putBoolean("subtitles", v) }

    /** 마지막으로 본 동영상의 [Video.id] */
    var lastVideo: String?
        get() = prefs.getString("lastVideo", null)
        set(v) = prefs.edit { putString("lastVideo", v) }

    // 동영상마다 보던 위치(ms). 끝까지 본 것은 지운다.
    private val positions = context.getSharedPreferences("positions", Context.MODE_PRIVATE)

    fun positionOf(id: String): Long = positions.getLong(id, 0)

    /** [position] 이 0 이면 처음부터 보도록 지운다. */
    fun savePosition(id: String, position: Long) =
        positions.edit { if (position > 0) putLong(id, position) else remove(id) }
}
