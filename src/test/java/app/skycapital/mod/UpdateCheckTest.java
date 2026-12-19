package app.skycapital.mod;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class UpdateCheckTest {
    @Test
    void comparesVersionNumbers() {
        assertTrue(UpdateCheck.isNewer("v0.2.0", "0.1.0+mc26.2"));
        assertTrue(UpdateCheck.isNewer("0.1.10", "0.1.9"));
        assertFalse(UpdateCheck.isNewer("v0.1.0+mc26.2", "0.1.0+mc26.2"));
        assertFalse(UpdateCheck.isNewer("0.0.9", "0.1.0"));
        assertFalse(UpdateCheck.isNewer("latest", "0.1.0"));
    }

    @Test
    void cleansTags() {
        assertEquals("0.2.0", UpdateCheck.clean("v0.2.0+mc26.2"));
    }
}
