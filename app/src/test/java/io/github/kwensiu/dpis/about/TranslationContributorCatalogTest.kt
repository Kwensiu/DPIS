package io.github.kwensiu.dpis.about

import io.github.kwensiu.dpis.settings.AppLocaleManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationContributorCatalogTest {
    @Test
    fun creditsOnlyAppearForLanguagesWithContributors() {
        assertEquals(1, TranslationContributorCatalog.forLanguage(AppLocaleManager.TAG_RUSSIAN).size)
        assertTrue(TranslationContributorCatalog.forLanguage(AppLocaleManager.TAG_ENGLISH).isEmpty())
        assertTrue(
            TranslationContributorCatalog
                .forLanguage(AppLocaleManager.TAG_SIMPLIFIED_CHINESE)
                .isEmpty(),
        )
    }
}
