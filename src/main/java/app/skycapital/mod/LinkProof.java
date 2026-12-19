package app.skycapital.mod;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * The Mojang "server id" the mod joins to prove the account when linking. It is
 * the SHA-1 of the link code, so it only works for this one code: a Minecraft
 * server the player joins can't reuse a join to claim the account. SkyCapital
 * computes the same value (linkServerId in the API).
 */
public final class LinkProof {
    private LinkProof() {}

    /** The code as SkyCapital reads it: upper case, no spaces or dashes. */
    public static String normalizeCode(String raw) {
        return raw == null ? "" : raw.toUpperCase(Locale.ROOT).replaceAll("[\\s-]", "");
    }

    /**
     * A fresh secret for one-click linking: 64 upper-case hex characters. It stays on this
     * computer and with SkyCapital; the browser page only ever sees the request's public id.
     */
    public static String newSecret() {
        byte[] bytes = new byte[32];
        new java.security.SecureRandom().nextBytes(bytes);
        return HexFormat.of().withUpperCase().formatHex(bytes);
    }

    /** The page the player approves the link on. Only a well-formed id is put in the address. */
    public static String approveUrl(String requestId) {
        if (requestId == null || !requestId.matches("[0-9a-f]{32}")) throw new IllegalArgumentException("bad request id");
        return "https://skycapital.app/link-mod?req=" + requestId;
    }

    public static String serverId(String code) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-1").digest(("skycapital-link:" + normalizeCode(code)).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
