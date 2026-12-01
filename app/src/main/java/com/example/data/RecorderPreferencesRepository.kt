package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AutoScrollSpeed
import com.example.model.FpsOption
import com.example.model.RecorderSettings
import com.example.model.VideoResolution
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.recorderDataStore by preferencesDataStore(name = "recorder_preferences")

/**
 * Persists recorder and auto-scroll preferences locally using Jetpack DataStore.
 */
class RecorderPreferencesRepository(private val context: Context) {

  val settingsFlow: Flow<RecorderSettings> =
    context.recorderDataStore.data.map { prefs ->
      val resolution =
        prefs[KEY_RESOLUTION]?.let { name ->
          VideoResolution.entries.firstOrNull { it.name == name }
        } ?: VideoResolution.P360

      val fps =
        prefs[KEY_FPS]?.let { value ->
          FpsOption.entries.firstOrNull { it.fps == value }
        } ?: FpsOption.FPS_15

      val autoScrollSpeed =
        prefs[KEY_AUTO_SCROLL_SPEED]?.let { name ->
          AutoScrollSpeed.entries.firstOrNull { it.name == name }
        } ?: AutoScrollSpeed.MEDIUM

      val loopAutoScroll = prefs[KEY_LOOP_AUTO_SCROLL] ?: true
      val recordMic = prefs[KEY_RECORD_MIC] ?: false

      RecorderSettings(
        resolution = resolution,
        fps = fps,
        recordMicrophone = recordMic,
        autoScrollSpeed = autoScrollSpeed,
        loopAutoScroll = loopAutoScroll,
      )
    }

  suspend fun setResolution(resolution: VideoResolution) {
    context.recorderDataStore.edit { it[KEY_RESOLUTION] = resolution.name }
  }

  suspend fun setFps(fps: FpsOption) {
    context.recorderDataStore.edit { it[KEY_FPS] = fps.fps }
  }

  suspend fun setRecordMicrophone(enabled: Boolean) {
    context.recorderDataStore.edit { it[KEY_RECORD_MIC] = enabled }
  }

  suspend fun setAutoScrollSpeed(speed: AutoScrollSpeed) {
    context.recorderDataStore.edit { it[KEY_AUTO_SCROLL_SPEED] = speed.name }
  }

  suspend fun setLoopAutoScroll(loop: Boolean) {
    context.recorderDataStore.edit { it[KEY_LOOP_AUTO_SCROLL] = loop }
  }

  private companion object {
    val KEY_RESOLUTION = stringPreferencesKey("resolution")
    val KEY_FPS = intPreferencesKey("fps")
    val KEY_RECORD_MIC = booleanPreferencesKey("record_mic")
    val KEY_AUTO_SCROLL_SPEED = stringPreferencesKey("auto_scroll_speed")
    val KEY_LOOP_AUTO_SCROLL = booleanPreferencesKey("loop_auto_scroll")
  }
}
