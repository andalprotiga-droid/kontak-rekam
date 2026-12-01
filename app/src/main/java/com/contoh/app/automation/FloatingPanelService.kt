package com.contoh.app.automation

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.recorder.ScreenRecorderStateHolder
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground service hosting the optional floating automation panel, draggable numbered
 * auto-click markers, macro gesture capture overlay, and emergency stop controls.
 */
class FloatingPanelService : Service() {

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

  private lateinit var windowManager: WindowManager
  private lateinit var repository: MacroRepository
  private lateinit var autoClicker: AutoClicker
  private lateinit var macroPlayer: MacroPlayer
  private lateinit var gestureRecorder: GestureRecorder

  private var panelView: View? = null
  private var panelParams: WindowManager.LayoutParams? = null
  private var settingsOverlayView: View? = null

  private var startPauseButton: Button? = null
  private var recordMacroButton: Button? = null
  private var stopButton: Button? = null

  private val targetViews = mutableMapOf<Int, Pair<View, WindowManager.LayoutParams>>()
  private var nextTargetId = 1

  private var isPanelManuallyHidden = false

  private val screenOffReceiver =
    object : BroadcastReceiver() {
      override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.action == Intent.ACTION_SCREEN_OFF) {
          stopAllAutomation()
        }
      }
    }

  override fun onCreate() {
    super.onCreate()
    windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    repository = MacroRepository.getInstance(applicationContext)
    serviceScope.launch { repository.loadMacros() }

    autoClicker =
      AutoClicker(
        scope = serviceScope,
        repository = repository,
        screenSizeProvider = ::getScreenDimensions,
      )
    macroPlayer =
      MacroPlayer(
        scope = serviceScope,
        repository = repository,
        screenSizeProvider = ::getScreenDimensions,
      )
    gestureRecorder =
      GestureRecorder(
        context = this,
        windowManager = windowManager,
        scope = serviceScope,
        repository = repository,
        screenSizeProvider = ::getScreenDimensions,
        onBringFloatingPanelToFront = ::bringPanelToFront,
      )

    runCatching {
      registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    observeRuntimeFlows()
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (!Settings.canDrawOverlays(this)) {
      AutomationRuntimeStateHolder.emitMessage(
        "Izin tampil di atas aplikasi lain (Overlay) belum diberikan."
      )
      stopSelf()
      return START_NOT_STICKY
    }

    startForegroundServiceNotification()
    AutomationRuntimeStateHolder.setFloatingPanelRunning(true)

    when (intent?.action) {
      ACTION_SHOW_PANEL -> {
        isPanelManuallyHidden = false
        AutomationRuntimeStateHolder.setPanelHiddenByRecording(false)
        ensurePanelAttached()
        setOverlayVisibility(visible = true)
      }

      ACTION_STOP_ALL -> {
        stopAllAutomation()
      }

      ACTION_CLOSE_SERVICE -> {
        stopAllAutomation()
        stopSelf()
      }

      ACTION_PLAY_MACRO -> {
        ensurePanelAttached()
        val macroId = intent.getStringExtra(EXTRA_MACRO_ID)
        if (macroId != null) {
          serviceScope.launch {
            if (repository.macros.value.isEmpty()) {
              repository.loadMacros()
            }
            val macro = repository.macros.value.firstOrNull { it.id == macroId }
            if (macro != null) {
              autoClicker.stop()
              if (gestureRecorder.isRecording) gestureRecorder.cancelWithoutSaving()
              macroPlayer.play(macro)
            }
          }
        }
      }

      else -> {
        ensurePanelAttached()
      }
    }
    return START_NOT_STICKY
  }

  private fun observeRuntimeFlows() {
    // Auto-hide panel when screen recording is active and user enabled hiding
    serviceScope.launch {
      combine(
        ScreenRecorderStateHolder.isRecording,
        repository.hidePanelDuringScreenRecording,
      ) { isScreenRecording, hideEnabled ->
        isScreenRecording && hideEnabled
      }.collect { shouldHide ->
        if (shouldHide) {
          isPanelManuallyHidden = true
          AutomationRuntimeStateHolder.setPanelHiddenByRecording(true)
          setOverlayVisibility(visible = false)
        }
      }
    }

    serviceScope.launch {
      AutomationRuntimeStateHolder.emergencyStopEvents.collect {
        stopAllAutomation()
      }
    }

    serviceScope.launch {
      combine(
        AutomationRuntimeStateHolder.isAutoClickRunning,
        AutomationRuntimeStateHolder.isAutoClickPaused,
        AutomationRuntimeStateHolder.isRecordingMacro,
        AutomationRuntimeStateHolder.isPlayingMacro,
      ) { acRunning, acPaused, recMacro, playMacro ->
        Quad(acRunning, acPaused, recMacro, playMacro)
      }.collect { (acRunning, acPaused, recMacro, playMacro) ->
        updatePanelButtons(acRunning, acPaused, recMacro, playMacro)
        updateNotification(acRunning || recMacro || playMacro)
      }
    }
  }

  private data class Quad(
    val acRunning: Boolean,
    val acPaused: Boolean,
    val recMacro: Boolean,
    val playMacro: Boolean,
  )

  private fun startForegroundServiceNotification() {
    ensureNotificationChannel()
    val notification = buildNotification(isRunningAutomation = false)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      ServiceCompat.startForeground(
        this,
        NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
      )
    } else {
      startForeground(NOTIFICATION_ID, notification)
    }
  }

  private fun updateNotification(isRunningAutomation: Boolean) {
    val manager = getSystemService(NotificationManager::class.java)
    manager.notify(NOTIFICATION_ID, buildNotification(isRunningAutomation))
  }

  private fun ensureNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = getSystemService(NotificationManager::class.java)
      if (manager.getNotificationChannel(CHANNEL_ID) == null) {
        val channel =
          NotificationChannel(
            CHANNEL_ID,
            getString(R.string.automation_notif_channel_name),
            NotificationManager.IMPORTANCE_LOW,
          ).apply {
            description = getString(R.string.automation_notif_channel_desc)
            setShowBadge(false)
          }
        manager.createNotificationChannel(channel)
      }
    }
  }

  private fun buildNotification(isRunningAutomation: Boolean): Notification {
    val openAppIntent =
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val openPendingIntent =
      PendingIntent.getActivity(
        this,
        10,
        openAppIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val showPanelIntent =
      Intent(this, FloatingPanelService::class.java).apply { action = ACTION_SHOW_PANEL }
    val showPanelPendingIntent =
      PendingIntent.getService(
        this,
        11,
        showPanelIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val stopIntent =
      Intent(this, FloatingPanelService::class.java).apply { action = ACTION_STOP_ALL }
    val stopPendingIntent =
      PendingIntent.getService(
        this,
        12,
        stopIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val title =
      if (isRunningAutomation) {
        getString(R.string.automation_notif_running)
      } else {
        getString(R.string.automation_notif_title)
      }

    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(android.R.drawable.ic_menu_compass)
      .setContentTitle(title)
      .setContentText("Ketuk Tampilkan Panel atau Stop Darurat kapan saja")
      .setOngoing(true)
      .setOnlyAlertOnce(true)
      .setContentIntent(openPendingIntent)
      .addAction(
        android.R.drawable.ic_menu_view,
        getString(R.string.automation_notif_show_panel),
        showPanelPendingIntent,
      )
      .addAction(
        android.R.drawable.ic_media_pause,
        getString(R.string.automation_notif_stop),
        stopPendingIntent,
      )
      .build()
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun ensurePanelAttached() {
    if (panelView != null) return

    val overlayType = getOverlayWindowType()
    val params =
      WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        overlayType,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT,
      ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = dpToPx(16)
        y = dpToPx(140)
      }

    val container =
      LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dpToPx(8), dpToPx(8), dpToPx(8), dpToPx(8))
        background =
          GradientDrawable().apply {
            setColor(Color.argb(238, 15, 23, 42))
            cornerRadius = dpToPx(16).toFloat()
            setStroke(dpToPx(1), Color.argb(90, 148, 163, 184))
          }
      }

    val dragHandle =
      TextView(this).apply {
        text = "⋮⋮ Otomasi"
        textSize = 11f
        setTextColor(Color.parseColor("#CBD5E1"))
        gravity = Gravity.CENTER
        setPadding(dpToPx(6), dpToPx(4), dpToPx(6), dpToPx(6))
        setOnTouchListener(createDragTouchListener(params) { container })
      }
    container.addView(dragHandle)

    val startBtn =
      createPanelButton("Mulai", "#0B57D0") {
        if (gestureRecorder.isRecording) return@createPanelButton
        macroPlayer.stop()
        autoClicker.startOrTogglePause()
      }
    startPauseButton = startBtn
    container.addView(startBtn)

    val stopBtn =
      createPanelButton("Stop", "#DC2626") {
        stopAllAutomation()
      }
    stopButton = stopBtn
    container.addView(stopBtn)

    val addPointBtn =
      createPanelButton("Tambah Titik (+)", "#1E293B") {
        addClickTarget()
      }
    container.addView(addPointBtn)

    val recBtn =
      createPanelButton("Rekam", "#0F766E") {
        if (gestureRecorder.isRecording) {
          gestureRecorder.stopAndSave()
        } else {
          autoClicker.stop()
          macroPlayer.stop()
          gestureRecorder.startRecording()
        }
      }
    recordMacroButton = recBtn
    container.addView(recBtn)

    val settingsBtn =
      createPanelButton("Pengaturan", "#334155") {
        showQuickSettingsOverlay()
      }
    container.addView(settingsBtn)

    val closeBtn =
      createPanelButton("Tutup", "#475569") {
        stopAllAutomation()
        stopSelf()
      }
    container.addView(closeBtn)

    panelParams = params
    panelView = container
    runCatching { windowManager.addView(container, params) }

    if (isPanelManuallyHidden) {
      setOverlayVisibility(visible = false)
    }
  }

  private fun createPanelButton(
    label: String,
    bgColorHex: String,
    onClick: () -> Unit,
  ): Button {
    return Button(this).apply {
      text = label
      textSize = 11.5f
      isAllCaps = false
      setTextColor(Color.WHITE)
      setPadding(dpToPx(10), dpToPx(4), dpToPx(10), dpToPx(4))
      minHeight = dpToPx(36)
      minimumHeight = dpToPx(36)
      background =
        GradientDrawable().apply {
          setColor(Color.parseColor(bgColorHex))
          cornerRadius = dpToPx(10).toFloat()
        }
      val lp =
        LinearLayout.LayoutParams(
          LinearLayout.LayoutParams.MATCH_PARENT,
          LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
          topMargin = dpToPx(4)
        }
      layoutParams = lp
      setOnClickListener { onClick() }
    }
  }

  private fun updatePanelButtons(
    acRunning: Boolean,
    acPaused: Boolean,
    recMacro: Boolean,
    playMacro: Boolean,
  ) {
    startPauseButton?.text =
      when {
        !acRunning -> "Mulai"
        acPaused -> "Lanjut"
        else -> "Jeda"
      }
    recordMacroButton?.text = if (recMacro) "Berhenti Rekam" else "Rekam"
    stopButton?.isEnabled = true
    stopButton?.alpha = if (acRunning || recMacro || playMacro) 1.0f else 0.85f
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun addClickTarget() {
    val (screenW, screenH) = getScreenDimensions()
    val offsetStep = (targetViews.size % 5) * dpToPx(24)
    val initialX = ((screenW * 0.5f) - dpToPx(22) + offsetStep).roundToInt()
    val initialY = ((screenH * 0.5f) - dpToPx(22) + offsetStep).roundToInt()

    val id = nextTargetId++
    val number = targetViews.size + 1
    val overlayType = getOverlayWindowType()
    val params =
      WindowManager.LayoutParams(
        dpToPx(44),
        dpToPx(44),
        overlayType,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
        PixelFormat.TRANSLUCENT,
      ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = initialX
        y = initialY
      }

    val markerView =
      TextView(this).apply {
        text = number.toString()
        textSize = 14f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        background =
          GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(200, 11, 87, 208))
            setStroke(dpToPx(2), Color.WHITE)
          }
      }

    var downRawX = 0f
    var downRawY = 0f
    var initialParamX = 0
    var initialParamY = 0

    markerView.setOnTouchListener { v, event ->
      when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          downRawX = event.rawX
          downRawY = event.rawY
          initialParamX = params.x
          initialParamY = params.y
          true
        }

        MotionEvent.ACTION_MOVE -> {
          params.x = (initialParamX + (event.rawX - downRawX)).roundToInt()
          params.y = (initialParamY + (event.rawY - downRawY)).roundToInt()
          runCatching { windowManager.updateViewLayout(v, params) }
          syncClickTargetsState()
          true
        }

        MotionEvent.ACTION_UP -> {
          syncClickTargetsState()
          true
        }

        else -> false
      }
    }

    targetViews[id] = markerView to params
    runCatching { windowManager.addView(markerView, params) }
    if (isPanelManuallyHidden) {
      markerView.visibility = View.GONE
    }
    syncClickTargetsState()
  }

  private fun clearAllClickTargets() {
    targetViews.values.forEach { (view, _) ->
      runCatching { windowManager.removeView(view) }
    }
    targetViews.clear()
    syncClickTargetsState()
  }

  private fun syncClickTargetsState() {
    val (screenW, screenH) = getScreenDimensions()
    val safeW = screenW.coerceAtLeast(1).toFloat()
    val safeH = screenH.coerceAtLeast(1).toFloat()
    val list =
      targetViews.entries.mapIndexed { index, (id, pair) ->
        val (_, params) = pair
        val centerX = params.x + dpToPx(22)
        val centerY = params.y + dpToPx(22)
        ClickTarget(
          id = id,
          number = index + 1,
          xPx = centerX.toFloat(),
          yPx = centerY.toFloat(),
          xPercent = (centerX / safeW).coerceIn(0f, 1f),
          yPercent = (centerY / safeH).coerceIn(0f, 1f),
        )
      }
    AutomationRuntimeStateHolder.setClickTargets(list)
  }

  private fun showQuickSettingsOverlay() {
    if (settingsOverlayView != null) return
    val current = repository.autoClickConfig.value
    val overlayType = getOverlayWindowType()

    // Focusable so EditText inputs can accept numbers cleanly
    val params =
      WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        overlayType,
        WindowManager.LayoutParams.FLAG_DIM_BEHIND,
        PixelFormat.TRANSLUCENT,
      ).apply {
        dimAmount = 0.45f
      }

    val backdrop =
      LinearLayout(this).apply {
        gravity = Gravity.CENTER
        setPadding(dpToPx(24), dpToPx(24), dpToPx(24), dpToPx(24))
      }

    val card =
      LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dpToPx(18), dpToPx(18), dpToPx(18), dpToPx(18))
        background =
          GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dpToPx(18).toFloat()
          }
      }

    val title =
      TextView(this).apply {
        text = "Pengaturan Auto Click"
        textSize = 17f
        setTextColor(Color.parseColor("#0F172A"))
      }
    card.addView(title)

    val intervalInput =
      EditText(this).apply {
        hint = "Interval klik (ms, min 100)"
        setText(current.intervalMs.toString())
        inputType = android.text.InputType.TYPE_CLASS_NUMBER
      }
    card.addView(labelRow("Interval antar klik (ms, min 100):", intervalInput))

    val repeatInput =
      EditText(this).apply {
        hint = "0 = tak terbatas"
        setText(current.repeatCount.toString())
        inputType = android.text.InputType.TYPE_CLASS_NUMBER
      }
    card.addView(labelRow("Jumlah klik (0 = tak terbatas):", repeatInput))

    val timeoutInput =
      EditText(this).apply {
        hint = "0 = tanpa batas"
        setText(current.autoStopMinutes.toString())
        inputType = android.text.InputType.TYPE_CLASS_NUMBER
      }
    card.addView(labelRow("Batas waktu berhenti (menit, 0 = nonaktif):", timeoutInput))

    val modeGroup = RadioGroup(this)
    val tapRadio = RadioButton(this).apply { text = "Ketuk Biasa" }
    val longRadio = RadioButton(this).apply { text = "Tahan Lama (500 ms)" }
    modeGroup.addView(tapRadio)
    modeGroup.addView(longRadio)
    if (current.clickMode == ClickMode.LONG_PRESS) longRadio.isChecked = true
    else tapRadio.isChecked = true
    card.addView(labelRow("Mode Klik:", modeGroup))

    val swipeCheck =
      CheckBox(this).apply {
        text = "Tambahkan aksi Geser (Swipe)"
        isChecked = current.includeSwipe
      }
    card.addView(swipeCheck)

    val swipeDirGroup = RadioGroup(this)
    val swipeUpRadio = RadioButton(this).apply { text = "Geser ke Atas" }
    val swipeDownRadio = RadioButton(this).apply { text = "Geser ke Bawah" }
    swipeDirGroup.addView(swipeUpRadio)
    swipeDirGroup.addView(swipeDownRadio)
    if (current.swipeDirection == SwipeDirection.DOWN) swipeDownRadio.isChecked = true
    else swipeUpRadio.isChecked = true
    card.addView(swipeDirGroup)

    val swipeDurationInput =
      EditText(this).apply {
        setText(current.swipeDurationMs.toString())
        inputType = android.text.InputType.TYPE_CLASS_NUMBER
      }
    card.addView(labelRow("Durasi geser (ms):", swipeDurationInput))

    val swipeDistanceInput =
      EditText(this).apply {
        setText((current.swipeDistancePercent * 100).roundToInt().toString())
        inputType = android.text.InputType.TYPE_CLASS_NUMBER
      }
    card.addView(labelRow("Jarak geser (% tinggi layar, 10–80):", swipeDistanceInput))

    val clearTargetsBtn =
      Button(this).apply {
        text = "Hapus Semua Titik (${targetViews.size})"
        isAllCaps = false
        setOnClickListener {
          clearAllClickTargets()
          text = "Hapus Semua Titik (0)"
        }
      }
    card.addView(clearTargetsBtn)

    val actionRow =
      LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END
        setPadding(0, dpToPx(10), 0, 0)
      }

    val cancelBtn =
      Button(this).apply {
        text = "Batal"
        isAllCaps = false
        setOnClickListener { dismissQuickSettingsOverlay() }
      }
    val saveBtn =
      Button(this).apply {
        text = "Simpan"
        isAllCaps = false
        setOnClickListener {
          val interval = intervalInput.text.toString().toLongOrNull() ?: 1000L
          val repeat = repeatInput.text.toString().toIntOrNull() ?: 0
          val timeout = timeoutInput.text.toString().toIntOrNull() ?: 0
          val swipeDur = swipeDurationInput.text.toString().toLongOrNull() ?: 350L
          val swipePct = (swipeDistanceInput.text.toString().toIntOrNull() ?: 35) / 100f
          repository.updateAutoClickConfig(
            AutoClickConfig(
              intervalMs = interval,
              repeatCount = repeat,
              clickMode = if (longRadio.isChecked) ClickMode.LONG_PRESS else ClickMode.TAP,
              autoStopMinutes = timeout,
              includeSwipe = swipeCheck.isChecked,
              swipeDirection =
                if (swipeDownRadio.isChecked) SwipeDirection.DOWN else SwipeDirection.UP,
              swipeDurationMs = swipeDur,
              swipeDistancePercent = swipePct,
            )
          )
          dismissQuickSettingsOverlay()
        }
      }

    actionRow.addView(cancelBtn)
    actionRow.addView(saveBtn)
    card.addView(actionRow)

    val scroll = ScrollView(this).apply { addView(card) }
    backdrop.addView(
      scroll,
      LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
      ),
    )

    settingsOverlayView = backdrop
    runCatching { windowManager.addView(backdrop, params) }
  }

  private fun labelRow(label: String, child: View): View {
    return LinearLayout(this).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(0, dpToPx(8), 0, dpToPx(2))
      addView(
        TextView(this@FloatingPanelService).apply {
          text = label
          textSize = 12f
          setTextColor(Color.parseColor("#475569"))
        }
      )
      addView(child)
    }
  }

  private fun dismissQuickSettingsOverlay() {
    settingsOverlayView?.let { view ->
      runCatching { windowManager.removeView(view) }
    }
    settingsOverlayView = null
  }

  private fun bringPanelToFront() {
    val panel = panelView ?: return
    val params = panelParams ?: return
    runCatching {
      windowManager.removeView(panel)
      windowManager.addView(panel, params)
    }
  }

  private fun setOverlayVisibility(visible: Boolean) {
    val visibility = if (visible) View.VISIBLE else View.GONE
    panelView?.visibility = visibility
    targetViews.values.forEach { (view, _) -> view.visibility = visibility }
  }

  private fun stopAllAutomation() {
    autoClicker.stop()
    macroPlayer.stop()
    if (gestureRecorder.isRecording) {
      gestureRecorder.stopAndSave()
    }
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun createDragTouchListener(
    params: WindowManager.LayoutParams,
    viewProvider: () -> View,
  ): View.OnTouchListener {
    var downX = 0f
    var downY = 0f
    var initialX = 0
    var initialY = 0
    return View.OnTouchListener { _, event ->
      when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          downX = event.rawX
          downY = event.rawY
          initialX = params.x
          initialY = params.y
          true
        }

        MotionEvent.ACTION_MOVE -> {
          params.x = (initialX + (event.rawX - downX)).roundToInt()
          params.y = (initialY + (event.rawY - downY)).roundToInt()
          runCatching { windowManager.updateViewLayout(viewProvider(), params) }
          true
        }

        else -> false
      }
    }
  }

  private fun getOverlayWindowType(): Int {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    } else {
      @Suppress("DEPRECATION")
      WindowManager.LayoutParams.TYPE_PHONE
    }
  }

  private fun getScreenDimensions(): Pair<Int, Int> {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      val bounds = windowManager.currentWindowMetrics.bounds
      bounds.width() to bounds.height()
    } else {
      val metrics = DisplayMetrics()
      @Suppress("DEPRECATION")
      windowManager.defaultDisplay.getRealMetrics(metrics)
      metrics.widthPixels to metrics.heightPixels
    }
  }

  private fun dpToPx(dp: Int): Int {
    return (dp * resources.displayMetrics.density).roundToInt()
  }

  override fun onDestroy() {
    runCatching { unregisterReceiver(screenOffReceiver) }
    stopAllAutomation()
    dismissQuickSettingsOverlay()
    clearAllClickTargets()
    panelView?.let { runCatching { windowManager.removeView(it) } }
    panelView = null
    AutomationRuntimeStateHolder.setFloatingPanelRunning(false)
    serviceScope.cancel()
    super.onDestroy()
  }

  companion object {
    private const val CHANNEL_ID = "automation_panel_channel"
    private const val NOTIFICATION_ID = 2002

    const val ACTION_START = "com.contoh.app.automation.ACTION_START"
    const val ACTION_SHOW_PANEL = "com.contoh.app.automation.ACTION_SHOW_PANEL"
    const val ACTION_STOP_ALL = "com.contoh.app.automation.ACTION_STOP_ALL"
    const val ACTION_CLOSE_SERVICE = "com.contoh.app.automation.ACTION_CLOSE_SERVICE"
    const val ACTION_PLAY_MACRO = "com.contoh.app.automation.ACTION_PLAY_MACRO"
    const val EXTRA_MACRO_ID = "extra_macro_id"

    fun startPanel(context: Context) {
      val intent =
        Intent(context, FloatingPanelService::class.java).apply { action = ACTION_START }
      ContextCompat.startForegroundService(context, intent)
    }

    fun stopPanel(context: Context) {
      val intent =
        Intent(context, FloatingPanelService::class.java).apply { action = ACTION_CLOSE_SERVICE }
      context.startService(intent)
    }

    fun emergencyStop(context: Context) {
      AutomationRuntimeStateHolder.requestEmergencyStop()
      val intent =
        Intent(context, FloatingPanelService::class.java).apply { action = ACTION_STOP_ALL }
      runCatching { context.startService(intent) }
    }

    fun playMacro(context: Context, macroId: String) {
      val intent =
        Intent(context, FloatingPanelService::class.java).apply {
          action = ACTION_PLAY_MACRO
          putExtra(EXTRA_MACRO_ID, macroId)
        }
      ContextCompat.startForegroundService(context, intent)
    }
  }
}
