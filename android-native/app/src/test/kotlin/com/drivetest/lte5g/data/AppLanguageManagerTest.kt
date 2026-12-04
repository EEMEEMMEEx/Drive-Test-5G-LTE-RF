package com.drivetest.lte5g.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AppLanguageManagerTest {

    @Test
    fun fromTag_normalizesEnglishThaiAndSystemFallback() {
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("en"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("en-US"))
        assertEquals(AppLanguage.ENGLISH, AppLanguage.fromTag("EN_GB"))
        assertEquals(AppLanguage.THAI, AppLanguage.fromTag("th"))
        assertEquals(AppLanguage.THAI, AppLanguage.fromTag("th-TH"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag("system"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(""))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag("fr"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromTag(null))
    }
}
