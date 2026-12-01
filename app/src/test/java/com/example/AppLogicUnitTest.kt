package com.example

import com.example.data.ContactRepository
import com.example.data.ContactRepository.RawPhoneRow
import com.example.recorder.ScreenRecorderService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLogicUnitTest {

  @Test
  fun `aggregateContacts sorts A-Z, merges same contact numbers, and removes duplicates`() {
    val rows =
      listOf(
        RawPhoneRow(contactId = 2L, displayName = "Zaki", rawNumber = "0812-0000-2222", normalizedNumber = "+6281200002222"),
        RawPhoneRow(contactId = 1L, displayName = "Andi", rawNumber = "0811 1111 1111", normalizedNumber = "+6281111111111"),
        RawPhoneRow(contactId = 1L, displayName = "Andi", rawNumber = "0811-1111-1111", normalizedNumber = "+6281111111111"),
        RawPhoneRow(contactId = 1L, displayName = "Andi", rawNumber = "0813-9999-8888", normalizedNumber = "+6281399998888"),
        RawPhoneRow(contactId = 3L, displayName = "Budi", rawNumber = "0855-4444-3333", normalizedNumber = null),
      )

    val result = ContactRepository.aggregateContacts(rows)

    assertEquals(listOf("Andi", "Budi", "Zaki"), result.map { it.name })
    assertEquals(listOf("0811 1111 1111", "0813-9999-8888"), result[0].phoneNumbers)
    assertEquals(listOf("0855-4444-3333"), result[1].phoneNumbers)
  }

  @Test
  fun `computeVideoSize preserves aspect ratio and rounds to even dimensions`() {
    val (wPortrait, hPortrait) = ScreenRecorderService.computeVideoSize(1080, 2400, 360)
    assertEquals(360, wPortrait)
    assertEquals(800, hPortrait)
    assertTrue(wPortrait % 2 == 0 && hPortrait % 2 == 0)

    val (wOddAspect, hOddAspect) = ScreenRecorderService.computeVideoSize(1080, 2340, 360)
    assertEquals(360, wOddAspect)
    assertEquals(780, hOddAspect)
    assertTrue(wOddAspect % 2 == 0 && hOddAspect % 2 == 0)

    val (wLandscape, hLandscape) = ScreenRecorderService.computeVideoSize(2400, 1080, 480)
    assertEquals(480, hLandscape)
    assertEquals(1068, wLandscape)
    assertTrue(wLandscape % 2 == 0 && hLandscape % 2 == 0)
  }

  @Test
  fun `autoScroll defaults are Medium 120 dp per sec and loop enabled`() {
    val defaults = com.example.model.RecorderSettings()
    assertEquals(com.example.model.AutoScrollSpeed.MEDIUM, defaults.autoScrollSpeed)
    assertEquals(120, defaults.autoScrollSpeed.dpPerSecond)
    assertTrue(defaults.loopAutoScroll)
    assertEquals(60, com.example.model.AutoScrollSpeed.SLOW.dpPerSecond)
    assertEquals(240, com.example.model.AutoScrollSpeed.FAST.dpPerSecond)
  }

  @Test
  fun `simplifyPointsRdp reduces collinear points while preserving endpoints`() {
    val points =
      listOf(
        com.contoh.app.automation.GesturePoint(0f, 0f, 0f, 0f, 0L),
        com.contoh.app.automation.GesturePoint(50f, 0.5f, 0.05f, 0.001f, 20L),
        com.contoh.app.automation.GesturePoint(100f, 1.0f, 0.10f, 0.002f, 40L),
        com.contoh.app.automation.GesturePoint(150f, 0.2f, 0.15f, 0.001f, 60L),
        com.contoh.app.automation.GesturePoint(200f, 0f, 0.20f, 0f, 80L),
      )

    val simplified = com.contoh.app.automation.simplifyPointsRdp(points, epsilonPx = 4f)
    assertEquals(2, simplified.size)
    assertEquals(0f, simplified.first().xPx)
    assertEquals(200f, simplified.last().xPx)
  }

  @Test
  fun `automation defaults and playback speed multipliers match requirements`() {
    val autoClickDefaults = com.contoh.app.automation.AutoClickConfig()
    assertEquals(1000L, autoClickDefaults.intervalMs)
    assertEquals(0, autoClickDefaults.repeatCount)
    assertEquals(com.contoh.app.automation.ClickMode.TAP, autoClickDefaults.clickMode)
    assertEquals(500L, com.contoh.app.automation.ClickMode.LONG_PRESS.durationMs)

    val playbackDefaults = com.contoh.app.automation.MacroPlaybackConfig()
    assertEquals(com.contoh.app.automation.PlaybackSpeed.X1, playbackDefaults.speed)
    assertEquals(1, playbackDefaults.repeatCount)
    assertEquals(1000L, playbackDefaults.delayBetweenRepeatsMs)
    assertEquals(0.5f, com.contoh.app.automation.PlaybackSpeed.X0_5.multiplier)
    assertEquals(2.0f, com.contoh.app.automation.PlaybackSpeed.X2.multiplier)
  }
}
