package com.hilauncher.tv.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Ultra-lightweight bounded bitmap loader for Watch Next posters.
 * - Strict 6 MB RAM LruCache ceiling + RGB_565 downsampling (448x256).
 * - Tiny disk cache (~1 MB max, 40 posters) so posters stay crisp even after
 *   force-stopping source apps, without waking them back up into RAM.
 */
class PosterLoader(private val context: Context) {

    private val cache = object : LruCache<String, Bitmap>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    private val diskDir: File by lazy {
        File(context.cacheDir, "posters").apply { if (!exists()) mkdirs() }
    }

    fun getCached(uri: String): Bitmap? = cache.get(uri)

    suspend fun load(uriString: String): Bitmap? {
        cache.get(uriString)?.let { return it }

        return withContext(Dispatchers.IO) {
            val diskFile = diskFileFor(uriString)

            // 1. Prefer disk cache first — instant load & avoids waking force-stopped apps
            if (diskFile.exists() && diskFile.length() > 0L) {
                val diskBmp = decodeFromFile(diskFile)
                if (diskBmp != null) {
                    diskFile.setLastModified(System.currentTimeMillis())
                    cache.put(uriString, diskBmp)
                    return@withContext diskBmp
                }
            }

            // 2. Fetch from content provider or network, downsample, and persist to disk
            val bytes = readBytes(uriString) ?: return@withContext null
            val bitmap = decodeSampled(bytes, TARGET_WIDTH, TARGET_HEIGHT)
            if (bitmap != null) {
                cache.put(uriString, bitmap)
                saveToDisk(bitmap, diskFile)
                trimDiskCache()
            }
            bitmap
        }
    }

    fun clear() {
        cache.evictAll()
    }

    private fun decodeFromFile(file: File): Bitmap? {
        return runCatching {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull()
    }

    private fun saveToDisk(bitmap: Bitmap, file: File) {
        runCatching {
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 84, out)
            }
        }
    }

    private fun trimDiskCache() {
        runCatching {
            val files = diskDir.listFiles() ?: return
            if (files.size <= MAX_DISK_FILES) return
            files.sortedBy { it.lastModified() }
                .take(files.size - MAX_DISK_FILES)
                .forEach { it.delete() }
        }
    }

    private fun diskFileFor(uriString: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(uriString.toByteArray(Charsets.UTF_8))
        val hex = digest.take(12).joinToString("") { "%02x".format(it) }
        return File(diskDir, "$hex.jpg")
    }

    private fun readBytes(uriString: String): ByteArray? {
        return runCatching {
            val stream: InputStream? =
                if (uriString.startsWith("http://") || uriString.startsWith("https://")) {
                    val conn = (URL(uriString).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 4000
                        readTimeout = 4000
                        instanceFollowRedirects = true
                    }
                    if (conn.responseCode in 200..299) conn.inputStream else null
                } else {
                    context.contentResolver.openInputStream(Uri.parse(uriString))
                }

            stream?.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var read: Int
                var total = 0
                while (input.read(buf).also { read = it } != -1) {
                    total += read
                    if (total > MAX_DOWNLOAD_BYTES) return null
                    out.write(buf, 0, read)
                }
                out.toByteArray()
            }
        }.getOrNull()
    }

    private fun decodeSampled(data: ByteArray, reqW: Int, reqH: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var inSampleSize = 1
        while (bounds.outWidth / (inSampleSize * 2) >= reqW &&
            bounds.outHeight / (inSampleSize * 2) >= reqH
        ) {
            inSampleSize *= 2
        }

        val opts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        return BitmapFactory.decodeByteArray(data, 0, data.size, opts)
    }

    companion object {
        private const val MAX_CACHE_BYTES = 6 * 1024 * 1024 // 6 MB RAM cap
        private const val MAX_DOWNLOAD_BYTES = 4 * 1024 * 1024
        private const val MAX_DISK_FILES = 40 // ~1 MB total on disk
        private const val TARGET_WIDTH = 448
        private const val TARGET_HEIGHT = 256
    }
}
