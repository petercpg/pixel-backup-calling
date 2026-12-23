package local.pixelbackupcalling

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class BackupCallingManagerTest {
    @Test
    fun identityKeyUsesMccMncAndSlot() {
        assertEquals(
            "466-92-0",
            BackupCallingManager.simIdentityKey("466", "92", 0, "Chunghwa Telecom"),
        )
    }

    @Test
    fun identityKeyDistinguishesSlotAndCarrier() {
        val chunghwaSlot0 =
            BackupCallingManager.simIdentityKey("466", "92", 0, "Chunghwa Telecom")
        val chunghwaSlot1 =
            BackupCallingManager.simIdentityKey("466", "92", 1, "Chunghwa Telecom")
        val telloSlot1 =
            BackupCallingManager.simIdentityKey("310", "260", 1, "Tello")
        assertNotEquals(chunghwaSlot0, chunghwaSlot1)
        assertNotEquals(chunghwaSlot1, telloSlot1)
    }

    @Test
    fun identityKeyFallsBackToCarrierName() {
        assertEquals(
            "carrier:au@1",
            BackupCallingManager.simIdentityKey(null, null, 1, " au "),
        )
        assertEquals(
            "carrier:au@1",
            BackupCallingManager.simIdentityKey("", " ", 1, "AU"),
        )
    }
}
