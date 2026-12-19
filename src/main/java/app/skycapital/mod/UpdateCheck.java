package app.skycapital.mod;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * Once per game launch: asks GitHub for the newest release of the mod. If it is
 * newer than this one, the mod says so in chat with a link. Sends nothing about
 * the player; GitHub only sees an anonymous request.
 */
public final class UpdateCheck {
    static final String RELEASES_API = "https://api.github.com/repos/sceviourc/skycapital.app-mod/releases/latest";
    public static final String RELEASES_PAGE = "https://github.com/sceviourc/skycapital.app-mod/releases/latest";

    private final String current;
    private volatile boolean checked = false;

    public UpdateCheck(String currentVersion) {
        this.current = currentVersion;
    }

    /** The newer version's number, or null when up to date, offline or no release yet. Runs once. */
    public CompletableFuture<String> checkOnce() {
        if (checked) return CompletableFuture.completedFuture(null);
        checked = true;
        HttpRequest req = HttpRequest.newBuilder(URI.create(RELEASES_API))
            .timeout(Duration.ofSeconds(10))
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "SkyCapital.app-mod")
            .GET().build();
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
            .sendAsync(req, HttpResponse.BodyHandlers.ofString())
            .thenApply(res -> {
                if (res.statusCode() != 200) return null;
                JsonObject json = JsonParser.parseString(res.body()).getAsJsonObject();
                String tag = json.has("tag_name") ? json.get("tag_name").getAsString() : null;
                return tag != null && isNewer(tag, current) ? clean(tag) : null;
            })
            .exceptionally(e -> null);
    }

    /** "v0.2.0+mc26.2" -> "0.2.0". */
    static String clean(String v) {
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int plus = s.indexOf('+');
        return plus >= 0 ? s.substring(0, plus) : s;
    }

    /** True when {@code latest} is a higher x.y.z than {@code current}. Anything unreadable counts as not newer. */
    static boolean isNewer(String latest, String current) {
        int[] a = parts(clean(latest)), b = parts(clean(current));
        if (a == null || b == null) return false;
        for (int i = 0; i < 3; i++) if (a[i] != b[i]) return a[i] > b[i];
        return false;
    }

    private static int[] parts(String v) {
        String[] p = v.split("[.-]");
        if (p.length < 3) return null;
        try {
            return new int[] {Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])};
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
