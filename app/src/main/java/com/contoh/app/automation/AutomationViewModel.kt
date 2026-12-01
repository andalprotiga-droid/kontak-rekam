package com.contoh.app.automation

import android.content.Context
import android.provider.Settings
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class AutomationUiState(
  val isAccessibilityEnabled: Boolean = false,
  val isOverlayEnabled: Boolean = false,
  val hasAcceptedConsent: Boolean = false,
  val isFloatingPanelRunning: Boolean = false,
  val isPanelHiddenByRecording: Boolean = false,
  val isAutoClickRunning: Boolean = false,
  val isRecordingMacro: Boolean = false,
  val isPlayingMacro: Boolean = false,
  val activeMacroId: String? = null,
  val hidePanelDuringScreenRecording: Boolean = true,
  val autoClickConfig: AutoClickConfig = AutoClickConfig(),
  val playbackConfig: MacroPlaybackConfig = MacroPlaybackConfig(),
  val macros: List<Macro> = emptyList(),
)

class AutomationViewModel(
  private val repository: MacroRepository,
) : ViewModel() {

  private val _isAccessibilityPermEnabled = MutableStateFlow(false)
  private val _isOverlayPermEnabled = MutableStateFlow(false)

  val events: SharedFlow<String> = AutomationRuntimeStateHolder.events

  val uiState: StateFlow<AutomationUiState> =
    combine(
      _isAccessibilityPermEnabled,
      _isOverlayPermEnabled,
      AutomationRuntimeStateHolder.isAccessibilityConnected,
      AutomationRuntimeStateHolder.isFloatingPanelRunning,
      AutomationRuntimeStateHolder.isPanelHiddenByRecording,
      AutomationRuntimeStateHolder.isAutoClickRunning,
      AutomationRuntimeStateHolder.isRecordingMacro,
      AutomationRuntimeStateHolder.isPlayingMacro,
      AutomationRuntimeStateHolder.activeMacroId,
      repository.hasAcceptedConsent,
      repository.hidePanelDuringScreenRecording,
      repository.autoClickConfig,
      repository.playbackConfig,
      repository.macros,
    ) { values ->
      val accSetting = values[0] as Boolean
      val overlaySetting = values[1] as Boolean
      val accConnected = values[2] as Boolean
      val panelRunning = values[3] as Boolean
      val panelHidden = values[4] as Boolean
      val acRunning = values[5] as Boolean
      val recMacro = values[6] as Boolean
      val playMacro = values[7] as Boolean
      val activeMacroId = values[8] as String?
      val consent = values[9] as Boolean
      val hideDuringRec = values[10] as Boolean
      val acConfig = values[11] as AutoClickConfig
      val pbConfig = values[12] as MacroPlaybackConfig
      @Suppress("UNCHECKED_CAST")
      val macros = values[13] as List<Macro>

      AutomationUiState(
        isAccessibilityEnabled = accSetting || accConnected,
        isOverlayEnabled = overlaySetting,
        hasAcceptedConsent = consent,
        isFloatingPanelRunning = panelRunning,
        isPanelHiddenByRecording = panelHidden,
        isAutoClickRunning = acRunning,
        isRecordingMacro = recMacro,
        isPlayingMacro = playMacro,
        activeMacroId = activeMacroId,
        hidePanelDuringScreenRecording = hideDuringRec,
        autoClickConfig = acConfig,
        playbackConfig = pbConfig,
        macros = macros,
      )
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.Eagerly,
      initialValue = AutomationUiState(),
    )

  init {
    viewModelScope.launch { repository.loadMacros() }
  }

  fun refreshPermissions(context: Context) {
    _isAccessibilityPermEnabled.value = AutomationAccessibilityService.isServiceEnabled(context)
    _isOverlayPermEnabled.value = Settings.canDrawOverlays(context)
  }

  fun acceptConsent() {
    repository.setConsentAccepted(true)
  }

  fun setHidePanelDuringScreenRecording(hide: Boolean) {
    repository.setHidePanelDuringScreenRecording(hide)
  }

  fun updateAutoClickConfig(config: AutoClickConfig) {
    repository.updateAutoClickConfig(config)
  }

  fun updatePlaybackConfig(config: MacroPlaybackConfig) {
    repository.updatePlaybackConfig(config)
  }

  fun renameMacro(id: String, newName: String) {
    viewModelScope.launch { repository.renameMacro(id, newName) }
  }

  fun deleteMacro(id: String) {
    viewModelScope.launch { repository.deleteMacro(id) }
  }

  class Factory(
    private val repository: MacroRepository,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
      if (modelClass.isAssignableFrom(AutomationViewModel::class.java)) {
        return AutomationViewModel(repository) as T
      }
      throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
  }
}
