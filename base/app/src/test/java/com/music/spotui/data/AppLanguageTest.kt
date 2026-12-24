package com.music.spotui.data

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Regression test for PR #122 [AppLanguage] locale tag caching and application updates. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], application = Application::class)
class AppLanguageTest {

    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun setUp() {
        AppLanguage.resetCache()
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
    }

    @After fun tearDown() {
        AppLanguage.resetCache()
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
    }

    @Test fun currentCachesResolvedLocaleUntilResetOrApplied() {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("de"))
        assertEquals("de", AppLanguage.current(app))

        // Mutating AppCompatDelegate directly leaves AppLanguage's cached value intact until reset/apply.
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("fr"))
        assertEquals("de", AppLanguage.current(app))

        AppLanguage.resetCache()
        assertEquals("fr", AppLanguage.current(app))
    }

    @Test fun applyUpdatesBothCacheAndDelegateIncludingSystemReset() {
        AppLanguage.apply(app, "pt-BR")
        assertEquals("pt-BR", AppLanguage.current(app))
        assertEquals("pt-BR", AppCompatDelegate.getApplicationLocales().get(0)?.toLanguageTag())

        AppLanguage.apply(app, AppLanguage.SYSTEM)
        assertEquals(AppLanguage.SYSTEM, AppLanguage.current(app))
        assertTrue(AppCompatDelegate.getApplicationLocales().isEmpty)
    }

    @Test fun availableLanguagesBeginWithSystemAndFormatNativeNames() {
        assertEquals(AppLanguage.SYSTEM, AppLanguage.AVAILABLE.first())
        assertTrue("en" in AppLanguage.AVAILABLE)
        assertTrue("ru" in AppLanguage.AVAILABLE)
        assertTrue(AppLanguage.nativeName("fr").isNotBlank())
    }
}
