package com.contoh.app.automation

import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Build
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Replays saved [Macro] sequences using relative timestamps and scaled screen percentages.
 */
class MacroPlayer(
  private val scope: CoroutineScope,
  private val repository: MacroRepository,
  private val screenSizeProvider: () -> Pair<Int, Int>,
) {

  private var playbackJob: Job? = null

  fun play(macro: Macro) {
    val service = AutomationAccessibilityService.instance
    if (service == null) {
      AutomationRuntimeStateHolder.emitMessage(
        "Aktifkan izin Aksesibilitas terlebih dahulu."
      )
      return
    }

    if (macro.actions.isEmpty()) {
      AutomationRuntimeStateHolder.emitMessage("Macro kosong, tidak ada gestur untuk diputar.")
      return
    }

    stop()

    val playbackConfig = repository.playbackConfig.value
    AutomationRuntimeStateHolder.setPlayingMacro(playing = true, macroId = macro.id)

    playbackJob =
      scope.launch {
        var warnedLegacyLimit = false
        val maxGestureDuration = GestureDescription.getMaxGestureDuration().toLong()

        try {
          var iteration = 0
          while (
            isActive &&
              (playbackConfig.repeatCount == 0 || iteration < playbackConfig.repeatCount)
          ) {
            if (iteration > 0 && playbackConfig.delayBetweenRepeatsMs > 0L) {
              delay(playbackConfig.delayBetweenRepeatsMs)
            }

            for (action in macro.actions) {
              if (!isActive) break

              val scaledDelay =
                (action.delayBeforeMs / playbackConfig.speed.multiplier)
                  .roundToLong()
                  .coerceAtLeast(0L)
              if (scaledDelay > 0L) {
                delay(scaledDelay)
              }
              if (!isActive) break

              val activeService = AutomationAccessibilityService.instance
              if (activeService == null) {
                AutomationRuntimeStateHolder.emitMessage("Layanan Aksesibilitas terputus.")
                return@launch
              }

              val (screenW, screenH) = screenSizeProvider()
              val result =
                dispatchAction(
                  service = activeService,
                  action = action,
                  speedMultiplier = playbackConfig.speed.multiplier,
                  screenWidth = screenW,
                  screenHeight = screenH,
                  maxGestureDuration = maxGestureDuration,
                  onLegacyLongGestureClamped = {
                    if (!warnedLegacyLimit) {
                      warnedLegacyLimit = true
                      AutomationRuntimeStateHolder.emitMessage(
                        "Android 7.x membatasi gestur panjang ke gestur sederhana."
                      )
                    }
                  },
                )

              if (!result) {
                AutomationRuntimeStateHolder.emitMessage(
                  "Macro dihentikan karena gestur dibatalkan sistem."
                )
                return@launch
              }
            }

            iteration++
          }

          if (isActive) {
            AutomationRuntimeStateHolder.emitMessage("Macro \"${macro.name}\" selesai diputar.")
          }
        } finally {
          AutomationRuntimeStateHolder.setPlayingMacro(playing = false, macroId = null)
        }
      }
  }

  private suspend fun dispatchAction(
    service: AutomationAccessibilityService,
    action: MacroAction,
    speedMultiplier: Float,
    screenWidth: Int,
    screenHeight: Int,
    maxGestureDuration: Long,
    onLegacyLongGestureClamped: () -> Unit,
  ): Boolean {
    if (action.points.isEmpty()) return true

    val maxW = (screenWidth - 1).coerceAtLeast(1).toFloat()
    val maxH = (screenHeight - 1).coerceAtLeast(1).toFloat()
    fun toScreenX(pt: GesturePoint): Float = (pt.xPercent * screenWidth).coerceIn(1f, maxW)
    fun toScreenY(pt: GesturePoint): Float = (pt.yPercent * screenHeight).coerceIn(1f, maxH)

    val scaledDuration =
      (action.durationMs / speedMultiplier).roundToLong().coerceAtLeast(25L)

    if (action.type != ActionType.SWIPE || action.points.size == 1) {
      val pt = action.points.first()
      val path = Path().apply { moveTo(toScreenX(pt), toScreenY(pt)) }
      val clampedDuration = scaledDuration.coerceAtMost(maxGestureDuration)
      if (scaledDuration > maxGestureDuration && Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
        onLegacyLongGestureClamped()
      }
      val gesture =
        GestureDescription.Builder()
          .addStroke(GestureDescription.StrokeDescription(path, 0L, clampedDuration))
          .build()
      return service.dispatchGestureAsync(gesture)
    }

    // Swipe with >= 2 points
    if (scaledDuration <= maxGestureDuration || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
      if (scaledDuration > maxGestureDuration) {
        onLegacyLongGestureClamped()
      }
      val path =
        Path().apply {
          moveTo(toScreenX(action.points.first()), toScreenY(action.points.first()))
          for (i in 1 until action.points.size) {
            lineTo(toScreenX(action.points[i]), toScreenY(action.points[i]))
          }
        }
      val clampedDuration = scaledDuration.coerceAtMost(maxGestureDuration)
      val gesture =
        GestureDescription.Builder()
          .addStroke(GestureDescription.StrokeDescription(path, 0L, clampedDuration))
          .build()
      return service.dispatchGestureAsync(gesture)
    }

    // API 26+: split ultra-long gestures using StrokeDescription(..., willContinue = true)
    val segmentCount = ((scaledDuration + maxGestureDuration - 1L) / maxGestureDuration).toInt()
    val pts = action.points
    for (seg in 0 until segmentCount) {
      val startIdx = ((seg.toFloat() / segmentCount) * (pts.size - 1)).roundToInt()
      val endIdx =
        (((seg + 1).toFloat() / segmentCount) * (pts.size - 1))
          .roundToInt()
          .coerceAtLeast((startIdx + 1).coerceAtMost(pts.lastIndex))

      val segPath =
        Path().apply {
          moveTo(toScreenX(pts[startIdx]), toScreenY(pts[startIdx]))
          for (idx in (startIdx + 1)..endIdx) {
            lineTo(toScreenX(pts[idx]), toScreenY(pts[idx]))
          }
        }
      val segDuration =
        if (seg == segmentCount - 1) {
          (scaledDuration - seg * maxGestureDuration).coerceIn(25L, maxGestureDuration)
        } else {
          maxGestureDuration
        }
      val willContinue = seg < segmentCount - 1
      val stroke = GestureDescription.StrokeDescription(segPath, 0L, segDuration, willContinue)
      val gesture = GestureDescription.Builder().addStroke(stroke).build()
      val ok = service.dispatchGestureAsync(gesture)
      if (!ok) return false
    }
    return true
  }

  fun stop() {
    playbackJob?.cancel()
    playbackJob = null
    AutomationRuntimeStateHolder.setPlayingMacro(playing = false, macroId = null)
  }
}
