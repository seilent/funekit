package net.seilent.funekit.screens.saver

import android.os.BatteryManager
import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SaverGateTest {
    @Test
    fun eachChargingWordMatchesItsPlugType() {
        val ac = BatteryManager.BATTERY_PLUGGED_AC
        val usb = BatteryManager.BATTERY_PLUGGED_USB
        val wireless = BatteryManager.BATTERY_PLUGGED_WIRELESS
        val dock = BatteryManager.BATTERY_PLUGGED_DOCK
        for (p in listOf(0, ac, usb, wireless, dock)) assertFalse(charges(KeepCharge.Off, p))
        assertFalse(charges(KeepCharge.Any, 0))
        for (p in listOf(ac, usb, wireless, dock)) assertTrue(charges(KeepCharge.Any, p))
        assertEquals(listOf(true, false, false, false), listOf(ac, usb, wireless, dock).map { charges(KeepCharge.Ac, it) })
        assertEquals(listOf(false, false, true, false), listOf(ac, usb, wireless, dock).map { charges(KeepCharge.Wireless, it) })
        assertEquals(listOf(false, false, false, true), listOf(ac, usb, wireless, dock).map { charges(KeepCharge.Dock, it) })
    }

    @Test
    fun onWhilePlayingHoldsOnlyOnNowPlayingWhilePlaying() {
        val g = SaverGate(keepOn = KeepOn(playing = true))
        assertTrue(keeps(g, playing = true, npTop = true))
        assertFalse(keeps(g, playing = false, npTop = true))
        assertFalse(keeps(g, playing = true, npTop = false))
        assertFalse(keeps(SaverGate(), playing = true, npTop = true))
    }

    @Test
    fun chargeArmsOnExternalPowerOnly() {
        assertFalse(gateArms(SaverGate(SaverMode.Off, BatteryManager.BATTERY_PLUGGED_AC)))
        assertTrue(gateArms(SaverGate(SaverMode.On, 0)))
        assertFalse(gateArms(SaverGate(SaverMode.Charge, 0)))
        assertTrue(gateArms(SaverGate(SaverMode.Charge, BatteryManager.BATTERY_PLUGGED_USB)))
    }

    @Test
    fun theScreenOffRuleRefusesWhenTheTimeoutIsDueByTheSaversDueTime() {
        val g = SaverGate(offAfterMs = TIMEOUT)
        assertTrue(offRefuses(g, LAST, LAST + TIMEOUT, kept = false))
        assertFalse(offRefuses(g, LAST, LAST + TIMEOUT - 1, kept = false))
        assertFalse("a kept screen lifts it", offRefuses(g, LAST, LAST + TIMEOUT, kept = true))
        assertFalse("no timeout, no refusal", offRefuses(SaverGate(), LAST, LAST + TIMEOUT, kept = false))
    }

    @Test
    fun theDueTimeIsTenSecondsAfterTheLatestOfItsFourMarks() {
        assertEquals(LAST + START_MS, saverDue(LAST, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE))
        assertEquals(LAST + 3 + START_MS, saverDue(LAST, LAST + 1, LAST + 3, LAST + 2))
        assertEquals(LAST + 3 + START_MS, saverDue(LAST + 3, LAST + 1, LAST, LAST + 2))
    }

    @Test
    fun theKeyMapKeepsVolumeSkipsAndSeeksAndWakesTheRest() {
        assertEquals(SaverAct.Pass, saverAct(KeyEvent.KEYCODE_VOLUME_UP, 0))
        assertEquals(SaverAct.Skip, saverAct(KeyEvent.KEYCODE_MEDIA_NEXT, 0))
        assertEquals(SaverAct.Seek, saverAct(KeyEvent.KEYCODE_MEDIA_PREVIOUS, 1))
        assertEquals(SaverAct.Seek, saverAct(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, 0))
        assertEquals(SaverAct.Seek, saverAct(KeyEvent.KEYCODE_MEDIA_REWIND, 0))
        assertEquals(listOf(1, -1, 1, -1), listOf(KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND).map(::keyDir))
        assertEquals(SaverAct.WakePass, saverAct(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, 0))
        assertEquals(SaverAct.WakePass, saverAct(KeyEvent.KEYCODE_HEADSETHOOK, 0))
        assertEquals(SaverAct.WakeEat, saverAct(KeyEvent.KEYCODE_BACK, 0))
        assertEquals(SaverAct.WakeEat, saverAct(KeyEvent.KEYCODE_DPAD_CENTER, 0))
    }

    private companion object {
        const val TIMEOUT = 30_000L
        const val LAST = 100_000L
    }
}
