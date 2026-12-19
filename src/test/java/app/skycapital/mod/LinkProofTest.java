package app.skycapital.mod;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LinkProofTest {
    @Test
    void matchesTheServer() {
        // Same value the API's linkServerId("ABC234") test expects.
        assertEquals("30815eed8d6d831e76d29141924a304f94964f4f", LinkProof.serverId("ABC234"));
        assertEquals(LinkProof.serverId("ABC234"), LinkProof.serverId(" abc-234 "));
    }

    @Test
    void secretIsWhatTheServerAccepts() {
        String secret = LinkProof.newSecret();
        assertTrue(secret.matches("[0-9A-F]{64}"));
        assertNotEquals(secret, LinkProof.newSecret());
        // Normalising must not change it, or the mod and the server would hash different text.
        assertEquals(secret, LinkProof.normalizeCode(secret));
    }

    @Test
    void approvePageOnlyTakesAWellFormedId() {
        assertEquals("https://skycapital.app/link-mod?req=" + "ab".repeat(16), LinkProof.approveUrl("ab".repeat(16)));
        assertThrows(IllegalArgumentException.class, () -> LinkProof.approveUrl("x&next=https://evil.example"));
        assertThrows(IllegalArgumentException.class, () -> LinkProof.approveUrl(null));
    }
}
