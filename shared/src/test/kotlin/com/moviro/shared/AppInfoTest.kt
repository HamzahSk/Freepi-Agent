package com.moviro.shared

import org.junit.Assert.assertEquals
import org.junit.Test

class AppInfoTest {
    @Test
    fun appNameMatchesAndroidResource() {
        assertEquals("MoviRo", AppInfo.APP_NAME)
    }
}
