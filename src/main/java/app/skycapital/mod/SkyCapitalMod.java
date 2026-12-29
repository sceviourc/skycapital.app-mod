package app.skycapital.mod;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.resources.Identifier;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * SkyCapital.app companion mod. Read-only by design: it listens to Hypixel's
 * "[Bazaar] ..." and Auction House trade notices and sends them to the
 * player's SkyCapital account. It
 * never clicks, claims, relists or sends anything to the game server.
 */
public final class SkyCapitalMod implements ClientModInitializer {
    public static final String MOD_ID = "skycapital";
    public static final Logger LOG = LoggerFactory.getLogger("SkyCapital");
    private static final int FLUSH_EVERY_TICKS = 20 * 10;

    private ModConfig config;
    private Uploader uploader;
    private SessionHud hud;
    private OrderScreenReader orderScreen;
    private AlertPoller alerts;
    private int ticks;
    private long repeatSecond = -1;
    private final java.util.Map<String, Integer> repeats = new java.util.HashMap<>();
    private final HiddenLines hiddenLines = new HiddenLines();
    /** Messages other mods are still looking at, as the server sent them. The last one in is settled first. */
    private final java.util.ArrayDeque<String> asSent = new java.util.ArrayDeque<>();
    /** Past trades found by the last scan, waiting for the player's yes. */
    private List<Uploader.Event> foundPast = null;
    private boolean importing = false;
    /** A screen to open on the next tick (a command runs while chat is still closing). */
    private net.minecraft.client.gui.screens.Screen openNext = null;
    private PriceTooltips tooltips;
    private AlertSounds sounds;
    /** After other mods, so their price lines are already on the tooltip. */
    private static final Identifier LATE = Identifier.fromNamespaceAndPath(MOD_ID, "late");
    /** Before other mods: once one hides a message, the ones after it aren't asked. */
    private static final Identifier EARLY = Identifier.fromNamespaceAndPath(MOD_ID, "early");

    private static SkyCapitalMod INSTANCE;
    private UpdateCheck updateCheck;

    static SkyCapitalMod instance() {
        return INSTANCE;
    }

    ModConfig config() {
        return config;
    }

    SessionHud hud() {
        return hud;
    }

