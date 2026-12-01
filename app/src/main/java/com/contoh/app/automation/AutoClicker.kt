package com.contoh.app.automation

import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Executes sequential auto-click targets and optional vertical swipe gestures
 * through [AutomationAccessibilityService.dispatchGestureAsync].
 */
class AutoClicker(
  private val scope: CoroutineScope,
  private val repository: MacroRepository,
  private val screenSizeProvider: () -> Pair<Int, Int>,
) {

  private var job: Job? = null
  @Volatile private var isPaused = false

  fun startOrTogglePause() {
    val service = AutomationAccessibilityService.instance
    if (service == null) {
      AutomationRuntimeStateHolder.emitMessage(
        "Aktifkan izin Aksesibilitas terlebih dahulu."
      )
      return
    }

    if (job?.isActive == true) {
      isPaused = !isPaused
      AutomationRuntimeStateHolder.setAutoClickState(running = true, paused = isPaused)
      return
    }

    val config = repository.autoClickConfig.value
    val targets = AutomationRuntimeStateHolder.clickTargets.value
    if (targets.isEmpty() && !config.includeSwipe) {
      AutomationRuntimeStateHolder.emitMessage(
        "Tambahkan minimal satu titik klik (+) atau aktifkan Geser di Pengaturan."
      )
      return
    }

    isPaused = false
    AutomationRuntimeStateHolder.setAutoClickState(running = true, paused = false)

    job =
      scope.launch {
        val startTimeMs = SystemClock.uptimeMillis()
        var completedActions = 0
        val maxDuration = GestureDescription.getMaxGestureDuration().toLong()

        try {
          while (isActive) {
            val currentConfig = repository.autoClickConfig.value
            val currentTargets = AutomationRuntimeStateHolder.clickTargets.value

            if (
              currentConfig.autoStopMinutes > 0 &&
                SystemClock.uptimeMillis() - startTimeMs >=
                  currentConfig.autoStopMinutes * 60_000L
            ) {
              AutomationRuntimeStateHolder.emitMessage(
                "Auto Click berhenti otomatis (batas waktu tercapai)."
              )
              break
            }

            if (isPaused) {
              delay(80L)
              continue
            }

            if (currentTargets.isEmpty() && !currentConfig.includeSwipe) {
              AutomationRuntimeStateHolder.emitMessage("Tidak ada titik klik aktif.")
              break
            }

            for (target in currentTargets) {
              if (!isActive) break
              while (isActive && isPaused) {
                delay(80L)
              }
              if (!isActive) break

              if (
                currentConfig.autoStopMinutes > 0 &&
                  SystemClock.uptimeMillis() - startTimeMs >=
                    currentConfig.autoStopMinutes * 60_000L
              ) {
                AutomationRuntimeStateHolder.emitMessage(
                  "Auto Click berhenti otomatis (batas waktu tercapai)."
                )
                return@launch
              }

              val activeService = AutomationAccessibilityService.instance
              if (activeService == null) {
                AutomationRuntimeStateHolder.emitMessage("Layanan Aksesibilitas terputus.")
                return@launch
              }

              val (screenW, screenH) = screenSizeProvider()
              val x = (target.xPercent * screenW).coerceIn(1f, (screenW - 1).coerceAtLeast(1).toFloat())
              val y = (target.yPercent * screenH).coerceIn(1f, (screenH - 1).coerceAtLeast(1).toFloat())

              val path = Path().apply { moveTo(x, y) }
              val duration = currentConfig.clickMode.durationMs.coerceIn(20L, maxDuration)
              val gesture =
                GestureDescription.Builder()
                  .addStroke(GestureDescription.StrokeDescription(path, 0L, duration))
                  .build()

              val completed = activeService.dispatchGestureAsync(gesture)
              if (!completed) {
                AutomationRuntimeStateHolder.emitMessage(
                  "Auto Click dihentikan karena gestur dibatalkan sistem."
                )
                return@launch
              }

              completedActions++
              if (currentConfig.repeatCount > 0 && completedActions >= currentConfig.repeatCount) {
                AutomationRuntimeStateHolder.emitMessage(
                  "Auto Click selesai ($completedActions klik)."
                )
                return@launch
              }

              waitInterruptibly(currentConfig.intervalMs.coerceAtLeast(100L))
            }

            if (currentConfig.includeSwipe && isActive) {
              while (isActive && isPaused) {
                delay(80L)
              }
              if (!isActive) break

              val activeService = AutomationAccessibilityService.instance
              if (activeService == null) {
                AutomationRuntimeStateHolder.emitMessage("Layanan Aksesibilitas terputus.")
                return@launch
              }

              val (screenW, screenH) = screenSizeProvider()
              val centerX = (screenW * 0.5f).coerceIn(1f, (screenW - 1).coerceAtLeast(1).toFloat())
              val halfDist = (screenH * currentConfig.swipeDistancePercent) * 0.5f
              val midY = screenH * 0.5f
              val minY = 20f.coerceAtMost(screenH * 0.25f)
              val maxY = (screenH - 20f).coerceAtLeast(minY + 10f)

              val (startY, endY) =
                when (currentConfig.swipeDirection) {
                  SwipeDirection.UP ->
                    (midY + halfDist).coerceIn(minY, maxY) to
                      (midY - halfDist).coerceIn(minY, maxY)
                  SwipeDirection.DOWN ->
                    (midY - halfDist).coerceIn(minY, maxY) to
                      (midY + halfDist).coerceIn(minY, maxY)
                }

              val swipePath =
                Path().apply {
                  moveTo(centerX, startY)
                  lineTo(centerX, endY)
                }
              val swipeDuration =
                currentConfig.swipeDurationMs.coerceIn(100L, maxDuration)
              val swipeGesture =
                GestureDescription.Builder()
                  .addStroke(GestureDescription.StrokeDescription(swipePath, 0L, swipeDuration))
                  .build()

              val completed = activeService.dispatchGestureAsync(swipeGesture)
              if (!completed) {
                AutomationRuntimeStateHolder.emitMessage(
                  "Auto Click geser dibatalkan oleh sistem."
                )
                return@launch
              }

              if (currentTargets.isEmpty()) {
                completedActions++
                if (currentConfig.repeatCount > 0 && completedActions >= currentConfig.repeatCount) {
                  AutomationRuntimeStateHolder.emitMessage(
                    "Auto Geser selesai ($completedActions kali)."
                  )
                  return@launch
                }
              }

              waitInterruptibly(currentConfig.intervalMs.coerceAtLeast(100L))
            }
          }
        } finally {
          isPaused = false
          AutomationRuntimeStateHolder.setAutoClickState(running = false, paused = false)
        }
      }
  }

  private suspend fun waitInterruptibly(totalMs: Long) {
    var remaining = totalMs
    while (remaining > 0L) {
      if (isPaused) {
        delay(80L)
        continue
      }
      val step = remaining.coerceAtMost(50L)
      delay(step)
      remaining -= step
    }
  }

  fun stop() {
    isPaused = false
    job?.cancel()
    job = null
    AutomationRuntimeStateHolder.setAutoClickState(running = false, paused = false)
  }
}
