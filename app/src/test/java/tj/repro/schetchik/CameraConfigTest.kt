package tj.repro.schetchik

import org.junit.Assert.*
import org.junit.Test

class CameraConfigTest {
    private val base = CameraConfig(host = "192.168.1.64", password = "abc12345")

    @Test fun hikvisionAddress() {
        assertEquals("rtsp://admin:abc12345@192.168.1.64:554/Streaming/Channels/102", base.rtspUrl())
        assertTrue(base.copy(lightStream = false).rtspUrl().endsWith("/101"))
        assertTrue(base.copy(channel = 12).rtspUrl().endsWith("/1202"))
    }

    @Test fun specialCharactersInPassword() {
        assertTrue("admin:a%23b%2Fc%40d@" in base.copy(password = "a#b/c@d").rtspUrl())
    }

    @Test fun passwordIsNeverShown() = assertFalse("abc12345" in base.safeUrl())

    @Test fun otherBrands() =
        assertTrue(base.copy(customPath = "/live/ch1").rtspUrl().endsWith(":554/live/ch1"))

    @Test fun mistakesAreCaught() {
        assertNull(base.problem())
        assertNotNull(base.copy(host = "").problem())
        assertNotNull(base.copy(host = "http://192.168.1.64").problem())
        assertNotNull(base.copy(port = 0).problem())
    }

    @Test fun wrongPasswordIsNotRetried() {
        assertTrue(isLoginError("RtspPlaybackException DESCRIBE 401"))
        assertFalse(isLoginError("timeout"))
    }

    @Test fun errorsAreExplained() {
        assertTrue("парол" in explainError("RTSP 401", "x"))
        assertTrue("Wi-Fi" in explainError("SocketTimeoutException timeout", "x"))
    }
}
