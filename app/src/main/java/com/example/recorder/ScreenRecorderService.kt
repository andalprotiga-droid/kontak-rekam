package com.example.recorder

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.MediaScannerConnection
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.example.MainActivity
import com.example.R
import com.example.model.FpsOption
import com.example.model.RecorderSettings
import com.example.model.RecordingResultEvent
import com.example.model.VideoResolution
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class ScreenRecorderService : Service() {

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var timerJob: Job? = null

  private var mediaProjection: MediaProjection? = null
  private var virtualDisplay: VirtualDisplay? = null
  private var mediaRecorder: MediaRecorder? = null
  private var outputPfd: ParcelFileDescriptor? = null
  private var outputUri: Uri? = null
  private var legacyOutputFile: File? = null
  private var displayLocation: String = ""

  private var isRecordingActive = false
  private var isStopping = false

  private val projectionCallback =
    object : MediaProjection.Callback() {
      override fun onStop() {
        if (isRecordingActive && !isStopping) {
          stopRecordingInternal(fromSystemCallback = true)
        }
      }
    }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_START -> {
        if (isRecordingActive) return START_NOT_STICKY

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val resultData =
          IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java)
        val resolutionName = intent.getStringExtra(EXTRA_RESOLUTION_NAME)
        val resolution =
          VideoResolution.entries.firstOrNull { it.name == resolutionName } ?: VideoResolution.P360
        val fps = intent.getIntExtra(EXTRA_FPS, FpsOption.FPS_15.fps)
        val recordMicrophone = intent.getBooleanExtra(EXTRA_RECORD_AUDIO, false)

        if (resultCode != Activity.RESULT_OK || resultData == null) {
          ScreenRecorderStateHolder.emitEvent(
            RecordingResultEvent.Error(getString(R.string.recording_cancelled))
          )
          stopSelf()
          return START_NOT_STICKY
        }

        startForegroundWithNotification(resolution, fps)
        startRecordingInternal(resultCode, resultData, resolution, fps, recordMicrophone)
      }

      ACTION_STOP -> {
        stopRecordingInternal(fromSystemCallback = false)
      }
    }
    return START_NOT_STICKY
  }

  private fun startForegroundWithNotification(resolution: VideoResolution, fps: Int) {
    ensureNotificationChannel()
    val notification = buildRecordingNotification(resolution, fps)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      ServiceCompat.startForeground(
        this,
        NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
      )
    } else {
      startForeground(NOTIFICATION_ID, notification)
    }
  }

  private fun startRecordingInternal(
    resultCode: Int,
    resultData: Intent,
    resolution: VideoResolution,
    fps: Int,
    recordMicrophone: Boolean,
  ) {
    try {
      val projectionManager =
        getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
      val projection = projectionManager.getMediaProjection(resultCode, resultData)
      if (projection == null) {
        failAndCleanup(getString(R.string.recording_error_generic, "MediaProjection tidak tersedia"))
        return
      }
      mediaProjection = projection

      // Android 14+ requires registering MediaProjection.Callback BEFORE createVirtualDisplay
      projection.registerCallback(projectionCallback, Handler(Looper.getMainLooper()))

      val (screenWidth, screenHeight, densityDpi) = getRealScreenMetrics()
      val (videoWidth, videoHeight) =
        computeVideoSize(screenWidth, screenHeight, resolution.shortSidePx)

      val canRecordAudio =
        recordMicrophone &&
          ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

      val recorder = createMediaRecorder()
      mediaRecorder = recorder

      recorder.setOnErrorListener { _, what, extra ->
        if (isRecordingActive && !isStopping) {
          ScreenRecorderStateHolder.emitEvent(
            RecordingResultEvent.Error(
              getString(R.string.recording_error_generic, "MediaRecorder error ($what/$extra)")
            )
          )
          stopRecordingInternal(fromSystemCallback = false, suppressSuccessEvent = true)
        }
      }

      if (canRecordAudio) {
        recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
      }
      recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
      recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
      recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
      recorder.setVideoSize(videoWidth, videoHeight)
      recorder.setVideoFrameRate(fps)
      recorder.setVideoEncodingBitRate(resolution.bitrateBps)

      if (canRecordAudio) {
        recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        recorder.setAudioChannels(1)
        recorder.setAudioEncodingBitRate(64_000)
        recorder.setAudioSamplingRate(44_100)
      }

      val fileName = generateFileName()
      prepareOutputTarget(recorder, fileName)

      recorder.prepare()

      virtualDisplay =
        projection.createVirtualDisplay(
          VIRTUAL_DISPLAY_NAME,
          videoWidth,
          videoHeight,
          densityDpi,
          DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
          recorder.surface,
          null,
          null,
        )

      recorder.start()

      isRecordingActive = true
      isStopping = false
      ScreenRecorderStateHolder.setRecording(true)
      startTimer()
    } catch (e: Exception) {
      failAndCleanup(
        getString(R.string.recording_error_generic, e.localizedMessage ?: "Kesalahan tidak diketahui")
      )
    }
  }

  private fun prepareOutputTarget(recorder: MediaRecorder, fileName: String) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val relativePath = "${Environment.DIRECTORY_MOVIES}/ScreenRecorder"
      val values =
        ContentValues().apply {
          put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
          put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
          put(MediaStore.Video.Media.RELATIVE_PATH, relativePath)
          put(MediaStore.Video.Media.IS_PENDING, 1)
        }
      val uri =
        contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
          ?: throw IllegalStateException("Gagal membuat entri MediaStore.")
      outputUri = uri
      val pfd =
        contentResolver.openFileDescriptor(uri, "w")
          ?: throw IllegalStateException("Gagal membuka file descriptor MediaStore.")
      outputPfd = pfd
      displayLocation = "$relativePath/$fileName"
      recorder.setOutputFile(pfd.fileDescriptor)
    } else {
      val moviesDir = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
      val folder = File(moviesDir, "ScreenRecorder").apply { mkdirs() }
      val file = File(folder, fileName)
      legacyOutputFile = file
      displayLocation = file.absolutePath
      recorder.setOutputFile(file.absolutePath)
    }
  }

  private fun startTimer() {
    timerJob?.cancel()
    ScreenRecorderStateHolder.setElapsedSeconds(0L)
    timerJob =
      serviceScope.launch {
        var seconds = 0L
        while (isActive && isRecordingActive) {
          delay(1_000L)
          seconds += 1L
          ScreenRecorderStateHolder.setElapsedSeconds(seconds)
        }
      }
  }

  private fun stopRecordingInternal(
    fromSystemCallback: Boolean,
    suppressSuccessEvent: Boolean = false,
  ) {
    if (isStopping) return
    isStopping = true
    isRecordingActive = false
    timerJob?.cancel()
    timerJob = null

    var stopException: Throwable? = null
    try {
      mediaRecorder?.stop()
    } catch (t: Throwable) {
      stopException = t
    }

    releaseMediaResources(unregisterProjection = !fromSystemCallback)
    ScreenRecorderStateHolder.setRecording(false)

    val fileSizeBytes = finalizeOutputAndGetSize()
    if (!suppressSuccessEvent) {
      if (fileSizeBytes <= 0L || (stopException != null && fileSizeBytes < MIN_VALID_MP4_BYTES)) {
        deleteEmptyOutput()
        ScreenRecorderStateHolder.emitEvent(
          RecordingResultEvent.Error(getString(R.string.recording_error_empty))
        )
      } else {
        val sizeMb = fileSizeBytes / (1024.0 * 1024.0)
        ScreenRecorderStateHolder.emitEvent(
          RecordingResultEvent.Saved(locationLabel = displayLocation, sizeMb = sizeMb)
        )
      }
    } else if (fileSizeBytes <= 0L) {
      deleteEmptyOutput()
    }

    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    stopSelf()
  }

  private fun finalizeOutputAndGetSize(): Long {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      val uri = outputUri ?: return 0L
      runCatching {
        val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
        contentResolver.update(uri, values, null, null)
      }

      var sizeBytes = 0L
      runCatching {
        contentResolver
          .query(uri, arrayOf(MediaStore.Video.Media.SIZE), null, null, null)
          ?.use { cursor ->
            if (cursor.moveToFirst()) {
              val idx = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
              if (idx >= 0) sizeBytes = cursor.getLong(idx)
            }
          }
      }
      if (sizeBytes <= 0L) {
        runCatching {
          contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
            if (afd.length > 0L) sizeBytes = afd.length
          }
        }
      }
      return sizeBytes
    } else {
      val file = legacyOutputFile ?: return 0L
      val length = if (file.exists()) file.length() else 0L
      if (length > 0L) {
        MediaScannerConnection.scanFile(this, arrayOf(file.absolutePath), arrayOf("video/mp4"), null)
      }
      return length
    }
  }

  private fun deleteEmptyOutput() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      outputUri?.let { uri ->
        runCatching { contentResolver.delete(uri, null, null) }
      }
      outputUri = null
    } else {
      legacyOutputFile?.let { file ->
        runCatching { if (file.exists()) file.delete() }
      }
      legacyOutputFile = null
    }
  }

  private fun failAndCleanup(errorMessage: String) {
    isRecordingActive = false
    isStopping = true
    timerJob?.cancel()
    timerJob = null
    releaseMediaResources(unregisterProjection = true)
    deleteEmptyOutput()
    ScreenRecorderStateHolder.setRecording(false)
    ScreenRecorderStateHolder.emitEvent(RecordingResultEvent.Error(errorMessage))
    ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    stopSelf()
  }

  private fun releaseMediaResources(unregisterProjection: Boolean) {
    runCatching { virtualDisplay?.release() }
    virtualDisplay = null

    runCatching { mediaRecorder?.reset() }
    runCatching { mediaRecorder?.release() }
    mediaRecorder = null

    runCatching { outputPfd?.close() }
    outputPfd = null

    mediaProjection?.let { projection ->
      runCatching { projection.unregisterCallback(projectionCallback) }
      if (unregisterProjection) {
        runCatching { projection.stop() }
      }
    }
    mediaProjection = null
  }

  private fun createMediaRecorder(): MediaRecorder {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      MediaRecorder(this)
    } else {
      @Suppress("DEPRECATION")
      MediaRecorder()
    }
  }

  private fun getRealScreenMetrics(): Triple<Int, Int, Int> {
    val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    val densityDpi = resources.displayMetrics.densityDpi
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      val bounds = windowManager.currentWindowMetrics.bounds
      Triple(bounds.width(), bounds.height(), densityDpi)
    } else {
      val metrics = DisplayMetrics()
      @Suppress("DEPRECATION")
      windowManager.defaultDisplay.getRealMetrics(metrics)
      Triple(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
    }
  }

  private fun ensureNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = getSystemService(NotificationManager::class.java)
      if (manager.getNotificationChannel(CHANNEL_ID) == null) {
        val channel =
          NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
          ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
          }
        manager.createNotificationChannel(channel)
      }
    }
  }

  private fun buildRecordingNotification(resolution: VideoResolution, fps: Int): Notification {
    val openAppIntent =
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val openAppPendingIntent =
      PendingIntent.getActivity(
        this,
        0,
        openAppIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val stopIntent = Intent(this, ScreenRecorderService::class.java).apply { action = ACTION_STOP }
    val stopPendingIntent =
      PendingIntent.getService(
        this,
        1,
        stopIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(android.R.drawable.presence_video_online)
      .setContentTitle(getString(R.string.notification_recording_title))
      .setContentText(getString(R.string.notification_recording_text, resolution.label, fps))
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setContentIntent(openAppPendingIntent)
      .addAction(
        android.R.drawable.ic_media_pause,
        getString(R.string.notification_stop_action),
        stopPendingIntent,
      )
      .build()
  }

  override fun onDestroy() {
    if (isRecordingActive && !isStopping) {
      stopRecordingInternal(fromSystemCallback = false, suppressSuccessEvent = true)
    } else {
      timerJob?.cancel()
      releaseMediaResources(unregisterProjection = true)
    }
    serviceScope.cancel()
    super.onDestroy()
  }

  companion object {
    private const val CHANNEL_ID = "screen_recorder_channel"
    private const val NOTIFICATION_ID = 1001
    private const val VIRTUAL_DISPLAY_NAME = "ScreenRecorderDisplay"
    private const val MIN_VALID_MP4_BYTES = 128L

    const val ACTION_START = "com.example.recorder.ACTION_START"
    const val ACTION_STOP = "com.example.recorder.ACTION_STOP"

    const val EXTRA_RESULT_CODE = "extra_result_code"
    const val EXTRA_RESULT_DATA = "extra_result_data"
    const val EXTRA_RESOLUTION_NAME = "extra_resolution_name"
    const val EXTRA_FPS = "extra_fps"
    const val EXTRA_RECORD_AUDIO = "extra_record_audio"

    fun startService(
      context: Context,
      resultCode: Int,
      resultData: Intent,
      settings: RecorderSettings,
    ) {
      val intent =
        Intent(context, ScreenRecorderService::class.java).apply {
          action = ACTION_START
          putExtra(EXTRA_RESULT_CODE, resultCode)
          putExtra(EXTRA_RESULT_DATA, resultData)
          putExtra(EXTRA_RESOLUTION_NAME, settings.resolution.name)
          putExtra(EXTRA_FPS, settings.fps.fps)
          putExtra(EXTRA_RECORD_AUDIO, settings.recordMicrophone)
        }
      ContextCompat.startForegroundService(context, intent)
    }

    fun stopService(context: Context) {
      val intent = Intent(context, ScreenRecorderService::class.java).apply { action = ACTION_STOP }
      context.startService(intent)
    }

    /**
     * Calculates output dimensions matching the device's real screen aspect ratio,
     * keeping both width and height even (multiple of 2) for H.264 encoder compatibility.
     */
    fun computeVideoSize(
      screenWidthPx: Int,
      screenHeightPx: Int,
      shortSidePx: Int,
    ): Pair<Int, Int> {
      val targetShort = makeEven(shortSidePx)
      if (screenWidthPx <= 0 || screenHeightPx <= 0) {
        return targetShort to makeEven((targetShort * 16.0 / 9.0).roundToInt())
      }

      return if (screenWidthPx <= screenHeightPx) {
        val ratio = screenHeightPx.toDouble() / screenWidthPx.toDouble()
        val height = makeEven((targetShort * ratio).roundToInt())
        targetShort to height
      } else {
        val ratio = screenWidthPx.toDouble() / screenHeightPx.toDouble()
        val width = makeEven((targetShort * ratio).roundToInt())
        width to targetShort
      }
    }

    fun makeEven(value: Int): Int {
      val clamped = value.coerceAtLeast(2)
      return (clamped + 1) and 1.inv()
    }

    fun generateFileName(date: Date = Date()): String {
      val formatter = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
      return "rekaman_${formatter.format(date)}.mp4"
    }
  }
}
