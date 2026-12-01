package com.example.recorder

import com.example.model.RecordingResultEvent
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-local reactive bridge between [ScreenRecorderService] and the Compose UI.
 */
object ScreenRecorderStateHolder {

  private val _isRecording = MutableStateFlow(false)
  val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

  private val _elapsedSeconds = MutableStateFlow(0L)
  val elapsedSeconds: StateFlow<Long> = _elapsedSeconds.asStateFlow()

  private val _events = MutableSharedFlow<RecordingResultEvent>(extraBufferCapacity = 4)
  val events: SharedFlow<RecordingResultEvent> = _events.asSharedFlow()

  internal fun setRecording(recording: Boolean) {
    _isRecording.value = recording
    if (!recording) {
      _elapsedSeconds.value = 0L
    }
  }

  internal fun setElapsedSeconds(seconds: Long) {
    _elapsedSeconds.value = seconds
  }

  internal fun emitEvent(event: RecordingResultEvent) {
    _events.tryEmit(event)
  }
}
