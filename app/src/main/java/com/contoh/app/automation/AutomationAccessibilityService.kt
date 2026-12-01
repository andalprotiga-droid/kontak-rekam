package com.contoh.app.automation

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Minimal gesture-only AccessibilityService.
 * Does NOT retrieve window content, read screen text, or log any accessibility events.
 */
class AutomationAccessibilityService : AccessibilityService() {

  private val mainHandler = Handler(Looper.getMainLooper())

  private val screenOffReceiver =
    object : BroadcastReceiver() {
      override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.action == Intent.ACTION_SCREEN_OFF) {
          AutomationRuntimeStateHolder.requestEmergencyStop()
        }
      }
    }

  override fun onServiceConnected() {
    super.onServiceConnected()
    instance = this
    AutomationRuntimeStateHolder.setAccessibilityConnected(true)
    runCatching {
      registerReceiver(screenOffReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    // Intentionally empty: privacy guarantee — never read or store screen content/events.
  }

  override fun onInterrupt() {
    AutomationRuntimeStateHolder.requestEmergencyStop()
  }

  override fun onUnbind(intent: Intent?): Boolean {
    AutomationRuntimeStateHolder.requestEmergencyStop()
    AutomationRuntimeStateHolder.setAccessibilityConnected(false)
    if (instance === this) {
      instance = null
    }
    return super.onUnbind(intent)
  }

  override fun onDestroy() {
    runCatching { unregisterReceiver(screenOffReceiver) }
    AutomationRuntimeStateHolder.requestEmergencyStop()
    AutomationRuntimeStateHolder.setAccessibilityConnected(false)
    if (instance === this) {
      instance = null
    }
    super.onDestroy()
  }

  suspend fun dispatchGestureAsync(gesture: GestureDescription): Boolean {
    return suspendCancellableCoroutine { continuation ->
      val callback =
        object : GestureResultCallback() {
          override fun onCompleted(gestureDescription: GestureDescription?) {
            if (continuation.isActive) {
              continuation.resume(true)
            }
          }

          override fun onCancelled(gestureDescription: GestureDescription?) {
            if (continuation.isActive) {
              continuation.resume(false)
            }
          }
        }

      mainHandler.post {
        if (!continuation.isActive) return@post
        val started = runCatching { dispatchGesture(gesture, callback, mainHandler) }.getOrDefault(false)
        if (!started && continuation.isActive) {
          continuation.resume(false)
        }
      }
    }
  }

  companion object {
    @Volatile
    var instance: AutomationAccessibilityService? = null
      private set

    fun isServiceEnabled(context: Context): Boolean {
      if (instance != null) return true
      val expectedComponent =
        ComponentName(context.packageName, AutomationAccessibilityService::class.java.name)
      val enabledServices =
        Settings.Secure.getString(
          context.contentResolver,
          Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false

      val splitter = TextUtils.SimpleStringSplitter(':')
      splitter.setString(enabledServices)
      while (splitter.hasNext()) {
        val component = ComponentName.unflattenFromString(splitter.next())
        if (component == expectedComponent) {
          return true
        }
      }
      return false
    }
  }
}
