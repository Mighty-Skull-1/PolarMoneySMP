# Changelog

Version numbers are **big.medium.small** (for example 3.4.0):

- **Small** fix or tweak: the last number goes up (3.4.0 → 3.4.1).
- **New feature**: the middle number goes up and the last goes back to 0 (3.4.1 → 3.5.0).
- **Big change** that could break things or change saved data: the first number goes up and the others go to 0 (3.5.0 → 4.0.0).

Check which version a server is running with `/smp version` (it's also shown in the console when the plugin starts, and in the jar name, e.g. `PolarMoneySMP-3.5.1.jar`).

---

## 3.14.0 (2026-12-29)

- **Capture points are contested until one team is left.** While two or more teams are in the zone the timer is frozen, even if one team has more players. It never goes down.
- The last team left in the zone takes the point, and the timer carries on from the same time. The boss bar says **CONTESTED** with the frozen time.
- Two teams arriving at a fresh point have to fight for it before anyone can start the timer.
- `capture-points.contested-until-one-team: false` brings the old "most players" rule back. Nothing else changes.

## 3.13.1 (2026-12-29)

- **Bingo: "Get a Trident" is now a water bucket clutch from build height to bedrock**, because tridents are banned. It's detected automatically: start on the highest block you can place (y 320), fall to the bedrock layers in one go, and land in water from your own bucket.
- Water that was already there, elytra, slow falling, ladders and teleports don't count.

## 3.13.0 (2026-12-28)

- **Capture points are locked for the first 5 minutes after they open.** Everyone is told where the point is and sees the countdown, but nobody can capture it yet, so a team that's already nearby has no head start.
- The boss bar shows **LOCKED** with the time left. Chat reminds everyone at 1 minute and 10 seconds, and a horn plays when it unlocks.
- Every point gets its own countdown, including the next one that opens after a capture.
- New command: `/cp timer <minutes>` changes the countdown in game, no restart needed (for example `/cp timer 3`, or `/cp timer 0` to turn it off). Same as `capture-points.unlock-seconds` in config.yml.
- **The capture timer pauses while nobody is standing on the point.** It never goes down: it carries on from the same time when someone steps back on. The boss bar says **PAUSED**. Teams have to stay and hold it now, not touch it and leave.
- The pause is switched on automatically when you update (`capture-points.pause-when-empty: true`). No other setting changes.
- The 12-minute capture timer, the zone, the speed-up and the 75 credits are the same as before.

## 3.12.0 (2026-12-28)

- **Dying to another team costs credits now.** The player who dies loses the same amount the kill is worth: S 30, A 25, B 20, C 15, D 10. The killer still gets their credits like before.
- It never goes below 0, and dying to mobs, falls, lava or a teammate costs nothing. Gladiator fights don't count either.
- In the Team Deathmatch, the extra kill money (+20 / bounty) goes to the killer only. The player who dies loses just their tier amount.
- Turn it off with `rewards.lose-credits-on-death: false` in config.yml. Saved credits, teams and kills don't change when you update.

## 3.11.1 (2026-12-27)

- **The tab list is sorted by rank now:** Owners at the top, then Admins, then Subs, then players (still grouped by team). Before, it was only sorted by team and name.
- A Sub who is filling in for someone is listed with that team.
- It updates by itself within a second when you change someone's rank or team. No settings or saved data change.

## 3.11.0 (2026-12-26)

- **New: temp subs.** When someone can't play for a day, use `/team tempsub <player away> <sub>`. The sub takes their exact spot (team, tier, credits, kills and deaths, plus captain and purse if they're the captain), and the player gets it back **by themselves** when the day ends, with everything the sub earned.
- "Today" ends at 06:00 CET the next morning, so a late night still counts. You can also give a time: `2d` (today and tomorrow), `3h`, `90m`, or `manual` (until you end it).
- `/team tempsub end <player>` brings them back early. `/team tempsub list` shows who is filling in for who.
- Works when either player is offline, and survives restarts. If the server is off when the time is up, the swap back happens when it starts. It waits for a Team Deathmatch or gladiator fight to finish.
- Players are told when they join if someone is in their spot, or who they're filling in for.
- Tab complete for subs now offers players with the Sub rank, even when they're offline.
- `/team sub` can't be used during a gladiator fight any more (it already couldn't during the Team Deathmatch).
- `/team remove` warns you first if the player is a temp sub.
- New `temp-sub` settings (`day-ends-at` and `timezone`) are added to your `config.yml` automatically. Temp subs are saved in `data.yml` under a new `temp-subs` field. No existing settings or saved data change.

