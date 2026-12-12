package com.example.export

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.FrameDropEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.MainActivity
import com.example.data.ExportedClip
import com.example.data.MediaStoreRepository
import com.example.gl.SdrToHdr10Effect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@UnstableApi
class HdrExportService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeTransformer: Transformer? = null
    private var activeTempFile: File? = null
    private var progressRunnable: Runnable? = null
    private val postProcessor: ExportPostProcessor = Phase1Hdr10PassThroughPostProcessor()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL_EXPORT -> {
                cancelActiveExport()
                return START_NOT_STICKY
            }
            ACTION_START_EXPORT -> {
                val req = HdrExportManager.pendingRequest
                if (req == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundExport(req)
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundExport(request: PendingExportRequest) {
        val notification = buildProgressNotification(0, "Preparing HDR10 pipeline...")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        val repo = MediaStoreRepository(applicationContext)
        val estimatedBytes = (request.sourceInfo.sizeBytes * 2).coerceAtLeast(32L * 1024L * 1024L)
        if (!repo.hasSufficientStorage(estimatedBytes)) {
            HdrExportManager.updateState(
                ExportProgressState.Failed("Insufficient storage space to export HDR10 video. Free up space and retry.")
            )
            stopSelfSafely()
            return
        }

        val targetFps = request.gradingParams.fpsOption.fpsValue ?: request.sourceInfo.frameRate.coerceAtLeast(24)
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val outputFileName = HdrExportManager.buildExportFileName(
            idBase = request.sourceInfo.idBase,
            fps = targetFps,
            timestampStr = timestamp
        )

        val tempDir = File(cacheDir, "hdr_exports").apply { mkdirs() }
        val tempFile = File(tempDir, outputFileName)
        if (tempFile.exists()) tempFile.delete()
        activeTempFile = tempFile

        HdrExportManager.updateState(
            ExportProgressState.Exporting(
                progressPercent = 0,
                stageLabel = "Initializing HEVC Main10 · BT.2020 PQ..."
            )
        )

        val videoEffects = buildList<Effect> {
            if (request.gradingParams.fpsOption.fpsValue != null) {
                add(FrameDropEffect.createDefaultFrameDropEffect(targetFps.toFloat()))
            }
            add(
                SdrToHdr10Effect(
                    isPreviewToneMapped = false,
                    paramsProvider = { request.gradingParams }
                )
            )
        }

        val mediaItem = MediaItem.fromUri(request.sourceInfo.uri)
        val editedMediaItem = EditedMediaItem.Builder(mediaItem)
            .setEffects(Effects(/* audioProcessors = */ emptyList(), videoEffects))
            .build()

        val bitrate = Hdr10EncoderFactory.computeRecommendedBitrate(
            width = request.sourceInfo.width,
            height = request.sourceInfo.height,
            fps = targetFps
        )
        val encoderFactory = Hdr10EncoderFactory(
            context = applicationContext,
            targetFps = targetFps,
            peakBrightnessNits = request.gradingParams.peakBrightnessNits.toInt(),
            diffuseWhiteNits = request.gradingParams.diffuseWhiteNits.toInt(),
            targetBitrateBps = bitrate
        )

        val transformer = Transformer.Builder(applicationContext)
            .setVideoMimeType(MimeTypes.VIDEO_H265)
            .setEncoderFactory(encoderFactory)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    stopProgressPolling()
                    handleExportCompleted(
                        request = request,
                        rawOutputFile = tempFile,
                        fileName = outputFileName,
                        targetFps = targetFps,
                        exportResult = exportResult,
                        repo = repo
                    )
                }

                override fun onError(
                    composition: Composition,
                    result: ExportResult,
                    exception: ExportException
                ) {
                    stopProgressPolling()
                    tempFile.delete()
                    val friendly = mapExportError(exception)
                    HdrExportManager.updateState(ExportProgressState.Failed(friendly))
                    updateNotificationError(friendly)
                    stopSelfSafely()
                }
            })
            .build()

        activeTransformer = transformer
        try {
            transformer.start(editedMediaItem, tempFile.absolutePath)
            startProgressPolling(transformer)
        } catch (e: Exception) {
            stopProgressPolling()
            tempFile.delete()
            HdrExportManager.updateState(
                ExportProgressState.Failed("Failed to start HDR10 export: ${e.localizedMessage ?: "Unknown error"}")
            )
            stopSelfSafely()
        }
    }

    private fun handleExportCompleted(
        request: PendingExportRequest,
        rawOutputFile: File,
        fileName: String,
        targetFps: Int,
        exportResult: ExportResult,
        repo: MediaStoreRepository
    ) {
        HdrExportManager.updateState(
            ExportProgressState.Exporting(
                progressPercent = 98,
                stageLabel = "Saving to Movies/RyzenDVStudio..."
            )
        )
        updateProgressNotification(98, "Finalizing MediaStore clip...")

        serviceScope.launch {
            try {
                // Phase 2 DV/RPU hook: currently returns rawOutputFile unchanged.
                val processedFile = postProcessor.process(rawOutputFile, request.gradingParams)

                val durationMs = if (exportResult.durationMs > 0) exportResult.durationMs else request.sourceInfo.durationMs
                val width = if (exportResult.width > 0) exportResult.width else request.sourceInfo.width
                val height = if (exportResult.height > 0) exportResult.height else request.sourceInfo.height

                val savedUri = repo.saveExportedFileToMediaStore(
                    sourceFile = processedFile,
                    fileName = fileName,
                    durationMs = durationMs,
                    width = width,
                    height = height
                ).getOrThrow()

                val fileSize = if (exportResult.fileSizeBytes > 0) exportResult.fileSizeBytes else processedFile.length()
                val videoBitrate = if (exportResult.averageVideoBitrate > 0) {
                    exportResult.averageVideoBitrate.toLong()
                } else if (durationMs > 0) {
                    (fileSize * 8_000L) / durationMs
                } else {
                    0L
                }

                val peakNits = request.gradingParams.peakBrightnessNits.toInt()
                val maxFall = (request.gradingParams.diffuseWhiteNits * 1.45f).toInt().coerceAtMost(peakNits)

                val clip = ExportedClip(
                    uri = savedUri,
                    displayName = fileName,
                    sizeBytes = fileSize,
                    width = width,
                    height = height,
                    fps = targetFps,
                    durationMs = durationMs,
                    videoBitrateBps = videoBitrate,
                    peakNits = peakNits,
                    maxCll = peakNits,
                    maxFall = maxFall,
                    dateAddedSec = System.currentTimeMillis() / 1000L
                )

                val techMeta = repo.extractHdrTechnicalInfo(savedUri).copy(
                    fps = targetFps,
                    bitrateBps = videoBitrate,
                    maxCllNits = peakNits,
                    maxFallNits = maxFall
                )

                rawOutputFile.delete()
                if (processedFile != rawOutputFile) processedFile.delete()

                HdrExportManager.updateState(ExportProgressState.Done(clip, techMeta))
                updateNotificationDone(fileName)
            } catch (e: Exception) {
                rawOutputFile.delete()
                val msg = when {
                    e.message?.contains("ENOSPC", ignoreCase = true) == true ->
                        "Storage became full while saving the HDR10 video."
                    else -> "Could not save exported clip to Movies/RyzenDVStudio: ${e.localizedMessage ?: "I/O error"}"
                }
                HdrExportManager.updateState(ExportProgressState.Failed(msg))
                updateNotificationError(msg)
            } finally {
                stopSelfSafely()
            }
        }
    }

    private fun startProgressPolling(transformer: Transformer) {
        val holder = ProgressHolder()
        val runnable = object : Runnable {
            override fun run() {
                val state = transformer.getProgress(holder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    val pct = holder.progress.coerceIn(0, 97)
                    val label = "Encoding HDR10 · $pct%"
                    HdrExportManager.updateState(
                        ExportProgressState.Exporting(pct, "Encoding HEVC Main10 · BT.2020 PQ")
                    )
                    updateProgressNotification(pct, label)
                }
                if (state != Transformer.PROGRESS_STATE_NOT_STARTED) {
                    mainHandler.postDelayed(this, 250L)
                }
            }
        }
        progressRunnable = runnable
        mainHandler.post(runnable)
    }

    private fun stopProgressPolling() {
        progressRunnable?.let { mainHandler.removeCallbacks(it) }
        progressRunnable = null
    }

    private fun cancelActiveExport() {
        stopProgressPolling()
        try {
            activeTransformer?.cancel()
        } catch (_: Exception) {
        }
        activeTransformer = null
        activeTempFile?.delete()
        activeTempFile = null
        HdrExportManager.resetToIdle()
        stopSelfSafely()
    }

    private fun stopSelfSafely() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun mapExportError(exception: ExportException): String {
        val msg = exception.message.orEmpty()
        return when (exception.errorCode) {
            ExportException.ERROR_CODE_ENCODER_INIT_FAILED,
            ExportException.ERROR_CODE_ENCODING_FAILED,
            ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED ->
                "Hardware HEVC Main10 HDR10 encoding failed on this device (${exception.errorCodeName}). Try selecting 30fps or another clip."
            ExportException.ERROR_CODE_IO_FILE_NOT_FOUND,
            ExportException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE ->
                "Source video file is missing or unreadable. Please re-pick the video."
            ExportException.ERROR_CODE_MUXING_FAILED ->
                if (msg.contains("space", ignoreCase = true)) {
                    "Storage full while writing MP4 output."
                } else {
                    "MP4 muxing failed while writing HDR10 metadata."
                }
            else -> "Export failed: ${exception.localizedMessage ?: exception.errorCodeName}"
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "HDR10 Video Export",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Progress updates for Ryzen DV Studio HDR10 encoding"
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildProgressNotification(progress: Int, text: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val cancelIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, HdrExportService::class.java).apply { action = ACTION_CANCEL_EXPORT },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Ryzen DV Studio · HDR10 Export")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .setProgress(100, progress, progress == 0)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
            .build()
    }

    private fun updateProgressNotification(progress: Int, text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildProgressNotification(progress, text))
    }

    private fun updateNotificationDone(fileName: String) {
        val nm = getSystemService(NotificationManager::class.java)
        val openIntent = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val done = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentTitle("HDR10 Export Complete")
            .setContentText("Saved $fileName to Movies/RyzenDVStudio")
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        nm.notify(NOTIFICATION_ID + 1, done)
    }

    private fun updateNotificationError(message: String) {
        val nm = getSystemService(NotificationManager::class.java)
        val err = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("HDR10 Export Failed")
            .setContentText(message)
            .setAutoCancel(true)
            .build()
        nm.notify(NOTIFICATION_ID + 1, err)
    }

    override fun onDestroy() {
        stopProgressPolling()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "hdr_export_channel"
        private const val NOTIFICATION_ID = 4101
        const val ACTION_START_EXPORT = "com.example.action.START_HDR10_EXPORT"
        const val ACTION_CANCEL_EXPORT = "com.example.action.CANCEL_HDR10_EXPORT"

        fun startExport(context: Context, request: PendingExportRequest) {
            HdrExportManager.pendingRequest = request
            val intent = Intent(context, HdrExportService::class.java).apply {
                action = ACTION_START_EXPORT
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancelExport(context: Context) {
            val intent = Intent(context, HdrExportService::class.java).apply {
                action = ACTION_CANCEL_EXPORT
            }
            context.startService(intent)
        }
    }
}
