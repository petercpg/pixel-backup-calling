package local.pixelbackupcalling

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrokerResultTest {
    @Test
    fun fullSuccessIsNotPartial() {
        val result = BrokerResult(isConfigApplied = true, isUserFlagApplied = true, message = null)
        assertTrue(result.isSuccess)
        assertFalse(result.isPartial)
    }

    @Test
    fun configOnlyIsPartial() {
        val result = BrokerResult(
            isConfigApplied = true,
            isUserFlagApplied = false,
            message = "flag failed",
        )
        assertFalse(result.isSuccess)
        assertTrue(result.isPartial)
    }

    @Test
    fun configFailureIsNotPartial() {
        val result = BrokerResult(isConfigApplied = false, isUserFlagApplied = false, message = "x")
        assertFalse(result.isSuccess)
        assertFalse(result.isPartial)
    }
}
