package com.example.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Size
import com.example.export.HdrTechnicalMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

class MediaStoreRepository(private val context: Context) {

    private val resolver: ContentResolver = context.contentResolver

    suspend fun inspectSourceVideo(uri: Uri): Result<SourceVideoInfo> = withContext(Dispatchers.IO) {
        runCatching {
            var displayName = "video.mp4"
            var sizeBytes = 0L

            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) displayName = cursor.getString(nameIdx) ?: displayName
                        if (sizeIdx >= 0) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }

            val retriever = MediaMetadataRetriever()
            var durationMs = 0L
            var width = 0
            var height = 0
            var rotation = 0
            var bitrate = 0L
            var fps = 30

            try {
                retriever.setDataSource(context, uri)
                durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
                val captureFps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toFloatOrNull()
                if (captureFps != null && captureFps > 0f) {
                    fps = captureFps.toInt()
                }
            } finally {
                retriever.release()
            }

            // Fallback / more accurate FPS via MediaExtractor
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
                    if (mime.startsWith("video/")) {
                        if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                            fps = format.getInteger(MediaFormat.KEY_FRAME_RATE).coerceAtLeast(1)
                        }
                        if (width == 0 && format.containsKey(MediaFormat.KEY_WIDTH)) {
                            width = format.getInteger(MediaFormat.KEY_WIDTH)
                        }
                        if (height == 0 && format.containsKey(MediaFormat.KEY_HEIGHT)) {
                            height = format.getInteger(MediaFormat.KEY_HEIGHT)
                        }
                        break
                    }
                }
            } catch (_: Exception) {
                // Keep retriever defaults
            } finally {
                extractor.release()
            }

            if (width == 0 || height == 0) {
                throw IllegalStateException("Selected file does not contain a readable video track.")
            }

            val displayW = if (rotation == 90 || rotation == 270) height else width
            val displayH = if (rotation == 90 || rotation == 270) width else height

            val stem = displayName.substringBeforeLast('.')
                .replace(Regex("[^A-Za-z0-9_-]"), "_")
                .trim('_')
                .ifEmpty { "clip" }
                .take(18)

            SourceVideoInfo(
                uri = uri,
                displayName = displayName,
                idBase = stem,
                durationMs = durationMs,
                width = displayW,
                height = displayH,
                frameRate = fps,
                bitrateBps = bitrate,
                sizeBytes = sizeBytes
            )
        }
    }

    fun hasSufficientStorage(requiredBytes: Long): Boolean {
        val dir = context.filesDir
        val stat = StatFs(dir.path)
        return stat.availableBytes > requiredBytes
    }

    suspend fun saveExportedFileToMediaStore(
        sourceFile: File,
        fileName: String,
        durationMs: Long,
        width: Int,
        height: Int
    ): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/RyzenDVStudio")
                put(MediaStore.Video.Media.DURATION, durationMs)
                put(MediaStore.Video.Media.WIDTH, width)
                put(MediaStore.Video.Media.HEIGHT, height)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }

            val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val itemUri = resolver.insert(collection, values)
                ?: throw IOException("Unable to create MediaStore entry in Movies/RyzenDVStudio.")

            try {
                resolver.openOutputStream(itemUri)?.use { out ->
                    sourceFile.inputStream().use { input ->
                        input.copyTo(out, bufferSize = 64 * 1024)
                    }
                } ?: throw IOException("Unable to open output stream for MediaStore URI.")

                val readyValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(itemUri, readyValues, null, null)
                itemUri
            } catch (e: Exception) {
                resolver.delete(itemUri, null, null)
                throw e
            }
        }
    }

    suspend fun loadExportedClips(): Result<List<ExportedClip>> = withContext(Dispatchers.IO) {
        runCatching {
            val clips = mutableListOf<ExportedClip>()
            val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val projection = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.WIDTH,
                MediaStore.Video.Media.HEIGHT,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.DATE_ADDED,
                MediaStore.Video.Media.RELATIVE_PATH
            )
            val selection = "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?"
            val selectionArgs = arrayOf("%Movies/RyzenDVStudio%")
            val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"

            resolver.query(collection, projection, selection, selectionArgs, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val widthCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val heightCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "export.mp4"
                    val size = cursor.getLong(sizeCol)
                    val width = cursor.getInt(widthCol)
                    val height = cursor.getInt(heightCol)
                    val durationMs = cursor.getLong(durCol)
                    val dateAdded = cursor.getLong(dateCol)
                    val uri = ContentUris.withAppendedId(collection, id)

                    val parsedFps = Regex("_(\\d+)fps_HDR10_").find(name)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 30
                    val estBitrate = if (durationMs > 0) (size * 8_000L) / durationMs else 0L

                    clips.add(
                        ExportedClip(
                            uri = uri,
                            displayName = name,
                            sizeBytes = size,
                            width = width,
                            height = height,
                            fps = parsedFps,
                            durationMs = durationMs,
                            videoBitrateBps = estBitrate,
                            peakNits = 1000,
                            maxCll = 1000,
                            maxFall = 400,
                            dateAddedSec = dateAdded
                        )
                    )
                }
            }
            clips
        }
    }

    suspend fun loadThumbnail(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.loadThumbnail(uri, Size(540, 360), null)
            } else {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    retriever.getFrameAtTime(0)
                } finally {
                    retriever.release()
                }
            }
        }.getOrNull()
    }

    suspend fun extractHdrTechnicalInfo(uri: Uri): HdrTechnicalMetadata = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("video/")) {
                    val colorStandard = if (format.containsKey(MediaFormat.KEY_COLOR_STANDARD)) {
                        format.getInteger(MediaFormat.KEY_COLOR_STANDARD)
                    } else -1
                    val colorTransfer = if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                        format.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
                    } else -1
                    val colorRange = if (format.containsKey(MediaFormat.KEY_COLOR_RANGE)) {
                        format.getInteger(MediaFormat.KEY_COLOR_RANGE)
                    } else -1
                    val profile = if (format.containsKey(MediaFormat.KEY_PROFILE)) {
                        format.getInteger(MediaFormat.KEY_PROFILE)
                    } else -1
                    val fps = if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        format.getInteger(MediaFormat.KEY_FRAME_RATE)
                    } else 30
                    val bitrate = if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                        format.getInteger(MediaFormat.KEY_BIT_RATE).toLong()
                    } else 0L
                    val staticInfo = if (format.containsKey(MediaFormat.KEY_HDR_STATIC_INFO)) {
                        format.getByteBuffer(MediaFormat.KEY_HDR_STATIC_INFO)?.let { buf ->
                            ByteArray(buf.remaining()).also { arr -> buf.get(arr) }
                        }
                    } else null

                    return@withContext HdrTechnicalMetadata.fromTrackFormat(
                        mime = mime,
                        profile = profile,
                        colorStandard = colorStandard,
                        colorTransfer = colorTransfer,
                        colorRange = colorRange,
                        fps = fps,
                        bitrateBps = bitrate,
                        staticInfo = staticInfo
                    )
                }
            }
        } catch (_: Exception) {
        } finally {
            extractor.release()
        }
        HdrTechnicalMetadata.defaultHdr10()
    }
}
