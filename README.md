# SkyCapital.app mod

A small, read-only [Fabric](https://fabricmc.net/) mod for Minecraft 26.2, 26.3 and 26.4 that tracks your
Hypixel SkyBlock **Bazaar and Auction House flips** on [skycapital.app](https://skycapital.app).

Hypixel's API doesn't show anyone's own Bazaar orders, so the only record of your trades is
the `[Bazaar]` notices Hypixel sends to your chat. This mod reads those notices and sends
them to your SkyCapital account, where they're matched into flips (buy price, sell price,
profit after tax).

## What it does
- While you're on `*.hypixel.net`, it reads Hypixel's own system messages (never player chat,
  party, guild or DMs).
- It keeps only lines that start with `[Bazaar] ` and describe a trade: order set up, filled,
  claimed, instant buy or sell, cancelled. Progress and error notices are dropped.
- **Auction House:** it also keeps Hypixel's own auction notices about your trades ("You purchased ...",
  "BIN Auction started for ...", "[Auction] ... bought ...", "You collected ... coins ..."). When one
  of your flips sells, a chat line shows the profit after tax. `/skycapital flips` turns that line off.
- It sends those lines in small batches to `https://api.skycapital.app` with your device token.
  If you're offline, not linked yet, or the site is down, they wait in `config/skycapital/pending.json`.
- **Your Bazaar orders:** when you open your Bazaar orders screen yourself, it reads the order
  names and tooltips (item, price, how much filled) and sends them, so My orders on the site
  includes fills that happened while you were offline. It never clicks in that screen.
- **Price tooltips:** hover an item and a few SkyCapital lines show under it: insta-buy and
  insta-sell for Bazaar items, otherwise lowest BIN, fair value and sales per day, plus what you
  paid if the mod saw you buy it. When another mod (Skyblocker, Firmament) already shows Bazaar or lowest BIN
  prices on the item, those lines are left out; "Hide double prices" in the settings screen turns that off. It sends only the item's SkyBlock id and name to look up prices.
- **Session box:** a small in-game box with your Bazaar profit, per hour and flips since you joined. Changing islands, or a disconnect
  under 5 minutes, keeps the session going.
- **Outbid alerts:** a chat line and a low note when someone beats your buy order or sell offer price, and a
  high note when an order fills. `/skycapital sounds` turns the notes off.
- **Works next to other mods:** it reads each trade message as Hypixel sent it, before mods such as SkyHanni
  shorten the numbers or hide the line.
- **Past trades:** after you link, it looks in your game's `logs` folder for older Bazaar and
  Auction House trade lines and asks once whether to import them. Only those lines are sent.

## Linking
The first time you join Hypixel with the mod, one chat message offers a **Link my account** button
(the same as `/skycapital link`). The mod makes a random secret that stays on your computer, asks
SkyCapital for a link request, and opens `skycapital.app/link-mod` in your browser. Nothing is
linked until you press Approve there while signed in. To confirm which Minecraft account is asking,
the mod tells Mojang it is "joining" an id made from that secret, the same check every server does;
your login token goes only to Mojang.

## What it never does
Click, claim, relist, buy, sell, open menus, or send anything to the game server.
Automating Hypixel menus is against Hypixel's rules, and this mod doesn't do it.

## Updates
Once per launch, when you join Hypixel, the mod asks GitHub for the newest release and says so in chat if there is one. The request carries nothing about you. Turn it off in the settings screen.

## Commands
| Command | What it does |
| --- | --- |
| `/skycapital link` | Link to your account: your browser opens skycapital.app, you check the code matches the one in chat and press Approve. |
| `/skycapital link <code>` | The same with a typed code from skycapital.app (Settings), if the browser way doesn't suit you. |
| `/skycapital settings` | Opens the settings screen (also in Mod Menu: Mods, SkyCapital.app, Configure). |
| `/skycapital status` | Shows whether you're linked and how many trades are waiting. |
| `/skycapital networth` (or `nw`) | Opens your SkyCapital net worth over the game: 1D/7D/30D chart, where it sits, most valuable items, this week's Bazaar flips and rank. Esc closes it. |
| `/skycapital import` | Finds past trades in your logs and asks to import them. Safe to run again. |
| `/skycapital hud` / `hud move` / `hud corner` | Turn the session box on or off, drag it anywhere on screen, or snap it to the next corner. |
| `/skycapital hud bazaar` / `hud ah` | Show or hide the Bazaar or Auction House part of the session box. |
| `/skycapital session reset` | Start a new session in the box. |
| `/skycapital alerts` | Turn outbid alerts on or off. |
| `/skycapital sounds` | Turn the order sounds on or off. |
| `/skycapital tooltips` | Turn the prices under item tooltips on or off. |
| `/skycapital flips` | Turn the "Flip logged" chat line for Auction House flips on or off. |
| `/skycapital pause` / `resume` | Stop or restart sending. Trades are kept while paused. |
| `/skycapital unlink` | Remove the link, here and in your SkyCapital settings. |

## Install
Pick the file for your Minecraft version. The end of its name says which one it is:

| Your Minecraft | File |
| --- | --- |
| 26.4 or 26.4.1 | `skycapital-<version>+mc26.4.jar` |
| 26.3 | `skycapital-<version>+mc26.3.jar` |
| 26.2 | `skycapital-<version>+mc26.2.jar` |

It needs Fabric Loader and Fabric API for the same Minecraft version. Put the `.jar` in your
profile's `mods` folder (in the Modrinth app: your profile's ⋯ menu, then Open folder). Use only
one of the files; with the wrong one, the game stops at start and says which version it needs.

## Build
Needs JDK 25. `./gradlew build` makes one jar per Minecraft version in `build/libs`. CI builds
them on every push.

The code is shared, in `src/`. Each folder in `versions/` holds the Minecraft and Fabric versions
for one jar, and the few lines Minecraft changed (`Version.java`, `VersionScreen.java`). To add a
Minecraft version, copy the newest folder, edit its `gradle.properties`, and add it to the list in
`settings.gradle.kts`. Then try it in the real game: a changed number, such as which mouse button
is "left" in 26.3, still compiles.

The line formats are parsed on SkyCapital's server, so if Hypixel changes their wording it's
fixed there without a new mod release.

## Free
The mod is free and works the same for everyone. What SkyCapital's paid plans add is on the
website (full flip history and stats).

Not affiliated with or endorsed by Hypixel or Mojang.