## 3.10.1 (2026-12-26)

- **Fixed: a `data.yml` you put in yourself was wiped when the server restarted.** The plugin saved its own (empty) data over it as the server stopped. It now notices when the file was changed by hand and never saves over it.
- **You can upload or edit `data.yml` while the server is on.** It loads by itself in about 6 seconds, with no restart. The console and online admins are told how many teams it loaded.
- Before a changed file takes over, what the server had is copied to `backups/data-<date>-before-edit.yml`.
- A broken file, or one with no teams when the tournament has teams, is not used. The server keeps its own data and puts your version in `backups/rejected-<date>.yml`.
- If `data.yml` couldn't be read when the server started, fixing the file now loads it without a restart.
- `/smp save` says so when it didn't save.
- No settings or saved data change.

## 3.10.0 (2026-12-26)

- **New event: Gladiator.** Arena fights for credits, 1v1 up to 4v4, with `/gladiator` (or `/glad`). S tier only fights S tier, and A to D can be mixed.
- Pick the fighters yourself with `/gladiator fight <player> vs <player>`, or let the plugin pick with `/gladiator random <1v1|2v2|3v3|4v4> [s]`. Random picks give everyone a turn before anyone goes twice.
- Set the arena once with `/gladiator set a` and `/gladiator set b`.
- The winning team's captain is paid by the highest tier they beat: S 40, A 30, B 25, C 20, D 15, plus 15 for each extra player per side.
- Losing a fight never drops items. Everyone goes back to where they were, even if they logged out or the server restarted.
- New `gladiator` settings are added to your `config.yml` automatically. No existing settings or saved data change.

## 3.9.0 (2026-12-08)

- **Capture point timers only count up now.** The 12-minute timer starts when a team first has the most players in the zone, and it never drains or resets.
- **Taking over carries on the timer.** If another team gets the most players in the zone, they become the holder and the timer keeps going from where it was. Chat says who took it and how much time was left.
- **More players = faster.** Each extra teammate in the zone adds 50% speed, up to 3x. With 1 player it takes 12 minutes, 2 players 8 minutes, 3 players 6 minutes, and 5 or more 4 minutes. The boss bar shows the speed, like ⚡x2. Change it with `speed-per-extra-player` and `max-speed` in `config.yml`.
- The timer keeps running when the zone is empty or tied. Whoever holds the point when it hits 12:00 captures it.
- If it's tied at 12:00, the point goes into **OVERTIME** until one team has the most players.
- Two new settings, both off by default: `pause-when-empty` and `pause-when-contested` in `config.yml`. Set either to `true` to freeze the timer in that case.
- The old `steal-drain-speed` setting is removed from `config.yml` automatically. Nothing else in your config or saved data changes.

## 3.8.0 (2026-11-27)

- **The website sync can use your ntfy account.** Put your ntfy access token in `config.yml` under `web-sync.ntfy-token`, then run `/smp reload`. Updates then count against your account's limit (Pro: 20,000 a day) instead of the free 250 a day per server IP. Going over the free limit is what caused the "HTTP 429 (rate limited)" errors.
- The new `ntfy-token` setting is added to your server's `config.yml` automatically, empty. Nothing changes until you fill it in.
- `/smp sync` now says whether a token is set. A 429 error says when it's because no token is set, and a wrong token gives a clear message.

## 3.7.1 (2026-11-26)

- **Your data is kept safe on every update.** When a new version starts for the first time, it copies `data.yml`, `fines.yml`, `events-state.yml`, `banned-items.yml` and `config.yml` into `backups/update_<date>_from-<old>_to-<new>/` before loading anything.
- If any of those files can't be read, the plugin no longer saves over it. Saving to that file stops, and admins are warned in the console and in chat. Before this, a broken `fines.yml`, `events-state.yml`, `banned-items.yml` or `config.yml` could be wiped. While `fines.yml` is unreadable, `/fine` is paused.
- Saving `data.yml` now keeps any fields this version doesn't know about, instead of dropping them.
- New options in `config.yml` are added to your server's `config.yml` automatically, without changing the values you've already set.
- `/team create <team> <captain>` works for players who have never joined. The name is looked up from Mojang (off the main thread), and the captain is saved by UUID with their name. They show in `/team list` and on the website straight away, and are captain with the right team colour and tier when they first join. A name that doesn't exist says "Player not found".
- `/credits` now works for offline and never-joined players too. `/ffa out` no longer risks freezing the server while it looks up a name.
- New "Updating safely" section in the README with these rules.
- No existing data is changed or reset.

