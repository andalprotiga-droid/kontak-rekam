package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.RecorderPreferencesRepository
import com.example.model.AutoScrollSpeed
import com.example.model.FpsOption
import com.example.model.RecorderSettings
import com.example.model.RecordingResultEvent
import com.example.model.VideoResolution
import com.example.recorder.ScreenRecorderStateHolder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class RecorderViewModel(
  private val preferencesRepository: RecorderPreferencesRepository,
) : ViewModel() {

  val settings: StateFlow<RecorderSettings> =
    preferencesRepository.settingsFlow.stateIn(
      scope = viewModelScope,
      started = SharingStarted.Eagerly,
      initialValue = RecorderSettings(),
    )

  private val _isAutoScrollActive = MutableStateFlow(false)
  val isAutoScrollActive: StateFlow<Boolean> = _isAutoScrollActive.asStateFlow()

  val isRecording: StateFlow<Boolean> = ScreenRecorderStateHolder.isRecording
  val elapsedSeconds: StateFlow<Long> = ScreenRecorderStateHolder.elapsedSeconds
  val events: SharedFlow<RecordingResultEvent> = ScreenRecorderStateHolder.events

  fun setResolution(resolution: VideoResolution) {
    viewModelScope.launch { preferencesRepository.setResolution(resolution) }
  }

  fun setFps(fps: FpsOption) {
    viewModelScope.launch { preferencesRepository.setFps(fps) }
  }

  fun setRecordMicrophone(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setRecordMicrophone(enabled) }
  }

  fun setAutoScrollSpeed(speed: AutoScrollSpeed) {
    viewModelScope.launch { preferencesRepository.setAutoScrollSpeed(speed) }
  }

  fun setLoopAutoScroll(loop: Boolean) {
    viewModelScope.launch { preferencesRepository.setLoopAutoScroll(loop) }
  }

  fun setAutoScrollActive(active: Boolean) {
    _isAutoScrollActive.value = active
  }

  class Factory(
    private val preferencesRepository: RecorderPreferencesRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      if (modelClass.isAssignableFrom(RecorderViewModel::class.java)) {
        return RecorderViewModel(preferencesRepository) as T
      }
      throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
  }
}
