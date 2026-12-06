package com.bsfeng.monitor.totp

import android.content.Context
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** [TotpSettings] 单元测试：防截屏默认关（其余两项默认开）、可切换并持久化、可复位。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TotpSettingsTest {

    private lateinit var context: Context
    private lateinit var settings: TotpSettings

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences(TotpSettings.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        settings = TotpSettings(context)
    }

    @After
    fun tearDown() {
        context.getSharedPreferences(TotpSettings.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun `默认只开复制即焚与后台遮罩 防截屏默认关`() {
        assertFalse("常驻功能不该默认整屏不可截", settings.screenshotProtectionEnabled)
        assertTrue(settings.clipboardAutoClearEnabled)
        assertTrue(settings.backgroundMaskEnabled)
    }

    @Test
    fun `切换后重建实例仍保持`() {
        settings.screenshotProtectionEnabled = true
        settings.clipboardAutoClearEnabled = false
        settings.backgroundMaskEnabled = false

        val reopened = TotpSettings(context)
        assertTrue(reopened.screenshotProtectionEnabled)
        assertFalse(reopened.clipboardAutoClearEnabled)
        assertFalse(reopened.backgroundMaskEnabled)
    }

    @Test
    fun `复位回默认`() {
        settings.screenshotProtectionEnabled = true
        settings.backgroundMaskEnabled = false
        settings.resetToDefaults()

        assertFalse("防截屏默认关", settings.screenshotProtectionEnabled)
        assertTrue(settings.backgroundMaskEnabled)
        assertTrue(settings.clipboardAutoClearEnabled)
    }
}
