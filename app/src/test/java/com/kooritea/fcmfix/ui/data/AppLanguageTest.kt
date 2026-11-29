package com.kooritea.fcmfix.ui.data

import android.app.Activity
import android.app.LocaleManager
import android.os.LocaleList
import com.kooritea.fcmfix.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class AppLanguageTest {
    @Test
    fun android13UsesSystemAppLocaleStorage() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        AppLanguage.select(activity, "zh")
        assertEquals("zh", activity.getSystemService(LocaleManager::class.java).applicationLocales.toLanguageTags())
        AppLanguage.select(activity, "")
        assertTrue(activity.getSystemService(LocaleManager::class.java).applicationLocales.isEmpty)
    }

    @Test
    @Config(sdk = [29])
    fun legacyLanguageSurvivesWrappingAndCanReturnToSystem() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        AppLanguage.select(activity, "zh")
        val base = RuntimeEnvironment.getApplication()
        assertEquals("zh", AppLanguage.selected(base))
        assertEquals("设置", AppLanguage.wrap(base).getString(R.string.settings))
        AppLanguage.select(activity, "en")
        assertEquals("Settings", AppLanguage.wrap(base).getString(R.string.settings))
        AppLanguage.select(activity, "")
        assertSame(base, AppLanguage.wrap(base))
    }
}
