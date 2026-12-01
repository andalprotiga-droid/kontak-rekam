package com.contoh.app.automation

import kotlin.math.hypot
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ClickMode(
  val label: String,
  val durationMs: Long,
) {
  TAP(label = "Ketuk Biasa", durationMs = 50L),
  LONG_PRESS(label = "Tahan Lama (500 ms)", durationMs = 500L),
}

enum class SwipeDirection(val label: String) {
  UP("Geser ke Atas"),
  DOWN("Geser ke Bawah"),
}

data class ClickTarget(
  val id: Int,
  val number: Int,
  val xPercent: Float,
  val yPercent: Float,
  val xPx: Float,
  val yPx: Float,
)

data class AutoClickConfig(
  val intervalMs: Long = 1000L,
  val repeatCount: Int = 0, // 0 = tak terbatas
  val clickMode: ClickMode = ClickMode.TAP,
  val autoStopMinutes: Int = 0, // 0 = tanpa batas waktu
  val includeSwipe: Boolean = false,
  val swipeDirection: SwipeDirection = SwipeDirection.UP,
  val swipeDurationMs: Long = 350L,
  val swipeDistancePercent: Float = 0.35f,
)

enum class ActionType {
  TAP,
  LONG_PRESS,
  SWIPE,
}

data class GesturePoint(
  val xPx: Float,
  val yPx: Float,
  val xPercent: Float,
  val yPercent: Float,
  val tOffsetMs: Long,
)

data class MacroAction(
  val type: ActionType,
  val points: List<GesturePoint>,
  val delayBeforeMs: Long,
  val durationMs: Long,
)

data class Macro(
  val id: String,
  val name: String,
  val createdAt: Long,
  val actions: List<MacroAction>,
)

enum class PlaybackSpeed(
  val label: String,
  val multiplier: Float,
) {
  X0_5(label = "0.5x", multiplier = 0.5f),
  X1(label = "1x", multiplier = 1.0f),
  X2(label = "2x", multiplier = 2.0f),
}

data class MacroPlaybackConfig(
  val speed: PlaybackSpeed = PlaybackSpeed.X1,
  val repeatCount: Int = 1, // 0 = tak terbatas
  val delayBetweenRepeatsMs: Long = 1000L,
)

object AutomationRuntimeStateHolder {

  private val _isAccessibilityConnected = MutableStateFlow(false)
  val isAccessibilityConnected: StateFlow<Boolean> = _isAccessibilityConnected.asStateFlow()

  private val _isFloatingPanelRunning = MutableStateFlow(false)
  val isFloatingPanelRunning: StateFlow<Boolean> = _isFloatingPanelRunning.asStateFlow()

  private val _isPanelHiddenByRecording = MutableStateFlow(false)
  val isPanelHiddenByRecording: StateFlow<Boolean> = _isPanelHiddenByRecording.asStateFlow()

  private val _isAutoClickRunning = MutableStateFlow(false)
  val isAutoClickRunning: StateFlow<Boolean> = _isAutoClickRunning.asStateFlow()

  private val _isAutoClickPaused = MutableStateFlow(false)
  val isAutoClickPaused: StateFlow<Boolean> = _isAutoClickPaused.asStateFlow()

  private val _isRecordingMacro = MutableStateFlow(false)
  val isRecordingMacro: StateFlow<Boolean> = _isRecordingMacro.asStateFlow()

  private val _isPlayingMacro = MutableStateFlow(false)
  val isPlayingMacro: StateFlow<Boolean> = _isPlayingMacro.asStateFlow()

  private val _activeMacroId = MutableStateFlow<String?>(null)
  val activeMacroId: StateFlow<String?> = _activeMacroId.asStateFlow()

  private val _clickTargets = MutableStateFlow<List<ClickTarget>>(emptyList())
  val clickTargets: StateFlow<List<ClickTarget>> = _clickTargets.asStateFlow()

  private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
  val events: SharedFlow<String> = _events.asSharedFlow()

  private val _emergencyStopEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
  val emergencyStopEvents: SharedFlow<Unit> = _emergencyStopEvents.asSharedFlow()

  fun setAccessibilityConnected(connected: Boolean) {
    _isAccessibilityConnected.value = connected
  }

  fun setFloatingPanelRunning(running: Boolean) {
    _isFloatingPanelRunning.value = running
    if (!running) {
      _isPanelHiddenByRecording.value = false
    }
  }

  fun setPanelHiddenByRecording(hidden: Boolean) {
    _isPanelHiddenByRecording.value = hidden
  }

  fun setAutoClickState(running: Boolean, paused: Boolean) {
    _isAutoClickRunning.value = running
    _isAutoClickPaused.value = paused
  }

  fun setRecordingMacro(recording: Boolean) {
    _isRecordingMacro.value = recording
  }

  fun setPlayingMacro(playing: Boolean, macroId: String? = null) {
    _isPlayingMacro.value = playing
    _activeMacroId.value = if (playing) macroId else null
  }

  fun setClickTargets(targets: List<ClickTarget>) {
    _clickTargets.value = targets
  }

  fun emitMessage(message: String) {
    _events.tryEmit(message)
  }

  fun requestEmergencyStop() {
    _emergencyStopEvents.tryEmit(Unit)
  }
}

/**
 * Simplifies a dense gesture point sequence using the Ramer-Douglas-Peucker algorithm
 * while preserving the start, end, and timestamps for accurate playback.
 */
fun simplifyPointsRdp(
  points: List<GesturePoint>,
  epsilonPx: Float = 4.0f,
): List<GesturePoint> {
  if (points.size <= 2) return points

  val first = points.first()
  val last = points.last()
  var maxDist = 0f
  var maxIndex = 0

  for (i in 1 until points.lastIndex) {
    val dist = perpendicularDistance(points[i], first, last)
    if (dist > maxDist) {
      maxDist = dist
      maxIndex = i
    }
  }

  return if (maxDist > epsilonPx) {
    val left = simplifyPointsRdp(points.subList(0, maxIndex + 1), epsilonPx)
    val right = simplifyPointsRdp(points.subList(maxIndex, points.size), epsilonPx)
    left.dropLast(1) + right
  } else {
    listOf(first, last)
  }
}

private fun perpendicularDistance(
  point: GesturePoint,
  lineStart: GesturePoint,
  lineEnd: GesturePoint,
): Float {
  val dx = lineEnd.xPx - lineStart.xPx
  val dy = lineEnd.yPx - lineStart.yPx
  val length = hypot(dx, dy)
  if (length < 0.001f) {
    return hypot(point.xPx - lineStart.xPx, point.yPx - lineStart.yPx)
  }
  val area2 = kotlin.math.abs(
    dy * point.xPx - dx * point.yPx + lineEnd.xPx * lineStart.yPx - lineEnd.yPx * lineStart.xPx
  )
  return area2 / length
}
