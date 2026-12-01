package com.contoh.app.automation

import android.content.Context
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local-only repository for saved macros and automation settings.
 * All data stays strictly on the device.
 */
class MacroRepository(
  private val context: Context,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

  private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val macrosFile: File
    get() = File(context.filesDir, MACROS_FILE_NAME)

  private val _macros = MutableStateFlow<List<Macro>>(emptyList())
  val macros: StateFlow<List<Macro>> = _macros.asStateFlow()

  private val _autoClickConfig = MutableStateFlow(readAutoClickConfig())
  val autoClickConfig: StateFlow<AutoClickConfig> = _autoClickConfig.asStateFlow()

  private val _playbackConfig = MutableStateFlow(readPlaybackConfig())
  val playbackConfig: StateFlow<MacroPlaybackConfig> = _playbackConfig.asStateFlow()

  private val _hidePanelDuringScreenRecording =
    MutableStateFlow(prefs.getBoolean(KEY_HIDE_DURING_RECORDING, true))
  val hidePanelDuringScreenRecording: StateFlow<Boolean> =
    _hidePanelDuringScreenRecording.asStateFlow()

  private val _hasAcceptedConsent =
    MutableStateFlow(prefs.getBoolean(KEY_CONSENT_ACCEPTED, false))
  val hasAcceptedConsent: StateFlow<Boolean> = _hasAcceptedConsent.asStateFlow()

  suspend fun loadMacros() =
    withContext(ioDispatcher) {
      val file = macrosFile
      val loaded =
        if (!file.exists()) {
          emptyList()
        } else {
          runCatching { macrosFromJson(file.readText()) }.getOrDefault(emptyList())
        }
      _macros.value = loaded.sortedByDescending { it.createdAt }
    }

  suspend fun saveMacro(macro: Macro) =
    withContext(ioDispatcher) {
      val updated = listOf(macro) + _macros.value.filterNot { it.id == macro.id }
      persistMacros(updated)
    }

  suspend fun renameMacro(id: String, newName: String) =
    withContext(ioDispatcher) {
      val trimmed = newName.trim()
      if (trimmed.isEmpty()) return@withContext
      val updated =
        _macros.value.map { macro ->
          if (macro.id == id) macro.copy(name = trimmed) else macro
        }
      persistMacros(updated)
    }

  suspend fun deleteMacro(id: String) =
    withContext(ioDispatcher) {
      val updated = _macros.value.filterNot { it.id == id }
      persistMacros(updated)
    }

  private fun persistMacros(list: List<Macro>) {
    val sorted = list.sortedByDescending { it.createdAt }
    macrosFile.writeText(macrosToJson(sorted))
    _macros.value = sorted
  }

  fun updateAutoClickConfig(config: AutoClickConfig) {
    val clamped =
      config.copy(
        intervalMs = config.intervalMs.coerceAtLeast(100L),
        repeatCount = config.repeatCount.coerceAtLeast(0),
        autoStopMinutes = config.autoStopMinutes.coerceAtLeast(0),
        swipeDurationMs = config.swipeDurationMs.coerceIn(100L, 3000L),
        swipeDistancePercent = config.swipeDistancePercent.coerceIn(0.10f, 0.80f),
      )
    prefs
      .edit()
      .putLong(KEY_AC_INTERVAL_MS, clamped.intervalMs)
      .putInt(KEY_AC_REPEAT_COUNT, clamped.repeatCount)
      .putString(KEY_AC_CLICK_MODE, clamped.clickMode.name)
      .putInt(KEY_AC_AUTO_STOP_MIN, clamped.autoStopMinutes)
      .putBoolean(KEY_AC_INCLUDE_SWIPE, clamped.includeSwipe)
      .putString(KEY_AC_SWIPE_DIR, clamped.swipeDirection.name)
      .putLong(KEY_AC_SWIPE_DURATION_MS, clamped.swipeDurationMs)
      .putFloat(KEY_AC_SWIPE_DISTANCE_PCT, clamped.swipeDistancePercent)
      .apply()
    _autoClickConfig.value = clamped
  }

  fun updatePlaybackConfig(config: MacroPlaybackConfig) {
    val clamped =
      config.copy(
        repeatCount = config.repeatCount.coerceAtLeast(0),
        delayBetweenRepeatsMs = config.delayBetweenRepeatsMs.coerceAtLeast(0L),
      )
    prefs
      .edit()
      .putString(KEY_PB_SPEED, clamped.speed.name)
      .putInt(KEY_PB_REPEAT, clamped.repeatCount)
      .putLong(KEY_PB_DELAY_MS, clamped.delayBetweenRepeatsMs)
      .apply()
    _playbackConfig.value = clamped
  }

  fun setHidePanelDuringScreenRecording(hide: Boolean) {
    prefs.edit().putBoolean(KEY_HIDE_DURING_RECORDING, hide).apply()
    _hidePanelDuringScreenRecording.value = hide
  }

  fun setConsentAccepted(accepted: Boolean) {
    prefs.edit().putBoolean(KEY_CONSENT_ACCEPTED, accepted).apply()
    _hasAcceptedConsent.value = accepted
  }

  private fun readAutoClickConfig(): AutoClickConfig {
    val modeName = prefs.getString(KEY_AC_CLICK_MODE, ClickMode.TAP.name)
    val swipeDirName = prefs.getString(KEY_AC_SWIPE_DIR, SwipeDirection.UP.name)
    return AutoClickConfig(
      intervalMs = prefs.getLong(KEY_AC_INTERVAL_MS, 1000L).coerceAtLeast(100L),
      repeatCount = prefs.getInt(KEY_AC_REPEAT_COUNT, 0).coerceAtLeast(0),
      clickMode = ClickMode.entries.firstOrNull { it.name == modeName } ?: ClickMode.TAP,
      autoStopMinutes = prefs.getInt(KEY_AC_AUTO_STOP_MIN, 0).coerceAtLeast(0),
      includeSwipe = prefs.getBoolean(KEY_AC_INCLUDE_SWIPE, false),
      swipeDirection =
        SwipeDirection.entries.firstOrNull { it.name == swipeDirName } ?: SwipeDirection.UP,
      swipeDurationMs = prefs.getLong(KEY_AC_SWIPE_DURATION_MS, 350L).coerceIn(100L, 3000L),
      swipeDistancePercent =
        prefs.getFloat(KEY_AC_SWIPE_DISTANCE_PCT, 0.35f).coerceIn(0.10f, 0.80f),
    )
  }

  private fun readPlaybackConfig(): MacroPlaybackConfig {
    val speedName = prefs.getString(KEY_PB_SPEED, PlaybackSpeed.X1.name)
    return MacroPlaybackConfig(
      speed = PlaybackSpeed.entries.firstOrNull { it.name == speedName } ?: PlaybackSpeed.X1,
      repeatCount = prefs.getInt(KEY_PB_REPEAT, 1).coerceAtLeast(0),
      delayBetweenRepeatsMs = prefs.getLong(KEY_PB_DELAY_MS, 1000L).coerceAtLeast(0L),
    )
  }

  companion object {
    private const val PREFS_NAME = "automation_prefs"
    private const val MACROS_FILE_NAME = "automation_macros.json"

    private const val KEY_HIDE_DURING_RECORDING = "hide_panel_during_recording"
    private const val KEY_CONSENT_ACCEPTED = "consent_accepted"

    private const val KEY_AC_INTERVAL_MS = "ac_interval_ms"
    private const val KEY_AC_REPEAT_COUNT = "ac_repeat_count"
    private const val KEY_AC_CLICK_MODE = "ac_click_mode"
    private const val KEY_AC_AUTO_STOP_MIN = "ac_auto_stop_min"
    private const val KEY_AC_INCLUDE_SWIPE = "ac_include_swipe"
    private const val KEY_AC_SWIPE_DIR = "ac_swipe_dir"
    private const val KEY_AC_SWIPE_DURATION_MS = "ac_swipe_duration_ms"
    private const val KEY_AC_SWIPE_DISTANCE_PCT = "ac_swipe_distance_pct"

    private const val KEY_PB_SPEED = "pb_speed"
    private const val KEY_PB_REPEAT = "pb_repeat"
    private const val KEY_PB_DELAY_MS = "pb_delay_ms"

    @Volatile private var sharedInstance: MacroRepository? = null

    fun getInstance(context: Context): MacroRepository {
      return sharedInstance
        ?: synchronized(this) {
          sharedInstance ?: MacroRepository(context.applicationContext).also { sharedInstance = it }
        }
    }

    fun macrosToJson(macros: List<Macro>): String {
      val array = JSONArray()
      for (macro in macros) {
        val macroObj = JSONObject()
        macroObj.put("id", macro.id)
        macroObj.put("name", macro.name)
        macroObj.put("createdAt", macro.createdAt)

        val actionsArray = JSONArray()
        for (action in macro.actions) {
          val actionObj = JSONObject()
          actionObj.put("type", action.type.name)
          actionObj.put("delayBeforeMs", action.delayBeforeMs)
          actionObj.put("durationMs", action.durationMs)

          val pointsArray = JSONArray()
          for (pt in action.points) {
            val ptObj = JSONObject()
            ptObj.put("xPx", pt.xPx.toDouble())
            ptObj.put("yPx", pt.yPx.toDouble())
            ptObj.put("xPercent", pt.xPercent.toDouble())
            ptObj.put("yPercent", pt.yPercent.toDouble())
            ptObj.put("tOffsetMs", pt.tOffsetMs)
            pointsArray.put(ptObj)
          }
          actionObj.put("points", pointsArray)
          actionsArray.put(actionObj)
        }
        macroObj.put("actions", actionsArray)
        array.put(macroObj)
      }
      return array.toString()
    }

    fun macrosFromJson(rawJson: String): List<Macro> {
      if (rawJson.isBlank()) return emptyList()
      val array = JSONArray(rawJson)
      val result = mutableListOf<Macro>()
      for (i in 0 until array.length()) {
        val macroObj = array.getJSONObject(i)
        val actionsArray = macroObj.getJSONArray("actions")
        val actions = mutableListOf<MacroAction>()
        for (j in 0 until actionsArray.length()) {
          val actionObj = actionsArray.getJSONObject(j)
          val type =
            ActionType.entries.firstOrNull { it.name == actionObj.getString("type") }
              ?: ActionType.TAP
          val pointsArray = actionObj.getJSONArray("points")
          val points = mutableListOf<GesturePoint>()
          for (k in 0 until pointsArray.length()) {
            val ptObj = pointsArray.getJSONObject(k)
            points.add(
              GesturePoint(
                xPx = ptObj.getDouble("xPx").toFloat(),
                yPx = ptObj.getDouble("yPx").toFloat(),
                xPercent = ptObj.getDouble("xPercent").toFloat(),
                yPercent = ptObj.getDouble("yPercent").toFloat(),
                tOffsetMs = ptObj.getLong("tOffsetMs"),
              )
            )
          }
          actions.add(
            MacroAction(
              type = type,
              points = points,
              delayBeforeMs = actionObj.getLong("delayBeforeMs"),
              durationMs = actionObj.getLong("durationMs"),
            )
          )
        }
        result.add(
          Macro(
            id = macroObj.getString("id"),
            name = macroObj.getString("name"),
            createdAt = macroObj.getLong("createdAt"),
            actions = actions,
          )
        )
      }
      return result
    }
  }
}