## 3.7.0 (2026-11-26)

- New **Sub** rank for substitute players: `/rank set <player> sub`. They get a blue `[Sub]` tag before their name in tab and chat, and show up in `/rank list` under the Owners and Admins.
- Subs get no admin powers. It's only a tag.
- Subs are not staff, so they don't appear in the website's "Run by" section.
- Remove it like any other rank with `/rank set <player> none`.

## 3.6.3 (2026-11-26)

- On startup, the plugin now fixes the old website link by itself. If the server's `config.yml` still has `website-url: https://willy-money-smp-web.vercel.app/` (that address no longer works), it is changed to `https://polar-money-smp-web.vercel.app/` and the console says so. That way `/website`, the tab list and the scoreboard show the right link.
- Only that one line is changed, and only if it is exactly the old address. Other settings and all saved data are left alone.

## 3.6.2 (2026-11-26)

- The plugin's author is now listed as **Mighty**.
- The website link now points to the new address, `polar-money-smp-web.vercel.app` (the old willy address no longer works). This is the default for new servers.
- The README and tournament guides now say Polar Money SMP and link to the renamed website repo, `PolarMoneySMPWeb`.
- Nothing else changed: the data folder is still `plugins/WillyMoneySMP`, and saved data and website signing are untouched.

## 3.6.1 (2026-11-26)

- Everything players see in game now says **Polar Money SMP** instead of Willy Money SMP: the chat prefix, titles, the scoreboard, menus, the tab list, command help and the command descriptions.
- Nothing else changed. The plugin's internal name is still WillyMoneySMP, so its data folder (`plugins/WillyMoneySMP`), `data.yml`, fines, teams and credits stay exactly where they are. The website link and website signing work the same as before.

## 3.6.0 (2026-11-26)

- The website now shows the server staff. Everyone with a `/rank` (Owner or Admin) is sent to the site with the rest of the live data, and the Season 2 page shows them in a "Run by" section.
- Changing someone's rank with `/rank set` updates the website within a few seconds. If nobody has a rank, the section is hidden.

## 3.5.1 (2026-11-26)

- The jar is now called `PolarMoneySMP-<version>.jar` (for example `PolarMoneySMP-3.5.1.jar`), to match the GitHub repo's new name.
- The GitHub download is now `PolarMoneySMP.jar`. `WillyMoneySMP.jar` is still there as the same file, so old links keep working.
- When updating a server, delete the old `WillyMoneySMP-...jar` from the plugins folder first, so you don't have two copies.
- Nothing else changed: the plugin is still called WillyMoneySMP in game, and its data folder and `data.yml` stay where they are.

## 3.5.0 (2026-11-26)

**Owner and Admin staff ranks.**

- New `/rank set <player> owner|admin|none` and `/rank list`. Only server operators and the console can use `/rank` - not Admins, and not Owners either.
- `[Owner]` or `[Admin]` shows before the player's name in the tab list and in chat.
- **Owners** can use every plugin command (except `/rank`).
- **Admins** can run events, the draft, fines, subs, teams, tiers and credits, but can't reset the tournament (`/smp reset`), reload the config (`/smp reload`), change the server address (`/smp setip`), or use the Reload and Reset buttons in the `/smp` menu.
- Ranks are saved by UUID in a new `ranks:` section in `data.yml`. They work for offline players and players who have never joined, and they're kept when the tournament is reset.
- Server operators keep full access, like before.

## 3.4.0 (2026-11-26)

**Draft players who have never joined the server.**

- `/bid nominate <name>` now works for players who are offline or have never joined. If the server doesn't know them, the plugin asks Mojang for their UUID in the background, so the server doesn't lag.
- If the name doesn't exist, admins see "Player not found".
- When a player is sold, they're added to their team and their name is saved, so they show on the website and in `/team list` and `/team info` straight away.
- When they first join, they're already on their team with the right tier and team colour, and they get a short welcome message.
- `/tier set`, `/tier remove` and `/team sub` also work for players who have never joined.
- `/team list` now shows each team's players, not just the captain.
- Player names are saved in a new `names:` section in `data.yml`. Nothing already in `data.yml` is changed or reset.
- New `/smp version` command. The jar is now named with its version (`WillyMoneySMP-3.4.0.jar`).

## 3.3-SNAPSHOT and earlier

Older versions didn't use this numbering. See the git history for what changed.
