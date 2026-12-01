package com.contoh.app.automation

import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.hypot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Full-screen transparent overlay that records user taps, long-presses, and swipes,
 * simplifies long paths via Ramer-Douglas-Peucker, and forwards each gesture to the app below
 * using [WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE] to avoid intercepting its own replay.
 */
class GestureRecorder(
  private val context: Context,
  private val windowManager: WindowManager,
  private val scope: CoroutineScope,
  private val repository: MacroRepository,
  private val screenSizeProvider: () -> Pair<Int, Int>,
  private val onBringFloatingPanelToFront: () -> Unit,
) {

  private var captureView: View? = null
  private var captureParams: WindowManager.LayoutParams? = null

  private val recordedActions = mutableListOf<MacroAction>()
  private val currentPoints = mutableListOf<GesturePoint>()
  private var gestureStartTimeMs = 0L
  private var lastGestureEndTimeMs = 0L
  private var lastSampleTimeMs = 0L
  private var maxDistFromStartPx = 0f
  private val touchSlopPx = ViewConfiguration.get(context).scaledTouchSlop.toFloat().coerceAtLeast(20f)

  val isRecording: Boolean
    get() = captureView != null

  @SuppressLint("ClickableViewAccessibility")
  fun startRecording() {
    if (captureView != null) return
    val service = AutomationAccessibilityService.instance
    if (service == null) {
      AutomationRuntimeStateHolder.emitMessage(
        "Aktifkan izin Aksesibilitas terlebih dahulu untuk merekam & meneruskan gestur."
      )
      return
    }

    recordedActions.clear()
    currentPoints.clear()
    lastGestureEndTimeMs = 0L

    val overlayType =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
      } else {
        @Suppress("DEPRECATION")
        WindowManager.LayoutParams.TYPE_PHONE
      }

    val baseFlags =
      WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

    val params =
      WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        overlayType,
        baseFlags,
        PixelFormat.TRANSLUCENT,
      ).apply {
        gravity = Gravity.TOP or Gravity.START
      }

    val view =
      View(context).apply {
        // Nearly invisible tint so touch surface stays active across OEMs
        setBackgroundColor(Color.argb(8, 15, 23, 42))
        setOnTouchListener { _, event ->
          handleTouchEvent(event, baseFlags)
          true
        }
      }

    captureParams = params
    captureView = view
    runCatching {
      windowManager.addView(view, params)
      // Ensure floating control panel remains on top so "Berhenti Rekam" is always clickable
      onBringFloatingPanelToFront()
      AutomationRuntimeStateHolder.setRecordingMacro(true)
    }.onFailure {
      captureView = null
      captureParams = null
      AutomationRuntimeStateHolder.setRecordingMacro(false)
      AutomationRuntimeStateHolder.emitMessage("Gagal membuka overlay perekam gestur.")
    }
  }

  private fun handleTouchEvent(event: MotionEvent, baseFlags: Int) {
    val nowMs = SystemClock.uptimeMillis()
    val (screenW, screenH) = screenSizeProvider()
    val safeW = screenW.coerceAtLeast(1).toFloat()
    val safeH = screenH.coerceAtLeast(1).toFloat()
    val rawX = event.rawX.coerceIn(1f, safeW)
    val rawY = event.rawY.coerceIn(1f, safeH)

    when (event.actionMasked) {
      MotionEvent.ACTION_DOWN -> {
        currentPoints.clear()
        gestureStartTimeMs = nowMs
        lastSampleTimeMs = nowMs
        maxDistFromStartPx = 0f
        currentPoints.add(
          GesturePoint(
            xPx = rawX,
            yPx = rawY,
            xPercent = (rawX / safeW).coerceIn(0f, 1f),
            yPercent = (rawY / safeH).coerceIn(0f, 1f),
            tOffsetMs = 0L,
          )
        )
      }

      MotionEvent.ACTION_MOVE -> {
        val first = currentPoints.firstOrNull() ?: return
        val dist = hypot(rawX - first.xPx, rawY - first.yPx)
        if (dist > maxDistFromStartPx) {
          maxDistFromStartPx = dist
        }
        if (nowMs - lastSampleTimeMs >= SAMPLE_INTERVAL_MS) {
          lastSampleTimeMs = nowMs
          currentPoints.add(
            GesturePoint(
              xPx = rawX,
              yPx = rawY,
              xPercent = (rawX / safeW).coerceIn(0f, 1f),
              yPercent = (rawY / safeH).coerceIn(0f, 1f),
              tOffsetMs = (nowMs - gestureStartTimeMs).coerceAtLeast(0L),
            )
          )
        }
      }

      MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
        val first = currentPoints.firstOrNull() ?: return
        val dist = hypot(rawX - first.xPx, rawY - first.yPx)
        if (dist > maxDistFromStartPx) {
          maxDistFromStartPx = dist
        }
        val durationMs = (nowMs - gestureStartTimeMs).coerceAtLeast(25L)

        // Ensure end point is captured
        val last = currentPoints.lastOrNull()
        if (last == null || last.xPx != rawX || last.yPx != rawY) {
          currentPoints.add(
            GesturePoint(
              xPx = rawX,
              yPx = rawY,
              xPercent = (rawX / safeW).coerceIn(0f, 1f),
              yPercent = (rawY / safeH).coerceIn(0f, 1f),
              tOffsetMs = durationMs,
            )
          )
        }

        val delayBeforeMs =
          if (lastGestureEndTimeMs == 0L) 0L
          else (gestureStartTimeMs - lastGestureEndTimeMs).coerceAtLeast(0L)
        lastGestureEndTimeMs = nowMs

        val actionType =
          when {
            maxDistFromStartPx >= touchSlopPx -> ActionType.SWIPE
            durationMs >= LONG_PRESS_THRESHOLD_MS -> ActionType.LONG_PRESS
            else -> ActionType.TAP
          }

        val finalPoints =
          if (actionType == ActionType.SWIPE) {
            simplifyPointsRdp(currentPoints.toList(), epsilonPx = 4.0f)
          } else {
            listOf(first)
          }

        val action =
          MacroAction(
            type = actionType,
            points = finalPoints,
            delayBeforeMs = delayBeforeMs,
            durationMs = durationMs,
          )
        recordedActions.add(action)
        currentPoints.clear()

        forwardGestureToUnderlyingApp(action, baseFlags)
      }
    }
  }

  private fun forwardGestureToUnderlyingApp(action: MacroAction, baseFlags: Int) {
    val service = AutomationAccessibilityService.instance ?: return
    val view = captureView ?: return
    val params = captureParams ?: return
    if (action.points.isEmpty()) return

    val maxGestureDuration = GestureDescription.getMaxGestureDuration().toLong()
    val duration = action.durationMs.coerceIn(25L, maxGestureDuration)
    val path =
      Path().apply {
        moveTo(action.points.first().xPx, action.points.first().yPx)
        for (i in 1 until action.points.size) {
          lineTo(action.points[i].xPx, action.points[i].yPx)
        }
      }
    val gesture =
      GestureDescription.Builder()
        .addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
        .build()

    // Make capture overlay temporarily untouchable so replayed touch goes through to app below
    params.flags = baseFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    runCatching { windowManager.updateViewLayout(view, params) }

    scope.launch {
      try {
        service.dispatchGestureAsync(gesture)
      } finally {
        val activeView = captureView
        val activeParams = captureParams
        if (activeView != null && activeParams != null) {
          activeParams.flags = baseFlags
          runCatching { windowManager.updateViewLayout(activeView, activeParams) }
        }
      }
    }
  }

  fun stopAndSave() {
    val view = captureView
    captureView = null
    captureParams = null
    if (view != null) {
      runCatching { windowManager.removeView(view) }
    }
    AutomationRuntimeStateHolder.setRecordingMacro(false)

    val actionsSnapshot = recordedActions.toList()
    recordedActions.clear()
    currentPoints.clear()

    if (actionsSnapshot.isEmpty()) {
      AutomationRuntimeStateHolder.emitMessage("Rekaman macro dibatalkan (belum ada gestur).")
      return
    }

    val now = System.currentTimeMillis()
    val formattedName =
      "Macro ${SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(now))}"
    val macro =
      Macro(
        id = UUID.randomUUID().toString(),
        name = formattedName,
        createdAt = now,
        actions = actionsSnapshot,
      )

    scope.launch {
      repository.saveMacro(macro)
      AutomationRuntimeStateHolder.emitMessage(
        "Macro tersimpan: $formattedName (${actionsSnapshot.size} gestur)"
      )
    }
  }

  fun cancelWithoutSaving() {
    val view = captureView
    captureView = null
    captureParams = null
    if (view != null) {
      runCatching { windowManager.removeView(view) }
    }
    recordedActions.clear()
    currentPoints.clear()
    AutomationRuntimeStateHolder.setRecordingMacro(false)
  }

  companion object {
    private const val SAMPLE_INTERVAL_MS = 20L
    private const val LONG_PRESS_THRESHOLD_MS = 450L
  }
}
