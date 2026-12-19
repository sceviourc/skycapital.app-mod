package app.skycapital.mod;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class LinkProofTest {
    @Test
    void matchesTheServer() {
        // Same value the API's linkServerId("ABC234") test expects.
        assertEquals("30815eed8d6d831e76d29141924a304f94964f4f", LinkProof.serverId("ABC234"));
        assertEquals(LinkProof.serverId("ABC234"), LinkProof.serverId(" abc-234 "));
    }
}