    @Override
    public void onInitializeClient() {
        INSTANCE = this;
        Path dir = FabricLoader.getInstance().getConfigDir().resolve(MOD_ID);
        String version = FabricLoader.getInstance().getModContainer(MOD_ID)
            .map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("dev");
        config = ModConfig.load(dir);
        uploader = new Uploader(config, dir, version);
        hud = new SessionHud(config, uploader);
        updateCheck = new UpdateCheck(version);
        orderScreen = new OrderScreenReader(config, uploader);
        sounds = new AlertSounds(config);
        alerts = new AlertPoller(config, uploader, (kind, message) -> Minecraft.getInstance().execute(() -> {
            Minecraft m = Minecraft.getInstance();
            if (m.player == null) return;
            if ("outbid".equals(kind)) sounds.outbid();
            ChatFormatting tag = "outbid".equals(kind) ? ChatFormatting.RED : ChatFormatting.GREEN;
            m.player.sendSystemMessage(prefix().append(Component.literal("outbid".equals(kind) ? "Outbid " : "").withStyle(tag))
                .append(Component.literal(message.startsWith("Outbid ") ? message.substring(7) : message).withStyle(ChatFormatting.WHITE)));
        }));
        tooltips = new PriceTooltips(config, uploader, SkyCapitalMod::onHypixel);
        ItemTooltipCallback.EVENT.addPhaseOrdering(Event.DEFAULT_PHASE, LATE);
        ItemTooltipCallback.EVENT.register(LATE, (stack, context, flag, lines) -> tooltips.onTooltip(stack, lines));
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "session"), Version.hudElement(hud::draw));
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> client.execute(() -> {
            if (onHypixel()) hud.join();
            else hud.leave();
            if (onHypixel() && !config.linked() && !config.welcomed) {
                // A few seconds in, so the lobby's own join messages don't bury it.
                CompletableFuture.delayedExecutor(5, java.util.concurrent.TimeUnit.SECONDS).execute(() -> client.execute(this::welcome));
            }
            if (onHypixel() && config.updateCheck) updateCheck.checkOnce().thenAccept(newer -> {
                if (newer != null) client.execute(() -> announceUpdate(newer));
            });
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> hud.leave());
        uploader.onUnlinked(msg -> Minecraft.getInstance().execute(() -> tell(msg, ChatFormatting.RED)));
        uploader.onMessage(msg -> Minecraft.getInstance().execute(() -> {
            if (config.flipMessages) tell(msg, ChatFormatting.GREEN);
        }));

        // Server/system messages only. Player chat arrives on a different event and is never read.
        // ALLOW_GAME comes first, before other mods shorten a message ("927k coins"), so the text is taken there.
        // GAME or GAME_CANCELED follows at once and says if another mod kept it out of chat.
        // Always answers true: this mod never hides a message.
        ClientReceiveMessageEvents.ALLOW_GAME.addPhaseOrdering(EARLY, Event.DEFAULT_PHASE);
        ClientReceiveMessageEvents.ALLOW_GAME.register(EARLY, (message, overlay) -> {
            if (!overlay) asSent.push(message.getString());
            return true;
        });
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!overlay) onServerMessage(asSent.isEmpty() ? message.getString() : asSent.pop(), false);
        });
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> {
            if (!overlay) onServerMessage(asSent.isEmpty() ? message.getString() : asSent.pop(), true);
        });

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            // Another mod stopped these without either event.
            while (!asSent.isEmpty()) onServerMessage(asSent.pop(), true);
            if (openNext != null) {
                client.gui.setScreen(openNext);
                openNext = null;
            }
            if (++ticks % FLUSH_EVERY_TICKS == 0) uploader.flush();
            hud.tick();
            orderScreen.tick(client, onHypixel());
            if (ticks % 20 == 0) alerts.tick(onHypixel());
            if (ticks % 5 == 0) tooltips.tick();
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> uploader.flush());

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
            literal("skycapital")
                .executes(this::help)
                .then(literal("link").executes(this::browserLink).then(argument("code", StringArgumentType.word()).executes(this::link)))
                .then(literal("status").executes(this::status))
                .then(literal("networth").executes(this::networth))
                .then(literal("settings").executes(ctx -> { openNext = new SettingsScreen(null); return 1; }))
                .then(literal("nw").executes(this::networth))
                .then(literal("pause").executes(ctx -> setPaused(ctx, true)))
                .then(literal("resume").executes(ctx -> setPaused(ctx, false)))
                .then(literal("unlink").executes(this::unlink))
                .then(literal("hud")
                    .executes(this::toggleHud)
                    .then(literal("move").executes(this::moveHud))
                    .then(literal("corner").executes(this::cornerHud))
                    .then(literal("bazaar").executes(ctx -> toggleSection(true)))
                    .then(literal("ah").executes(ctx -> toggleSection(false))))
                .then(literal("session").then(literal("reset").executes(this::resetSession)))
                .then(literal("alerts").executes(this::toggleAlerts))
                .then(literal("sounds").executes(this::toggleSounds))
                .then(literal("flips").executes(this::toggleFlipMessages))
                .then(literal("tooltips").executes(this::toggleTooltips))
                .then(literal("import")
                    .executes(ctx -> { offerImport(true); return 1; })
                    .then(literal("confirm").executes(this::confirmImport))
                    .then(literal("skip").executes(this::skipImport)))
        ));
    }

    /** One message from the server, as Hypixel sent it. Runs on the game thread, so a surprise in one must not reach the game. */
    private void onServerMessage(String message, boolean hidden) {
        try {
            if (!onHypixel()) return;
            String line = BazaarLines.tradeLine(message);
            if (line == null || hiddenLines.isCopy(line, hidden, ticks)) return;
            if (BazaarLines.isOrderFilled(line)) sounds.filled();
            UUID player = Minecraft.getInstance().getUser().getProfileId();
            long now = System.currentTimeMillis();
            if (now / 1000 != repeatSecond) {
                repeatSecond = now / 1000;
                repeats.clear();
            }
            int n = repeats.merge(line, 1, Integer::sum) - 1;
            uploader.add(new Uploader.Event(line, now, player == null ? null : player.toString(), n));
            hud.poke();
        } catch (RuntimeException e) {
            LOG.warn("SkyCapital: couldn't read a trade message", e);
        }
    }

    private static boolean onHypixel() {
        ServerData server = Minecraft.getInstance().getCurrentServer();
        return server != null && BazaarLines.isHypixel(server.ip);
    }

    private static void announceUpdate(String newer) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        mc.player.sendSystemMessage(prefix()
            .append(Component.literal("Version " + newer + " is out. ").withStyle(ChatFormatting.YELLOW))
            .append(Component.literal("[Download]").withStyle(s -> s.withColor(ChatFormatting.AQUA).withUnderlined(true)
                .withClickEvent(new net.minecraft.network.chat.ClickEvent.OpenUrl(java.net.URI.create(UpdateCheck.RELEASES_PAGE))))));
    }

    private static void tell(String text, ChatFormatting colour) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        mc.player.sendSystemMessage(prefix().append(Component.literal(text).withStyle(colour)));
    }

    private static MutableComponent prefix() {
        return Component.literal("[SkyCapital] ").withStyle(ChatFormatting.GOLD);
    }

    private static MutableComponent button(String label, String command, ChatFormatting colour) {
        return Component.literal("[" + label + "]")
            .withStyle(style -> style.withColor(colour).withBold(true).withClickEvent(new ClickEvent.RunCommand(command)));
    }

    private int help(CommandContext<FabricClientCommandSource> ctx) {
        tell("Tracks your Bazaar and Auction House flips on skycapital.app. Read-only: it never clicks or trades for you.", ChatFormatting.GRAY);
        tell("/skycapital link  ·  settings  ·  networth  ·  status  ·  import  ·  hud  ·  hud move  ·  hud corner  ·  hud bazaar  ·  hud ah  ·  session reset  ·  alerts  ·  sounds  ·  flips  ·  tooltips  ·  pause  ·  resume  ·  unlink", ChatFormatting.GRAY);
        return 1;
    }

    private int link(CommandContext<FabricClientCommandSource> ctx) {
        String code = StringArgumentType.getString(ctx, "code").trim();
        Minecraft mc = Minecraft.getInstance();
        JsonObject body = new JsonObject();
        body.addProperty("code", code);
        UUID uuid = mc.getUser().getProfileId();
        body.addProperty("mcUuid", uuid == null ? null : uuid.toString());
        body.addProperty("mcName", mc.getUser().getName());
        tell("Linking...", ChatFormatting.GRAY);
        // Prove the account the way servers do: tell Mojang we're "joining" a server id made from the
        // link code, and SkyCapital asks Mojang if we did. The login token goes only to Mojang, never to
        // SkyCapital. Tying the id to the code means no other server can reuse a join to claim the account.
        String serverId = LinkProof.serverId(code);
        CompletableFuture.runAsync(() -> {
            try {
                mc.services().sessionService().joinServer(mc.getUser().getProfileId(), mc.getUser().getAccessToken(), serverId);
                body.addProperty("serverId", serverId);
            } catch (Exception e) {
                LOG.info("SkyCapital: Mojang check skipped ({})", e.getMessage());
            }
        }).thenCompose(v -> uploader.post("/mod/link", body, null)).whenComplete((res, err) -> mc.execute(() -> {
            if (err != null) {
                tell("Couldn't reach SkyCapital. Try again in a minute.", ChatFormatting.RED);
                return;
            }
            if (res.statusCode() >= 500 || res.statusCode() == 429) {
                tell("SkyCapital isn't answering right now. Try the same code again in a minute.", ChatFormatting.RED);
                return;
            }
            if (res.statusCode() != 200) {
                tell("That code didn't work. Get a new one on skycapital.app (Settings > Mod).", ChatFormatting.RED);
                return;
            }
            try {
                applyLink(JsonParser.parseString(res.body()).getAsJsonObject());
            } catch (RuntimeException e) {
                LOG.warn("SkyCapital: bad link response", e);
                tell("Something went wrong linking. Try again.", ChatFormatting.RED);
            }
        }));
        return 1;
    }

    /** Save the device token from a successful link (typed code or browser approval) and say so. */
    private void applyLink(JsonObject json) {
        String old = config.token;
        config.token = json.get("token").getAsString();
        uploader.revoke(old); // linked again with a typed code: don't leave the old link behind
        config.linkedTo = json.has("account") && !json.get("account").isJsonNull() ? json.get("account").getAsString() : null;
        config.paused = false;
        config.welcomed = true;
        config.save();
        tell("Linked" + (config.linkedTo != null ? " to " + config.linkedTo : "") + ". Your Bazaar and Auction House trades will show on SkyCapital.", ChatFormatting.GREEN);
        boolean verified = json.has("verified") && json.get("verified").getAsBoolean();
        String placed = json.has("placed") && !json.get("placed").isJsonNull() ? json.get("placed").getAsString() : "";
        if (verified && ("primary".equals(placed) || "extra".equals(placed))) {
            tell("Account verified with Mojang and added to your SkyCapital account.", ChatFormatting.GREEN);
        } else if (verified && "full".equals(placed)) {
            tell("Account verified, but your SkyCapital account already has the most Minecraft accounts it can hold.", ChatFormatting.YELLOW);
        }
        uploader.flush();
        if (!config.importAsked) offerImport(false);
    }

    /** One-time hello for a fresh install: what the mod does and a button that links it. */
    private void welcome() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || config.linked() || config.welcomed || !onHypixel()) return;
        config.welcomed = true;
        config.save();
        tell("Thanks for installing SkyCapital.app. It tracks your Bazaar and Auction House flips and shows prices in game. It only reads; it never clicks or trades for you.", ChatFormatting.GRAY);
        mc.player.sendSystemMessage(prefix()
            .append(Component.literal("Connect it to your SkyCapital account: ").withStyle(ChatFormatting.WHITE))
            .append(button("Link my account", "/skycapital link", ChatFormatting.GREEN)));
    }

    /** Bumped on every /skycapital link, so an older attempt stops polling. */
    private volatile int linkAttempt = 0;

    /**
     * /skycapital link with no code: open skycapital.app in the browser, the player presses
     * Approve there, and the mod collects its token. The secret made here never goes in the
     * address; the page only gets the request's public id.
     */
    private int browserLink(CommandContext<FabricClientCommandSource> ctx) {
        if (config.linked()) {
            tell("Already linked" + (config.linkedTo != null ? " to " + config.linkedTo : "") + ". Use /skycapital unlink first to link a different account.", ChatFormatting.YELLOW);
            return 1;
        }
        Minecraft mc = Minecraft.getInstance();
        final int attempt = ++linkAttempt;
        final String secret = LinkProof.newSecret();
        final String serverId = LinkProof.serverId(secret);
        JsonObject body = new JsonObject();
        body.addProperty("secret", secret);
        UUID uuid = mc.getUser().getProfileId();
        body.addProperty("mcUuid", uuid == null ? null : uuid.toString());
        body.addProperty("mcName", mc.getUser().getName());
        tell("Starting the link...", ChatFormatting.GRAY);
        CompletableFuture.runAsync(() -> {
            try {
                // Same proof as the typed code: Mojang is told we "joined" an id made from the secret.
                mc.services().sessionService().joinServer(mc.getUser().getProfileId(), mc.getUser().getAccessToken(), serverId);
                body.addProperty("serverId", serverId);
            } catch (Exception e) {
                LOG.info("SkyCapital: Mojang check skipped ({})", e.getMessage());
            }
        }).thenCompose(v -> uploader.post("/mod/link-request", body, null)).whenComplete((res, err) -> mc.execute(() -> {
            if (err != null || res.statusCode() != 200) {
                tell("Couldn't start the link. Try again in a minute, or get a code on skycapital.app (Settings > Mod) and type /skycapital link <code>.", ChatFormatting.RED);
                return;
            }
            String id;
            String code;
            java.net.URI page;
            try {
                JsonObject json = JsonParser.parseString(res.body()).getAsJsonObject();
                id = json.get("id").getAsString();
                code = json.get("code").getAsString().replaceAll("[^A-Z0-9]", "");
                page = java.net.URI.create(LinkProof.approveUrl(id));
            } catch (RuntimeException e) {
                LOG.warn("SkyCapital: bad link-request response", e);
                tell("Something went wrong starting the link. Try again.", ChatFormatting.RED);
                return;
            }
            if (mc.player != null) {
                mc.player.sendSystemMessage(prefix()
                    .append(Component.literal("Your browser is opening skycapital.app. Check the code there is ").withStyle(ChatFormatting.WHITE))
                    .append(Component.literal(code).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
                    .append(Component.literal(", then press Approve. ").withStyle(ChatFormatting.WHITE))
                    .append(Component.literal("[Open the page]").withStyle(s -> s.withColor(ChatFormatting.AQUA).withUnderlined(true)
                        .withClickEvent(new ClickEvent.OpenUrl(page)))));
            }
            try {
                Version.openUri(page);
            } catch (RuntimeException e) {
                LOG.info("SkyCapital: couldn't open the browser ({})", e.getMessage());
            }
            pollLink(attempt, id, secret, 0);
        }));
        return 1;
    }

    /** Ask every 2 seconds, for up to 15 minutes (time to make an account), whether the player pressed Approve. */
    private void pollLink(int attempt, String id, String secret, int tries) {
        if (attempt != linkAttempt || config.linked()) return;
        if (tries >= 450) {
            Minecraft.getInstance().execute(() -> tell("The link request ran out. Type /skycapital link to try again.", ChatFormatting.YELLOW));
            return;
        }
        JsonObject body = new JsonObject();
        body.addProperty("id", id);
        body.addProperty("secret", secret);
        CompletableFuture.delayedExecutor(2, java.util.concurrent.TimeUnit.SECONDS).execute(() ->
            uploader.post("/mod/link-poll", body, null).whenComplete((res, err) -> Minecraft.getInstance().execute(() -> {
                if (attempt != linkAttempt || config.linked()) return;
                if (err != null || (res.statusCode() != 200 && res.statusCode() != 404)) {
                    pollLink(attempt, id, secret, tries + 1); // a blip: keep waiting
                    return;
                }
                if (res.statusCode() == 404) {
                    tell("The link request ran out or was cancelled. Type /skycapital link to try again.", ChatFormatting.YELLOW);
                    return;
                }
                try {
                    JsonObject json = JsonParser.parseString(res.body()).getAsJsonObject();
                    if ("approved".equals(json.get("status").getAsString())) applyLink(json);
                    else pollLink(attempt, id, secret, tries + 1);
                } catch (RuntimeException e) {
                    LOG.warn("SkyCapital: bad link-poll response", e);
                    tell("Something went wrong linking. Try again.", ChatFormatting.RED);
                }
            })));
    }

    private int status(CommandContext<FabricClientCommandSource> ctx) {
        if (!config.linked()) {
            tell("Not linked. Type /skycapital link to connect your SkyCapital account.", ChatFormatting.YELLOW);
        } else {
            tell("Linked" + (config.linkedTo != null ? " to " + config.linkedTo : "") + (config.paused ? ", paused" : "")
                + ". " + uploader.pendingCount() + " trade(s) waiting to send.", ChatFormatting.GREEN);
        }
        return 1;
    }

    private int networth(CommandContext<FabricClientCommandSource> ctx) {
        if (!config.linked()) {
            tell("Link first: type /skycapital link.", ChatFormatting.YELLOW);
            return 1;
        }
        openNext = new NetworthScreen(config, uploader);
        return 1;
    }

    private int setPaused(CommandContext<FabricClientCommandSource> ctx, boolean paused) {
        config.paused = paused;
        config.save();
        tell(paused ? "Paused. Trades are kept on your computer until you resume." : "Resumed.", ChatFormatting.GRAY);
        if (!paused) uploader.flush();
        return 1;
    }

    /**
     * Looks through the game's logs folder for Bazaar trades from before the mod
     * was installed and asks once whether to send them. {@code asked} = the
     * player typed /skycapital import (so "none found" is worth saying).
     */
    private void offerImport(boolean asked) {
        if (!config.linked()) {
            tell("Link first: type /skycapital link.", ChatFormatting.YELLOW);
            return;
        }
        if (importing) {
            tell("Already importing your past trades.", ChatFormatting.GRAY);
            return;
        }
        List<Path> folders = LogImporter.logFolders(FabricLoader.getInstance().getGameDir());
        long before = config.trackingSince;
        Minecraft mc = Minecraft.getInstance();
        CompletableFuture.supplyAsync(() -> LogImporter.scanAll(folders, before)).whenComplete((found, err) -> mc.execute(() -> {
            if (err != null || found == null) {
                LOG.warn("SkyCapital: log scan failed", err);
                if (asked) tell("Couldn't read your logs folder.", ChatFormatting.RED);
                return;
            }
            if (found.isEmpty()) {
                config.importAsked = true;
                config.save();
                if (asked) tell("No past trades found in your logs.", ChatFormatting.GRAY);
                return;
            }
            foundPast = found;
            String since = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)
                .format(Instant.ofEpochMilli(found.get(0).at()).atZone(ZoneId.systemDefault()));
            if (mc.player == null) return;
            mc.player.sendSystemMessage(prefix().append(Component.literal(
                "Found " + found.size() + " past Bazaar and Auction House trades in your game logs"
                    + (folders.size() > 1 ? " (this profile and " + (folders.size() - 1) + " other" + (folders.size() > 2 ? "s" : "") + ")" : "")
                    + ", since " + since + ". Import them? ")
                .withStyle(ChatFormatting.WHITE)));
            mc.player.sendSystemMessage(prefix()
                .append(button("Import", "/skycapital import confirm", ChatFormatting.GREEN))
                .append(Component.literal("  "))
                .append(button("Not now", "/skycapital import skip", ChatFormatting.GRAY))
                .append(Component.literal("  Only your Bazaar and Auction House trade lines are sent. You can do this later with /skycapital import.")
                    .withStyle(ChatFormatting.DARK_GRAY)));
        }));
    }

    private int confirmImport(CommandContext<FabricClientCommandSource> ctx) {
        if (foundPast == null) {
            offerImport(true);
            return 1;
        }
        if (importing) return 1;
        importing = true;
        List<Uploader.Event> events = foundPast;
        foundPast = null;
        config.importAsked = true;
        config.save();
        tell("Importing " + events.size() + " past trades...", ChatFormatting.GRAY);
        Minecraft mc = Minecraft.getInstance();
        uploader.sendImport(events).whenComplete((added, err) -> mc.execute(() -> {
            importing = false;
            if (err != null) {
                LOG.warn("SkyCapital: import failed", err);
                tell("The import stopped partway. Run /skycapital import to finish; nothing gets counted twice.", ChatFormatting.RED);
                return;
            }
            tell("Imported " + added + " past trades. They're on skycapital.app now.", ChatFormatting.GREEN);
        }));
        return 1;
    }

    private int skipImport(CommandContext<FabricClientCommandSource> ctx) {
        foundPast = null;
        config.importAsked = true;
        config.save();
        tell("Skipped. Run /skycapital import any time to bring in your past trades.", ChatFormatting.GRAY);
        return 1;
    }

    private int toggleAlerts(CommandContext<FabricClientCommandSource> ctx) {
        config.alerts = !config.alerts;
        config.save();
        tell(config.alerts ? "Outbid alerts on." : "Outbid alerts off. /skycapital alerts turns them back on.", ChatFormatting.GRAY);
        return 1;
    }

    private int toggleSounds(CommandContext<FabricClientCommandSource> ctx) {
        config.alertSounds = !config.alertSounds;
        config.save();
        tell(config.alertSounds ? "Order sounds on." : "Order sounds off. /skycapital sounds turns them back on.", ChatFormatting.GRAY);
        return 1;
    }

    private int toggleTooltips(CommandContext<FabricClientCommandSource> ctx) {
        config.tooltips = !config.tooltips;
        config.save();
        tell(config.tooltips ? "Prices in item tooltips on." : "Prices in item tooltips off. /skycapital tooltips turns them back on.", ChatFormatting.GRAY);
        return 1;
    }

    private int toggleFlipMessages(CommandContext<FabricClientCommandSource> ctx) {
        config.flipMessages = !config.flipMessages;
        config.save();
        tell(config.flipMessages ? "\"Flip logged\" messages on." : "\"Flip logged\" messages off. /skycapital flips turns them back on.", ChatFormatting.GRAY);
        return 1;
    }

    private int toggleHud(CommandContext<FabricClientCommandSource> ctx) {
        config.hud = !config.hud;
        config.save();
        tell(config.hud ? "Session box on." : "Session box off. /skycapital hud turns it back on.", ChatFormatting.GRAY);
        return 1;
    }

    private static final String[] CORNERS = {"tl", "tr", "br", "bl"};

    /** Opens the drag screen. */
    private int moveHud(CommandContext<FabricClientCommandSource> ctx) {
        openNext = new HudEditScreen(config, hud);
        return 1;
    }

    /** Shows or hides the Bazaar or Auction House part of the session box (at least one stays on). */
    private int toggleSection(boolean bazaar) {
        if (bazaar) config.hudBazaar = !config.hudBazaar;
        else config.hudAuction = !config.hudAuction;
        if (!config.hudBazaar && !config.hudAuction) {
            if (bazaar) config.hudAuction = true;
            else config.hudBazaar = true;
        }
        config.hud = true;
        config.save();
        tell("Session box shows: " + (config.hudBazaar ? "Bazaar" : "") + (config.hudBazaar && config.hudAuction ? " + " : "") + (config.hudAuction ? "Auction House" : "") + ".", ChatFormatting.GRAY);
        return 1;
    }

    /** Snaps the box to the next corner (the old way, still handy). */
    private int cornerHud(CommandContext<FabricClientCommandSource> ctx) {
        int i = java.util.Arrays.asList(CORNERS).indexOf(config.hudCorner);
        config.hudCorner = CORNERS[(i + 1) % CORNERS.length];
        config.hudX = null;
        config.hudY = null;
        config.hud = true;
        config.save();
        tell("Session box moved to the next corner. /skycapital hud move lets you drag it anywhere.", ChatFormatting.GRAY);
        return 1;
    }

    private int resetSession(CommandContext<FabricClientCommandSource> ctx) {
        if (!onHypixel()) {
            tell("Join Hypixel first.", ChatFormatting.YELLOW);
            return 1;
        }
        hud.start();
        tell("New session started.", ChatFormatting.GRAY);
        return 1;
    }

    private int unlink(CommandContext<FabricClientCommandSource> ctx) {
        if (!config.linked()) {
            tell("This mod isn't linked.", ChatFormatting.GRAY);
            return 1;
        }
        String token = config.token;
        config.token = null;
        config.linkedTo = null;
        config.save();
        uploader.revoke(token);
        tell("Unlinked. Nothing more will be sent. New trades wait on this computer in case you link again.", ChatFormatting.GRAY);
        return 1;
    }
}
