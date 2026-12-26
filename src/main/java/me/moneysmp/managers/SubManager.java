package me.moneysmp.managers;

import me.moneysmp.MoneySMP;
import me.moneysmp.models.PlayerTier;
import me.moneysmp.models.Team;
import me.moneysmp.util.PlayerNames;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Subs: one player takes another player's exact spot (team, tier, credits, kills, deaths, captain role and purse).
 *
 *  - /team sub     swaps for good.
 *  - /team tempsub swaps for a while (the rest of the day by default), then the first player gets the spot back
 *    by themselves, with everything the sub earned. Saved in data.yml under "temp-subs", so it survives restarts:
 *    if the server is off when the time is up, the swap back happens on the next start.
 */
public class SubManager {
    /** {@code endsAt} is in milliseconds; 0 = until an admin ends it. */
    public record TempSub(UUID original, UUID sub, long endsAt) {}

    /** What moved in a swap, for the messages. {@code replacedCredits} is -1 if the new player had none of their own. */
    public record Swap(Team team, boolean captain, PlayerTier tier, int game, int draft, int kills, int deaths, int replacedCredits) {}

    private static final Pattern DURATION = Pattern.compile("^(\\d{1,3})(m|min|mins|h|hr|hrs|hour|hours|d|day|days)$");

    private final JavaPlugin plugin;
    private final TeamManager teamManager;
    private final CreditManager creditManager;
    private final TierManager tierManager;
    private final EliminationManager eliminationManager;
    private final StatsManager statsManager;
    /** original player -> their temp sub */
    private final Map<UUID, TempSub> temp = new LinkedHashMap<>();

    public SubManager(JavaPlugin plugin, TeamManager teamManager, CreditManager creditManager, TierManager tierManager,
                      EliminationManager eliminationManager, StatsManager statsManager) {
        this.plugin = plugin;
        this.teamManager = teamManager;
        this.creditManager = creditManager;
        this.tierManager = tierManager;
        this.eliminationManager = eliminationManager;
        this.statsManager = statsManager;
    }

    // ------------------------------------------------------------------ swapping

    /** Why nobody can be swapped right now, or null. */
    public String busyReason() {
        if (!(plugin instanceof MoneySMP smp)) return null;
        if (smp.getFfaManager() != null && smp.getFfaManager().isActive()) return "the Team Deathmatch is running";
        if (smp.getGladiatorManager() != null && smp.getGladiatorManager().isRunning()) return "a gladiator fight is running";
        return null;
    }

    /**
     * Moves everything from {@code oldId} to {@code newId}. The caller has checked that the old player is on a team and
     * the new one isn't. Team totals don't change. If the old player was a temp sub, the new one takes over that role
     * (or the temp sub is over, if the new player is the one who was away).
     */
    public Swap swap(UUID oldId, UUID newId) {
        Team team = teamManager.getTeamByPlayer(oldId);
        boolean captain = team.isCaptain(oldId);
        PlayerTier tier = tierManager.getTier(oldId);
        int game = creditManager.getGameCredits(oldId);
        int draft = creditManager.getDraftCredits(oldId);
        int replaced = creditManager.hasGameCreditsEntry(newId) ? creditManager.getGameCredits(newId) : -1;
        boolean eliminated = eliminationManager != null && eliminationManager.isEliminated(oldId);
        int kills = statsManager == null ? 0 : statsManager.getKills(oldId);
        int deaths = statsManager == null ? 0 : statsManager.getDeaths(oldId);

        // Put the new player in.
        teamManager.addPlayerToTeam(team, newId);
        if (captain) team.setCaptain(newId);
        tierManager.setTier(newId, tier);
        creditManager.setGameCredits(newId, game);
        if (captain) creditManager.setDraftCredits(newId, draft);
        if (statsManager != null) {
            statsManager.clearPlayer(newId);
            if (kills > 0) statsManager.setKills(newId, kills);
            if (deaths > 0) statsManager.setDeaths(newId, deaths);
        }
        if (eliminationManager != null) eliminationManager.setEliminated(newId, eliminated);

        // Take the old player out completely.
        teamManager.removePlayerFromTeam(oldId);
        tierManager.removeTier(oldId);
        creditManager.clearPlayer(oldId);
        if (statsManager != null) statsManager.clearPlayer(oldId);
        if (eliminationManager != null) eliminationManager.setEliminated(oldId, false);

        TempSub rec = bySub(oldId);
        if (rec != null) {
            if (rec.original().equals(newId)) temp.remove(rec.original());
            else temp.put(rec.original(), new TempSub(rec.original(), newId, rec.endsAt()));
        }
        return new Swap(team, captain, tier, game, draft, kills, deaths, replaced);
    }

    // ------------------------------------------------------------------ temp subs

    public List<TempSub> all() { return new ArrayList<>(temp.values()); }
    public TempSub byOriginal(UUID id) { return temp.get(id); }
    public TempSub bySub(UUID id) {
        for (TempSub t : temp.values()) if (t.sub().equals(id)) return t;
        return null;
    }
    public void clear() { temp.clear(); }

    /** Swaps the sub in and remembers who to bring back. If {@code outId} is a temp sub already, this replaces them. */
    public Swap start(UUID outId, UUID inId, long endsAt) {
        TempSub existing = bySub(outId);
        UUID original = existing != null ? existing.original() : outId;
        Swap swap = swap(outId, inId);
        if (!original.equals(inId)) temp.put(original, new TempSub(original, inId, endsAt));
        return swap;
    }

