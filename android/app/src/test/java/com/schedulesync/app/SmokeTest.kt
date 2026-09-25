package com.schedulesync.app

import org.junit.Assert.assertEquals
import org.junit.Test

class SmokeTest {
    @Test fun `build config values are wired`() {
        // debug variant: applicationIdSuffix ".debug" applies to APPLICATION_ID
        assertEquals("com.schedulesync.app.debug", BuildConfig.APPLICATION_ID)
        assertEquals("http://139.199.228.102:8080", BuildConfig.DEFAULT_BASE_URL)
    }
}
