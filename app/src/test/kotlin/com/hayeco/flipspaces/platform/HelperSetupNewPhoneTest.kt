package com.hayeco.flipspaces.platform

import android.app.Application
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.hayeco.flipspaces.core.shell.HelperNextStep
import com.hayeco.flipspaces.platform.helper.HelperSetup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The helper's setup on a phone where Developer options were never turned on (a Beam Pro on 1.9.6, 28 Dec 2026). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HelperSetupNewPhoneTest {
    private val app: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun developerOptionsNeverTurnedOnComeFirst() {
        // Android has no such setting until they are turned on once. Wireless debugging's was there and read 0.
        assertNull(Settings.Global.getString(app.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED))
        Settings.Global.putInt(app.contentResolver, HelperSetup.ADB_WIFI_ENABLED, 0)
        assertEquals(false, HelperSetup.developerOptions(app))
        assertEquals(HelperNextStep.Step.DEVELOPER_OPTIONS, HelperNextStep.next(HelperSetup.facts(app)))
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        HelperSetup.go(app, "test")
        assertEquals(Settings.ACTION_DEVICE_INFO_SETTINGS, shadowOf(app).nextStartedActivity.action)
        HelperSetup.stopWatching("test over")
    }

    @Test
    fun aMissingWirelessDebuggingSettingStaysUnknown() {
        assertNull(HelperSetup.globalFlag(app, HelperSetup.ADB_WIFI_ENABLED))
    }
}