    /** Gives the spot back. Returns null if it worked, or why it couldn't. A temp sub that can't work any more is dropped. */
    public String end(TempSub rec) {
        String back = PlayerNames.getOrShort(rec.original()), sub = PlayerNames.getOrShort(rec.sub());
        Team team = teamManager.getTeamByPlayer(rec.sub());
        Team other = teamManager.getTeamByPlayer(rec.original());
        if (team == null || other != null) {
            temp.remove(rec.original());
            return team == null ? sub + " isn't on a team any more, so " + back + " can't take the spot back. Add them with /team sub."
                    : back + " is already on " + other.getName() + ", so " + sub + " keeps the spot.";
        }
        swap(rec.sub(), rec.original());
        Bukkit.broadcastMessage("§6§l[SUB] " + team.getColorCode() + back + " §eis back on " + team.getColorCode() + team.getName()
                + "§e! Thanks to " + team.getColorCode() + sub + " §efor filling in.");
        Player p = Bukkit.getPlayer(rec.sub());
        if (p != null) p.sendMessage("§eYour temp sub for " + back + " is over. Thanks for filling in!");
        Player o = Bukkit.getPlayer(rec.original());
        if (o != null) o.sendMessage("§aYou're back on " + team.getColorCode() + team.getName() + "§a, with everything " + sub + " earned.");
        saveAndRefresh();
        return null;
    }

    /** Runs every few seconds: brings players back when their temp sub is over (waits for a fight to finish first). */
    public void tick() {
        long now = System.currentTimeMillis();
        for (TempSub rec : all()) {
            if (rec.endsAt() <= 0 || rec.endsAt() > now) continue;
            if (busyReason() != null) return;
            String problem = end(rec);
            if (problem != null) {
                saveAndRefresh();
                plugin.getLogger().warning("Temp sub over: " + problem);
                for (Player p : Bukkit.getOnlinePlayers()) if (p.hasPermission("moneysmp.admin")) p.sendMessage("§e[SUB] " + problem);
            }
        }
    }

    /** Forgets temp subs whose sub has no team any more (after /team remove or /team disband). */
    public void prune() {
        temp.values().removeIf(t -> teamManager.getTeamByPlayer(t.sub()) == null);
    }

    private void saveAndRefresh() {
        if (!(plugin instanceof MoneySMP smp)) return;
        if (smp.getDataManager() != null) smp.getDataManager().saveData();
        if (smp.getDisplayManager() != null) smp.getDisplayManager().updateAllDisplays();
        if (smp.getWebServerManager() != null) smp.getWebServerManager().requestPush();
    }

    // ------------------------------------------------------------------ time

    private ZoneId zone() {
        try { return ZoneId.of(plugin.getConfig().getString("temp-sub.timezone", "Europe/Paris")); }
        catch (Exception e) { return ZoneId.of("Europe/Paris"); }
    }

    private LocalTime dayEnd() {
        try { return LocalTime.parse(plugin.getConfig().getString("temp-sub.day-ends-at", "06:00")); }
        catch (Exception e) { return LocalTime.of(6, 0); }
    }

    /**
     * "today" (or "1d") = until the event day ends (06:00 the next morning, so a late night still counts), "2d" = today and
     * tomorrow, "3h" / "90m" = that long from now, "manual" = until an admin ends it (0). Returns -1 if it makes no sense.
     */
    public long parseEnd(String input, long nowMillis) {
        String s = input == null ? "today" : input.toLowerCase(Locale.ROOT);
        if (s.equals("manual") || s.equals("forever")) return 0;
        if (s.equals("today") || s.equals("day")) s = "1d";
        Matcher m = DURATION.matcher(s);
        if (!m.matches()) return -1;
        int n = Integer.parseInt(m.group(1));
        if (n < 1) return -1;
        switch (m.group(2).charAt(0)) {
            case 'm': return nowMillis + n * 60_000L;
            case 'h': return nowMillis + n * 3_600_000L;
            default:
                ZonedDateTime now = java.time.Instant.ofEpochMilli(nowMillis).atZone(zone());
                ZonedDateTime end = now.with(dayEnd());
                if (!end.isAfter(now)) end = end.plusDays(1);
                return end.plusDays(n - 1L).toInstant().toEpochMilli();
        }
    }

    /** "Tue 29 Dec, 06:00 CET (in 7h 20m)" or "until an admin ends it". */
    public String describeEnd(long endsAt, long nowMillis) {
        if (endsAt <= 0) return "until an admin ends it";
        String when = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm z", Locale.ENGLISH).format(java.time.Instant.ofEpochMilli(endsAt).atZone(zone()));
        Duration left = Duration.ofMillis(Math.max(0, endsAt - nowMillis)).plusSeconds(30);
        long h = left.toHours();
        return "until " + when + " (in " + (h >= 48 ? h / 24 + " days" : h > 0 ? h + "h " + left.toMinutesPart() + "m" : left.toMinutes() + "m") + ")";
    }

    // ------------------------------------------------------------------ saving

    public void saveTo(ConfigurationSection root) {
        for (TempSub t : temp.values()) {
            root.set("temp-subs." + t.original() + ".sub", t.sub().toString());
            root.set("temp-subs." + t.original() + ".ends-at", t.endsAt());
        }
    }

    public void loadFrom(ConfigurationSection root) {
        temp.clear();
        ConfigurationSection sec = root.getConfigurationSection("temp-subs");
        if (sec == null) return;
        for (String key : sec.getKeys(false)) {
            try {
                UUID original = UUID.fromString(key);
                temp.put(original, new TempSub(original, UUID.fromString(String.valueOf(sec.getString(key + ".sub"))), sec.getLong(key + ".ends-at", 0)));
            } catch (IllegalArgumentException ignored) {}
        }
    }
}
