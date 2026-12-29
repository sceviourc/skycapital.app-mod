package app.skycapital.mod;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Finds the player's past Bazaar trades in Minecraft's own log files
 * (logs/latest.log and the dated .log.gz archives), so flips from before the
 * mod was installed can be imported once. Only Bazaar and Auction House trade
 * lines are kept (same filter as live tracking, BazaarLines.tradeLine); nothing
 * else in the logs leaves the computer.
 */
public final class LogImporter {
    /** "[04:47:31] [Render thread/INFO]: [CHAT] [Bazaar] Bought 1x ..." (some setups add "[System] "). */
    private static final Pattern LOG_LINE =
        Pattern.compile("^\\[(\\d{2}):(\\d{2}):(\\d{2})\\] \\[[^\\]]*\\]: (?:\\[System\\] )?\\[CHAT\\] (.*)$");
    /** Archived logs are named by the day they cover: 2026-07-04-1.log.gz. */
    private static final Pattern ARCHIVE_NAME = Pattern.compile("^(\\d{4}-\\d{2}-\\d{2})-\\d+\\.log\\.gz$");

    private static final List<String> GAME_FOLDERS = List.of(".minecraft", "minecraft");

    private LogImporter() {}

    /**
     * Trade lines from one log file. {@code day} is the date of the file's first
     * line; when the clock jumps back by hours (past midnight) the day moves on.
     */
    static List<Uploader.Event> parse(Iterable<String> lines, LocalDate day, ZoneId zone) {
        List<Uploader.Event> out = new ArrayList<>();
        Map<String, Integer> repeats = new HashMap<>();
        long repeatAt = Long.MIN_VALUE;
        int prev = -1;
        for (String raw : lines) {
            Matcher m = LOG_LINE.matcher(raw);
            if (!m.matches()) continue;
            int secs = Integer.parseInt(m.group(1)) * 3600 + Integer.parseInt(m.group(2)) * 60 + Integer.parseInt(m.group(3));
            if (crossedMidnight(prev, secs)) day = day.plusDays(1);
            prev = secs;
            String line = BazaarLines.tradeLine(m.group(4));
            if (line == null) continue;
            long at = day.atStartOfDay().plusSeconds(secs).atZone(zone).toInstant().toEpochMilli();
            if (at != repeatAt) {
                repeatAt = at;
                repeats.clear();
            }
            int n = repeats.merge(line, 1, Integer::sum) - 1;
            out.add(new Uploader.Event(line, at, null, n, "import"));
        }
        return out;
    }

    /**
     * Past midnight the clock drops by most of a day. A small step back is the computer correcting its
     * clock, or daylight saving ending, and the day stays the same.
     */
    private static boolean crossedMidnight(int prev, int secs) {
        return prev >= 0 && secs + 2 * 3600 < prev;
    }

    /** How many midnights these lines cross. */
    static int midnights(Iterable<String> lines) {
        int count = 0;
        int prev = -1;
        for (String raw : lines) {
            Matcher m = LOG_LINE.matcher(raw);
            if (!m.matches()) continue;
            int secs = Integer.parseInt(m.group(1)) * 3600 + Integer.parseInt(m.group(2)) * 60 + Integer.parseInt(m.group(3));
            if (crossedMidnight(prev, secs)) count++;
            prev = secs;
        }
        return count;
    }

    /**
     * The logs folders to look in: this game's, plus those of the other profiles
     * of the same launcher (Modrinth "profiles", Prism/MultiMC "instances"),
     * since a modpack update usually makes a new profile and leaves the old logs
     * behind. Only [Bazaar] lines are ever read out of them.
     */
    public static List<Path> logFolders(Path gameDir) {
        List<Path> out = new ArrayList<>();
        Path own = gameDir.resolve("logs");
        out.add(own);
        // Prism keeps the game in a "minecraft" or ".minecraft" folder inside the instance.
        Path container = gameDir.getParent();
        if (!holdsProfiles(container) && gameDir.getFileName() != null && GAME_FOLDERS.contains(gameDir.getFileName().toString())) {
            container = container == null ? null : container.getParent();
        }
        if (!holdsProfiles(container)) return out;
        try (DirectoryStream<Path> siblings = Files.newDirectoryStream(container, Files::isDirectory)) {
            for (Path sibling : siblings) {
                List<Path> places = new ArrayList<>(List.of(sibling.resolve("logs")));
                for (String game : GAME_FOLDERS) places.add(sibling.resolve(game).resolve("logs"));
                for (Path logs : places) {
                    if (Files.isDirectory(logs) && !logs.normalize().equals(own.normalize())) out.add(logs);
                }
            }
        } catch (IOException e) {
            SkyCapitalMod.LOG.warn("SkyCapital: couldn't list other profiles", e);
        }
        return out;
    }

    private static boolean holdsProfiles(Path folder) {
        if (folder == null || folder.getFileName() == null) return false;
        String name = folder.getFileName().toString().toLowerCase();
        return name.equals("profiles") || name.equals("instances");
    }

    /** Every past trade in all of {@code folders}, from before {@code beforeMs}, oldest first. */
    public static List<Uploader.Event> scanAll(List<Path> folders, long beforeMs) {
        List<Uploader.Event> all = new ArrayList<>();
        for (Path folder : folders) all.addAll(scan(folder, beforeMs));
        all.sort(Comparator.comparingLong(Uploader.Event::at));
        return all;
    }

    /**
     * Every past trade in {@code logsDir} from before {@code beforeMs} (when the
     * mod started tracking live, so nothing is counted twice), oldest first.
     */
    public static List<Uploader.Event> scan(Path logsDir, long beforeMs) {
        ZoneId zone = ZoneId.systemDefault();
        List<Uploader.Event> all = new ArrayList<>();
        if (!Files.isDirectory(logsDir)) return all;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(logsDir)) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                try {
                    Matcher archive = ARCHIVE_NAME.matcher(name);
                    if (archive.matches()) {
                        all.addAll(parse(readLines(file, true), LocalDate.parse(archive.group(1)), zone));
                    } else if (name.equals("latest.log")) {
                        // latest.log is still being written: it ends today, so count back the midnights it crossed.
                        List<String> lines = readLines(file, false);
                        LocalDate end = LocalDate.ofInstant(Instant.ofEpochMilli(Files.getLastModifiedTime(file).toMillis()), zone);
                        all.addAll(parse(lines, end.minusDays(midnights(lines)), zone));
                    }
                } catch (IOException | RuntimeException e) {
                    SkyCapitalMod.LOG.warn("SkyCapital: skipped unreadable log {}", name, e);
                }
            }
        } catch (IOException e) {
            SkyCapitalMod.LOG.warn("SkyCapital: couldn't list the logs folder", e);
        }
        all.removeIf(e -> e.at() >= beforeMs);
        all.sort(Comparator.comparingLong(Uploader.Event::at));
        return all;
    }

    private static List<String> readLines(Path file, boolean gzip) throws IOException {
        // Every chat line counts for the midnight check, so keep those; the rest of a modded log is
        // most of its size and is dropped early.
        List<String> lines = new ArrayList<>();
        try (InputStream in = gzip ? new GZIPInputStream(Files.newInputStream(file)) : Files.newInputStream(file);
             BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("[") && line.contains("[CHAT]")) lines.add(line);
            }
        }
        return lines;
    }
}
