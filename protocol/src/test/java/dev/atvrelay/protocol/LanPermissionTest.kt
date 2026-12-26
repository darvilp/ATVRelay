package dev.atvrelay.protocol

import androidx.core.content.PermissionChecker
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanPermissionTest {
    @Test fun olderAndroidDoesNotCheckAnUnknownPermission() {
        assertTrue(lanAllowed(36) { error("Permission introduced in API 37") })
    }

    @Test fun android17HonorsDenialAndSettingsChangesEvenWhenTargeting36() {
        var permission = PermissionChecker.PERMISSION_DENIED
        fun allowed() = lanAllowed(37) { permission }
        assertFalse(allowed())
        permission = PermissionChecker.PERMISSION_GRANTED
        assertTrue(allowed())
        permission = PermissionChecker.PERMISSION_DENIED_APP_OP
        assertFalse(allowed())
    }
}
