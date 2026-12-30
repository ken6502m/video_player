package io.github.ken6502m.videoplayer

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import java.io.File

class Storage(val dir: File, val label: String)

/** 연결된 내장 메모리와 외부 SD(USB) 메모리 */
fun findStorages(context: Context): List<Storage> {
    val manager = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
    val primary = Environment.getExternalStorageDirectory()
    val external = if (Build.VERSION.SDK_INT >= 30) {
        manager.storageVolumes
            .filter { !it.isPrimary && it.state in READABLE }
            .mapNotNull { v -> v.directory?.let { Storage(it, "외부 메모리 (${v.getDescription(context)})") } }
    } else {
        // 앱 전용 폴더 경로(<저장소>/Android/data/...)에서 저장소 최상위를 구한다.
        context.getExternalFilesDirs(null).filterNotNull()
            .map { File(it.path.substringBefore("/Android/")) }
            .filter { it != primary }
            .map { Storage(it, "외부 메모리 (${it.name})") }
    }
    return listOf(Storage(primary, "내장 메모리")) + external
}

private val READABLE = setOf(Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY)

/** 상위 폴더. 저장소의 최상위이거나 연결이 끊긴 저장소면 null(= 저장소 선택 목록) */
fun List<Storage>.parentOf(dir: File): File? =
    if (any { dir != it.dir && dir.startsWith(it.dir) }) dir.parentFile else null
