// SPDX-FileCopyrightText: 2026 The TotalDrop Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package app.totaldrop.tv

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import java.io.File
import java.util.concurrent.Executors

/**
 * Public `Downloads/TotalDrop` path lookup with app-private fallback and
 * `MediaStore` indexing for files received on Android TV (#592).
 */
object DownloadsStorage {
    internal const val MAX_SCAN_FILES = 10_000
    internal const val SUBFOLDER_NAME = "TotalDrop"

    private val scanner = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "totaldrop-tv-media-scan").apply { isDaemon = true }
    }

    /**
     * Resolves the destination directory for received files: prefers public
     * `Downloads/TotalDrop` when writable, otherwise falls back safely to the
     * app-private `getExternalFilesDir(DIRECTORY_DOWNLOADS)/TotalDrop` folder.
     */
    fun resolveReceiveDirectory(context: Context): File {
        val publicDir = runCatching {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        }.getOrNull()?.let { File(it, SUBFOLDER_NAME) }
        if (publicDir != null && ensureWritable(publicDir)) {
            return publicDir
        }
        val appExternal = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.filesDir, "downloads")
        return File(appExternal, SUBFOLDER_NAME).apply { mkdirs() }
    }

    internal fun ensureWritable(dir: File): Boolean = runCatching {
        if (!dir.exists() && !dir.mkdirs()) return@runCatching false
        dir.isDirectory && dir.canWrite()
    }.getOrDefault(false)

    /**
     * Collects existing regular file paths from [paths] (expanding received
     * directories up to [limit] files) so `MediaScannerConnection` receives
     * concrete file paths.
     */
    internal fun scannablePaths(
        paths: List<*>?,
        limit: Int = MAX_SCAN_FILES,
    ): Array<String> {
        if (paths.isNullOrEmpty() || limit <= 0) return emptyArray()
        val out = LinkedHashSet<String>()
        for (raw in paths) {
            if (out.size >= limit) break
            val p = (raw as? String)?.trim().orEmpty()
            if (p.isEmpty()) continue
            val file = File(p)
            if (!file.isAbsolute || !file.exists()) continue
            if (file.isFile) {
                out.add(file.path)
            } else if (file.isDirectory) {
                for (child in file.walkTopDown()) {
                    if (out.size >= limit) break
                    if (child.isFile) out.add(child.path)
                }
            }
        }
        return out.toTypedArray()
    }

    /** Indexes [paths] in `MediaStore` on a background thread. */
    fun scanSaved(context: Context, paths: List<*>?) {
        if (paths.isNullOrEmpty()) return
        val app = context.applicationContext
        val snapshot = paths.toList()
        scanner.execute {
            val files = scannablePaths(snapshot)
            if (files.isNotEmpty()) {
                MediaScannerConnection.scanFile(app, files, null, null)
            }
        }
    }
}
