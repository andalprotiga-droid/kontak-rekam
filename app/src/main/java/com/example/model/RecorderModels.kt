package com.example.model

enum class VideoResolution(
  val label: String,
  val shortSidePx: Int,
  val bitrateBps: Int,
) {
  P360(label = "360p", shortSidePx = 360, bitrateBps = 600_000),
  P480(label = "480p", shortSidePx = 480, bitrateBps = 1_000_000),
  P720(label = "720p", shortSidePx = 720, bitrateBps = 2_000_000),
}

enum class FpsOption(val fps: Int) {
  FPS_15(15),
  FPS_24(24),
  FPS_30(30),
}

enum class AutoScrollSpeed(
  val label: String,
  val dpPerSecond: Int,
) {
  SLOW(label = "Lambat", dpPerSecond = 60),
  MEDIUM(label = "Sedang", dpPerSecond = 120),
  FAST(label = "Cepat", dpPerSecond = 240),
}

data class RecorderSettings(
  val resolution: VideoResolution = VideoResolution.P360,
  val fps: FpsOption = FpsOption.FPS_15,
  val recordMicrophone: Boolean = false,
  val autoScrollSpeed: AutoScrollSpeed = AutoScrollSpeed.MEDIUM,
  val loopAutoScroll: Boolean = true,
)

sealed interface RecordingResultEvent {
  data class Saved(
    val locationLabel: String,
    val sizeMb: Double,
  ) : RecordingResultEvent

  data class Error(
    val message: String,
  ) : RecordingResultEvent
}
