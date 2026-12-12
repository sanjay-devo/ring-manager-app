package com.ring.icc.planner

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.WorkerThread
import java.io.File

data class PlannerTone(val name: String, val path: String)

/** Imported alarm tones, copied into app-private storage so they survive the source file being moved. */
object PlannerTones {
    private const val PREFIX = "tone_"
    private const val LEGACY_PREFIX = "default_ringtone_"

    @WorkerThread
    fun list(context: Context): List<PlannerTone> =
        context.filesDir.listFiles().orEmpty()
            .filter { it.isFile && (it.name.startsWith(PREFIX) || it.name.startsWith(LEGACY_PREFIX)) }
            .sortedBy { it.lastModified() }
            .map { PlannerTone(displayName(it.name), Uri.fromFile(it).toString()) }

    fun displayName(fileName: String): String = when {
        fileName.startsWith(PREFIX) -> fileName.removePrefix(PREFIX).substringAfter('_').substringBeforeLast('.').ifBlank { fileName }
        else -> fileName
    }

    @WorkerThread
    fun import(context: Context, source: Uri): PlannerTone? = runCatching {
        val original = context.contentResolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "tone"
        val safe = original.replace(Regex("[^A-Za-z0-9._ -]"), "_").take(60)
        val name = if (safe.contains('.')) safe else safe + ".audio"
        val target = File(context.filesDir, "$PREFIX${System.currentTimeMillis()}_$name")
        context.contentResolver.openInputStream(source)?.use { input -> target.outputStream().use { input.copyTo(it) } }
            ?: return null
        PlannerTone(displayName(target.name), Uri.fromFile(target).toString())
    }.getOrNull()

    @WorkerThread
    fun delete(tone: PlannerTone): Boolean = Uri.parse(tone.path).path?.let { File(it).delete() } == true
}
