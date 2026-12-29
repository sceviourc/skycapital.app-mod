package app.skycapital.mod;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;

class LogImporterTest {
    private static final ZoneId UTC = ZoneOffset.UTC;

    @Test
    void keepsOnlyBazaarTradesWithTheirTimes() {
        List<Uploader.Event> events = LogImporter.parse(List.of(
            "[04:47:31] [Render thread/INFO]: [CHAT] [Bazaar] Bought 1x Booster Cookie for 12,594,998 coins!",
            "[04:47:40] [Render thread/INFO]: [CHAT] Guild > Someone: [Bazaar] Sold 5x Coal for 3 coins!",
            "[04:48:00] [Render thread/INFO]: [CHAT] [Bazaar] Submitting buy order...",
            "[04:48:02] [Render thread/INFO]: [System] [CHAT] §6[Bazaar] §eSold §a1§7x §aSweep Booster §efor §622,213 coins§e!",
            "[04:48:03] [Render thread/WARN]: Something unrelated"
        ), LocalDate.of(2026, 7, 4), UTC);
        assertEquals(2, events.size());
        assertEquals("[Bazaar] Bought 1x Booster Cookie for 12,594,998 coins!", events.get(0).line());
        assertEquals(LocalDate.of(2026, 7, 4).atTime(4, 47, 31).toInstant(ZoneOffset.UTC).toEpochMilli(), events.get(0).at());
        assertEquals("[Bazaar] Sold 1x Sweep Booster for 22,213 coins!", events.get(1).line());
        assertEquals("import", events.get(1).source());
    }

    @Test
    void movesToTheNextDayAfterMidnight() {
        List<String> lines = List.of(
            "[23:59:58] [Render thread/INFO]: [CHAT] [Bazaar] Sold 1x Coal for 3 coins!",
            "[00:00:05] [Render thread/INFO]: [CHAT] [Bazaar] Sold 1x Coal for 3 coins!");
        List<Uploader.Event> events = LogImporter.parse(lines, LocalDate.of(2026, 7, 4), UTC);
        assertEquals(LocalDate.of(2026, 7, 5).atStartOfDay().plusSeconds(5).toInstant(ZoneOffset.UTC).toEpochMilli(), events.get(1).at());
        assertEquals(1, LogImporter.midnights(lines));
    }

    @Test
    void aSmallStepBackIsNotMidnight() {
        // The clock corrected by a second, then daylight saving ending.
        List<String> lines = List.of(
            "[01:30:10] [Render thread/INFO]: [CHAT] [Bazaar] Sold 1x Coal for 3 coins!",
            "[01:30:09] [Render thread/INFO]: [CHAT] [Bazaar] Sold 1x Coal for 3 coins!",
            "[00:30:20] [Render thread/INFO]: [CHAT] [Bazaar] Sold 1x Coal for 3 coins!");
        assertEquals(0, LogImporter.midnights(lines));
        List<Uploader.Event> events = LogImporter.parse(lines, LocalDate.of(2026, 11, 1), UTC);
        assertEquals(LocalDate.of(2026, 11, 1).atTime(0, 30, 20).toInstant(ZoneOffset.UTC).toEpochMilli(), events.get(2).at());
    }

    @Test
    void keepsTheClockTimeOnDaysTheClocksChange() {
        ZoneId zone = ZoneId.of("America/New_York");
        for (LocalDate day : List.of(LocalDate.of(2026, 11, 1), LocalDate.of(2027, 3, 14), LocalDate.of(2027, 7, 4))) {
            List<Uploader.Event> events = LogImporter.parse(
                List.of("[15:00:07] [Render thread/INFO]: [CHAT] [Bazaar] Sold 1x Coal for 3 coins!"), day, zone);
            assertEquals(day.atTime(15, 0, 7), Instant.ofEpochMilli(events.get(0).at()).atZone(zone).toLocalDateTime());
        }
    }

    @Test
    void countsRepeatsInTheSameSecond() {
        List<Uploader.Event> events = LogImporter.parse(List.of(
            "[08:02:16] [Render thread/INFO]: [CHAT] [Bazaar] Sold 1x Coal for 3 coins!",
            "[08:02:16] [Render thread/INFO]: [CHAT] [Bazaar] Sold 1x Coal for 3 coins!",
            "[08:02:17] [Render thread/INFO]: [CHAT] [Bazaar] Sold 1x Coal for 3 coins!"
        ), LocalDate.of(2026, 7, 4), UTC);
        assertEquals(0, events.get(0).n());
        assertEquals(1, events.get(1).n());
        assertEquals(0, events.get(2).n());
    }

    @Test
    void stackedRepeatsCountLikeTheLiveOnes() {
        // Live, both lines arrive without the counter: n = 0 and 1. The import must send the same.
        List<Uploader.Event> events = LogImporter.parse(List.of(
            "[08:02:16] [Render thread/INFO]: [CHAT] [Bazaar] Sold 1x Coal for 3 coins!",
            "[08:02:16] [Render thread/INFO]: [CHAT] [Bazaar] Sold 1x Coal for 3 coins! (2)",
            "[08:02:19] [Render thread/INFO]: [CHAT] [Bazaar] Sold 1x Coal for 3 coins! (3)"
        ), LocalDate.of(2026, 7, 4), UTC);
        assertEquals(3, events.size());
        for (Uploader.Event e : events) assertEquals("[Bazaar] Sold 1x Coal for 3 coins!", e.line());
        assertEquals(List.of(0, 1, 0), events.stream().map(Uploader.Event::n).toList());
    }

    @Test
    void findsOtherProfilesLogs(@org.junit.jupiter.api.io.TempDir Path tmp) throws Exception {
        Path profiles = tmp.resolve("profiles");
        Path current = profiles.resolve("SkyBlock Enhanced Modern Edition");
        Files.createDirectories(current.resolve("logs"));
        Files.createDirectories(profiles.resolve("SkyBlock Enhanced - Modern Edition").resolve("logs"));
        Files.createDirectories(profiles.resolve("Empty profile"));
        List<Path> folders = LogImporter.logFolders(current);
        assertEquals(2, folders.size());
        assertEquals(current.resolve("logs"), folders.get(0));

        Path loose = tmp.resolve("somewhere").resolve("game");
        Files.createDirectories(loose.resolve("logs"));
        Files.createDirectories(tmp.resolve("somewhere").resolve("other").resolve("logs"));
        assertEquals(1, LogImporter.logFolders(loose).size());
    }

    @Test
    void findsOtherPrismInstances(@org.junit.jupiter.api.io.TempDir Path tmp) throws Exception {
        Path instances = tmp.resolve("instances");
        for (String logs : new String[] {"New/minecraft/logs", "Old/minecraft/logs", "Older/.minecraft/logs"}) {
            Files.createDirectories(instances.resolve(logs));
        }
        assertEquals(3, LogImporter.logFolders(instances.resolve("New/minecraft")).size());
        assertEquals(3, LogImporter.logFolders(instances.resolve("Older/.minecraft")).size());

        // A Modrinth profile that is itself called "minecraft".
        Path profiles = tmp.resolve("profiles");
        Files.createDirectories(profiles.resolve("minecraft/logs"));
        Files.createDirectories(profiles.resolve("Other/logs"));
        assertEquals(2, LogImporter.logFolders(profiles.resolve("minecraft")).size());
    }
}
