package me.moneysmp.managers;

import me.moneysmp.MoneySMP;
import me.moneysmp.models.PlayerTier;
import me.moneysmp.models.Team;
import me.moneysmp.util.PlayerNames;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.util.Vector;

import java.util.*;

/**
 * Gladiator: arena fights (1v1 up to 4v4) for credits.
 *
 * - S tier (captains) only fights S tier. A, B, C and D can be mixed in any way.
 * - A-D sides are one team each. An S 2v2 has two captains from different teams on each side.
 * - An admin picks the fighters (/gladiator fight A B vs C D) or the plugin does (/gladiator random 2v2 [s]).
 * - Fighters use their own gear. Losing never drops items: the knock-out replaces the death, and everyone
 *   goes back to where they were standing before the fight.
 * - The win is paid to the winning team's captain: by the highest tier on the losing side,
 *   plus reward-per-extra-player for every extra player per side. No kill credits are paid during a fight.
 */
public class GladiatorManager {
    public static final int MAX_SIZE = 4;
    public static final int MAX_S_SIZE = 2;   // there are only 4 captains

    private enum State { IDLE, COUNTDOWN, LIVE, ENDING }

    private static final class Fighter {
        final UUID id;
        final int side;
        final PlayerTier tier;
        final Location back;
        final List<PotionEffect> effects;
        boolean standing = true;
        boolean returned = false;

        Fighter(UUID id, int side, PlayerTier tier, Location back, Collection<PotionEffect> effects) {
            this.id = id; this.side = side; this.tier = tier; this.back = back; this.effects = new ArrayList<>(effects);
        }
    }

    private final JavaPlugin plugin;
    private final TeamManager teamManager;
    private final CreditManager creditManager;
    private final TierManager tierManager;

    private State state = State.IDLE;
    private final Map<UUID, Fighter> fighters = new LinkedHashMap<>();
    private final Location[] spots = new Location[2];
    private int secondsLeft = 0;
    private int tickTask = -1;
    private int endTask = -1;
    private BossBar bar;

    /** Fighters who logged out (or were still on the death screen): sent back when they return. */
    private final Map<UUID, Location> pendingReturn = new HashMap<>();
    /** Just back from the arena: can't be hurt until this time (or until they hit someone). */
    private final Map<UUID, Long> protectedUntil = new HashMap<>();
    /** How many fights each player has had, so random picks give everyone a turn first. */
    private final Map<UUID, Integer> fought = new HashMap<>();

    public GladiatorManager(JavaPlugin plugin, TeamManager teamManager, CreditManager creditManager, TierManager tierManager) {
        this.plugin = plugin;
        this.teamManager = teamManager;
        this.creditManager = creditManager;
        this.tierManager = tierManager;
    }

    // ---------------------------------------------------------------- settings
    private int cfg(String key, int def) { return plugin.getConfig().getInt("gladiator." + key, def); }

    /** Credits for beating a side: by its highest tier, plus extra for bigger fights. */
    public int rewardFor(PlayerTier highestBeaten, int size) {
        int base = switch (highestBeaten) {
            case CAPTAIN -> cfg("reward-s", 40);
            case A -> cfg("reward-a", 30);
            case B -> cfg("reward-b", 25);
            case C -> cfg("reward-c", 20);
            default -> cfg("reward-d", 15);
        };
        return base + cfg("reward-per-extra-player", 15) * Math.max(0, size - 1);
    }

    // ---------------------------------------------------------------- arena spots
    public void setSpot(String which, Location l) {
        String key = "gladiator.arena." + which;
        plugin.getConfig().set(key + ".world", l.getWorld().getName());
        plugin.getConfig().set(key + ".x", l.getX());
        plugin.getConfig().set(key + ".y", l.getY());
        plugin.getConfig().set(key + ".z", l.getZ());
        plugin.getConfig().set(key + ".yaw", (double) l.getYaw());
        plugin.getConfig().set(key + ".pitch", (double) l.getPitch());
        plugin.saveConfig();
    }

    private Location spot(String which) {
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("gladiator.arena." + which);
        if (s == null || s.getString("world") == null) return null;
        World w = Bukkit.getWorld(s.getString("world"));
        if (w == null) return null;
        return new Location(w, s.getDouble("x"), s.getDouble("y"), s.getDouble("z"), (float) s.getDouble("yaw"), (float) s.getDouble("pitch"));
    }

    // ---------------------------------------------------------------- who is who
    public PlayerTier tierOf(UUID id) {
        Team t = teamManager.getTeamByPlayer(id);
        if (t != null && t.isCaptain(id)) return PlayerTier.CAPTAIN;
        return tierManager.getTier(id);
    }

    /** Why this player can't fight right now, or null if they can. */
    private String problem(Player p) {
        UUID id = p.getUniqueId();
        if (teamManager.getTeamByPlayer(id) == null) return p.getName() + " isn't on a team.";
        if (tierOf(id) == PlayerTier.NONE) return p.getName() + " has no tier. Set one with /tier set.";
        if (plugin instanceof MoneySMP smp && smp.getEliminationManager() != null && smp.getEliminationManager().isEliminated(id))
            return p.getName() + " is eliminated.";
        if (p.isDead()) return p.getName() + " is on the death screen.";
        if (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE)
            return p.getName() + " is in " + p.getGameMode().name().toLowerCase(Locale.ROOT) + " mode. They need to be in survival.";
        return null;
    }

    /** Checks the match-up against the rules. Returns null if it's fine, otherwise the reason it isn't. */
    public String check(List<Player> a, List<Player> b) {
        if (a.isEmpty() || b.isEmpty()) return "Both sides need at least one player.";
        if (a.size() != b.size()) return "Both sides need the same number of players (" + a.size() + " vs " + b.size() + ").";
        if (a.size() > MAX_SIZE) return "The biggest fight is " + MAX_SIZE + "v" + MAX_SIZE + ".";
        List<Player> all = new ArrayList<>(a);
        all.addAll(b);
        Set<UUID> seen = new HashSet<>();
        int s = 0;
        for (Player p : all) {
            if (!seen.add(p.getUniqueId())) return p.getName() + " is in the fight twice.";
            String bad = problem(p);
            if (bad != null) return bad;
            if (tierOf(p.getUniqueId()) == PlayerTier.CAPTAIN) s++;
        }
        if (s > 0 && s < all.size()) return "S tier can only fight S tier. Use only captains, or only A to D players.";
        if (s > 0) {
            if (a.size() > MAX_S_SIZE) return "The biggest S tier fight is " + MAX_S_SIZE + "v" + MAX_S_SIZE + ".";
            return null;
        }
        for (List<Player> side : List.of(a, b)) {
            Team first = teamManager.getTeamByPlayer(side.get(0).getUniqueId());
            for (Player p : side)
                if (teamManager.getTeamByPlayer(p.getUniqueId()) != first)
                    return "Everyone on the same side has to be on the same team (" + p.getName() + " isn't on " + first.getName() + ").";
        }
        if (teamManager.getTeamByPlayer(a.get(0).getUniqueId()) == teamManager.getTeamByPlayer(b.get(0).getUniqueId()))
            return "The two sides have to be from different teams.";
        return null;
    }

    // ---------------------------------------------------------------- starting
    public boolean isRunning() { return state != State.IDLE; }

    /** Picks the fighters at random; players with the fewest fights so far go first. */
    public String startRandom(int size, boolean sTier) {
        if (isRunning()) return "A gladiator fight is already running.";
        if (sTier && size > MAX_S_SIZE) return "The biggest S tier fight is " + MAX_S_SIZE + "v" + MAX_S_SIZE + ".";
        Map<Team, List<Player>> pool = new HashMap<>();
        List<Player> captains = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (problem(p) != null) continue;
            if (tierOf(p.getUniqueId()) == PlayerTier.CAPTAIN) captains.add(p);
            else pool.computeIfAbsent(teamManager.getTeamByPlayer(p.getUniqueId()), t -> new ArrayList<>()).add(p);
        }
        if (sTier) {
            if (captains.size() < size * 2)
                return "An S tier " + size + "v" + size + " needs " + size * 2 + " captains online in survival. There are " + captains.size() + ".";
            List<Player> pick = new ArrayList<>(leastFought(captains).subList(0, size * 2));
            Collections.shuffle(pick);
            return start(pick.subList(0, size), pick.subList(size, size * 2));
        }
        List<List<Player>> sides = new ArrayList<>();
        for (List<Player> l : pool.values()) if (l.size() >= size) sides.add(leastFought(l).subList(0, size));
        if (sides.size() < 2)
            return "A " + size + "v" + size + " needs 2 teams with at least " + size + " A to D player" + (size == 1 ? "" : "s") + " online in survival.";
        Collections.shuffle(sides);
        // Fewest fights first; if that's level, the team that has had fewer turns overall.
        sides.sort(Comparator.<List<Player>>comparingInt(this::totalFought)
                .thenComparingInt(side -> totalFought(pool.get(teamManager.getTeamByPlayer(side.get(0).getUniqueId())))));
        return start(sides.get(0), sides.get(1));
    }

    private List<Player> leastFought(List<Player> in) {
        List<Player> out = new ArrayList<>(in);
        Collections.shuffle(out);
        out.sort(Comparator.comparingInt(p -> fought.getOrDefault(p.getUniqueId(), 0)));
        return out;
    }

    private int totalFought(List<Player> side) {
        int n = 0;
        for (Player p : side) n += fought.getOrDefault(p.getUniqueId(), 0);
        return n;
    }

    /** Starts the fight. Returns null on success, otherwise the reason it couldn't start. */
    public String start(List<Player> a, List<Player> b) {
        if (isRunning()) return "A gladiator fight is already running.";
        if (plugin instanceof MoneySMP smp && smp.getFfaManager() != null && smp.getFfaManager().isActive())
            return "The Team Deathmatch is running. Wait until it's over.";
        String bad = check(a, b);
        if (bad != null) return bad;
        spots[0] = spot("a");
        spots[1] = spot("b");
        if (spots[0] == null || spots[1] == null)
            return "The arena isn't set yet. Stand on each side of it and use /gladiator set a and /gladiator set b.";
        if (!spots[0].getWorld().equals(spots[1].getWorld())) return "Both arena spots have to be in the same world.";

        fighters.clear();
        for (int side = 0; side < 2; side++)
            for (Player p : side == 0 ? a : b)
                fighters.put(p.getUniqueId(), new Fighter(p.getUniqueId(), side, tierOf(p.getUniqueId()), p.getLocation().clone(), p.getActivePotionEffects()));
        state = State.COUNTDOWN;
        for (Fighter f : fighters.values()) {
            Player p = Bukkit.getPlayer(f.id);
            if (p == null || !move(p, spots[f.side])) {
                String who = PlayerNames.getOrShort(f.id);
                for (Fighter x : fighters.values()) bringBack(x);
                reset();
                return who + " couldn't be teleported to the arena, so the fight was called off.";
            }
            refresh(p);
        }
        for (Fighter f : fighters.values()) fought.merge(f.id, 1, Integer::sum);

        int size = a.size();
        Bukkit.broadcastMessage("§6§l[GLADIATOR] §e" + size + "v" + size + "! " + names(0) + " §7vs " + names(1));
        Bukkit.broadcastMessage("§7 - Watch it at §e" + spots[0].getBlockX() + ", " + spots[0].getBlockY() + ", " + spots[0].getBlockZ()
                + "§7. Only the fighters can hit each other.");
        Bukkit.broadcastMessage("§7 - Win: " + label(0) + " §a+" + reward(0) + " §7| " + label(1) + " §a+" + reward(1) + " credits");
        for (Fighter f : fighters.values()) {
            Player p = Bukkit.getPlayer(f.id);
            if (p != null) p.sendMessage("§6[Gladiator] §eYou keep all your items if you lose. You'll go back to where you were afterwards.");
        }
        bar = Bukkit.createBossBar("", BarColor.YELLOW, BarStyle.SOLID);
        secondsLeft = Math.max(3, cfg("countdown-seconds", 10));
        updateBar();
        tickTask = Bukkit.getScheduler().scheduleSyncRepeatingTask(plugin, this::tick, 20L, 20L);
        return null;
    }

    // ---------------------------------------------------------------- every second
    private void tick() {
        if (state == State.COUNTDOWN) {
            secondsLeft--;
            if (secondsLeft <= 0) {
                state = State.LIVE;
                secondsLeft = Math.max(1, cfg("max-minutes", 5)) * 60;
                for (Player p : Bukkit.getOnlinePlayers()) {
                    p.sendTitle("§c§lFIGHT!", label(0) + " §7vs " + label(1), 0, 30, 10);
                    p.playSound(p.getLocation(), Sound.EVENT_RAID_HORN, 1f, 1.2f);
                }
            } else if (secondsLeft <= 5) {
                for (Fighter f : fighters.values()) {
                    Player p = Bukkit.getPlayer(f.id);
                    if (p == null) continue;
                    p.sendTitle("§6§l" + secondsLeft, "§eGet ready!", 0, 25, 0);
                    p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1f);
                }
            }
            updateBar();
        } else if (state == State.LIVE) {
            secondsLeft--;
            keepInside();
            if (secondsLeft <= 0) { timeUp(); return; }
            if (secondsLeft == 60) Bukkit.broadcastMessage("§6[Gladiator] §e1 minute left!");
            updateBar();
        }
    }

    /** Anyone who leaves the arena (pearls, portals, running off) is put back on their side. */
    private void keepInside() {
        double midX = (spots[0].getX() + spots[1].getX()) / 2, midZ = (spots[0].getZ() + spots[1].getZ()) / 2;
        double half = Math.hypot(spots[0].getX() - spots[1].getX(), spots[0].getZ() - spots[1].getZ()) / 2;
        double max = Math.max(cfg("arena-radius", 40), half + 10);
        for (Fighter f : fighters.values()) {
            Player p = Bukkit.getPlayer(f.id);
            if (!f.standing || p == null || p.isDead()) continue;
            Location l = p.getLocation();
            boolean out = !spots[0].getWorld().equals(l.getWorld()) || Math.hypot(l.getX() - midX, l.getZ() - midZ) > max;
            if (!out) continue;
            move(p, spots[f.side]);
            p.sendMessage("§c[Gladiator] Stay in the arena!");
        }
    }

    /** Time's up: most fighters standing wins, then most health. Exactly equal is a draw. */
    private void timeUp() {
        int s0 = standing(0), s1 = standing(1);
        int winner = s0 > s1 ? 0 : s1 > s0 ? 1 : -1;
        if (winner == -1) {
            double diff = health(0) - health(1);
            if (Math.abs(diff) >= 0.5) winner = diff > 0 ? 0 : 1;
        }
        Bukkit.broadcastMessage("§6[Gladiator] §eTime's up!");
        finish(winner);
    }

    private double health(int side) {
        double h = 0;
        for (Fighter f : fighters.values()) {
            Player p = Bukkit.getPlayer(f.id);
            if (f.side == side && f.standing && p != null) h += p.getHealth();
        }
        return h;
    }

    // ---------------------------------------------------------------- knock-outs and results
    /** A fighter is out: beaten, logged out, or taken out by an admin. */
    public void knockOut(UUID id, String how) {
        Fighter f = fighters.get(id);
        if (f == null || !f.standing || (state != State.COUNTDOWN && state != State.LIVE)) return;
        f.standing = false;
        Bukkit.broadcastMessage("§6[Gladiator] " + colour(id) + PlayerNames.getOrShort(id) + " §7is out!" + (how == null ? "" : " §8(" + how + ")"));
        Bukkit.getScheduler().runTaskLater(plugin, () -> bringBack(f), 1L);
        if (standing(f.side) == 0) finish(1 - f.side);
        else updateBar();
    }

    /** Pays the winning side (-1 = draw, nobody is paid) and sends everyone home a few seconds later. */
    private void finish(int winner) {
        if (state != State.COUNTDOWN && state != State.LIVE) return;
        state = State.ENDING;
        cancelTick();
        if (bar != null) { bar.removeAll(); bar = null; }
        if (winner < 0) {
            Bukkit.broadcastMessage("§6§l[GLADIATOR] §eIt's a draw! No credits were paid.");
        } else {
            int reward = reward(winner);
            Set<Team> paid = new LinkedHashSet<>();
            for (Fighter f : fighters.values()) {
                Team t = f.side == winner ? teamManager.getTeamByPlayer(f.id) : null;
                if (t != null) paid.add(t);
            }
            List<String> lines = new ArrayList<>();
            for (Team t : paid) {
                creditManager.addGameCredits(t.getCaptain(), reward);
                lines.add(t.getColorCode() + t.getName() + " §a+" + reward);
            }
            Bukkit.broadcastMessage("§6§l[GLADIATOR] " + names(winner) + " §ewon the fight! " + String.join("§7, ", lines) + " credits");
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.sendTitle(label(winner) + " §6§lWINS!", "§eGladiator §a+" + reward + " credits", 5, 60, 15);
                p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
            }
            if (plugin instanceof MoneySMP smp) {
                if (smp.getDataManager() != null) smp.getDataManager().saveData();
                if (smp.getWebServerManager() != null) smp.getWebServerManager().requestPush();
            }
        }
        endTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (Fighter f : fighters.values()) bringBack(f);
            reset();
        }, 80L).getTaskId();
    }

    /** Calls the fight off (nobody is paid) and sends everyone back straight away. */
    public boolean stop(boolean announce) {
        if (!isRunning()) return false;
        boolean unfinished = state != State.ENDING;
        for (Fighter f : fighters.values()) bringBack(f);
        reset();
        if (announce && unfinished) Bukkit.broadcastMessage("§6§l[GLADIATOR] §cThe fight was called off. No credits were paid.");
        return true;
    }

    /** Full tournament reset. */
    public void clearAll() {
        stop(false);
        pendingReturn.clear();
        protectedUntil.clear();
        fought.clear();
    }

    private void cancelTick() {
        if (tickTask != -1) { Bukkit.getScheduler().cancelTask(tickTask); tickTask = -1; }
    }

    private void reset() {
        cancelTick();
        if (endTask != -1) { Bukkit.getScheduler().cancelTask(endTask); endTask = -1; }
        if (bar != null) { bar.removeAll(); bar = null; }
        fighters.clear();
        state = State.IDLE;
    }

    // ---------------------------------------------------------------- moving players
    private static boolean move(Player p, Location to) {
        p.closeInventory();
        p.leaveVehicle();
        p.eject();
        if (p.isSleeping()) p.wakeup(false);
        p.setGliding(false);
        p.setVelocity(new Vector(0, 0, 0));
        p.setFallDistance(0f);
        return p.teleport(to);
    }

    /** Full health and food, no fire and no potion effects, so every fight starts even. */
    private static void refresh(Player p) {
        for (PotionEffect e : new ArrayList<>(p.getActivePotionEffects())) p.removePotionEffect(e.getType());
        AttributeInstance max = MoneySMP.maxHealthAttribute(p);
        p.setHealth(max != null ? max.getValue() : 20.0);
        p.setFoodLevel(20);
        p.setSaturation(10f);
        p.setFireTicks(0);
        p.setFallDistance(0f);
    }

    private void bringBack(Fighter f) {
        if (f.returned) return;
        f.returned = true;
        Player p = Bukkit.getPlayer(f.id);
        if (p == null || p.isDead()) { pendingReturn.put(f.id, f.back); return; }
        sendHome(p, f.back);
        for (PotionEffect e : f.effects) p.addPotionEffect(e);
    }

    private void sendHome(Player p, Location back) {
        if (!move(p, back)) { pendingReturn.put(p.getUniqueId(), back); return; }
        refresh(p);
        int secs = Math.max(0, cfg("return-protection-seconds", 5));
        if (secs > 0) protectedUntil.put(p.getUniqueId(), System.currentTimeMillis() + secs * 1000L);
        p.sendMessage("§6[Gladiator] §eYou're back where you were" + (secs > 0 ? ", and safe for " + secs + " seconds." : "."));
    }

    /** Joined or respawned: send them back if they left in the middle of a fight. */
    public void handleReturn(Player p) {
        if (!pendingReturn.containsKey(p.getUniqueId())) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline() || p.isDead()) return;
            Location back = pendingReturn.remove(p.getUniqueId());
            if (back != null && back.getWorld() != null) sendHome(p, back);
        }, 2L);
    }

    // ---------------------------------------------------------------- questions from the listeners
    private Fighter inArena(UUID id) {
        Fighter f = fighters.get(id);
        return f == null || f.returned ? null : f;
    }

    public boolean isStanding(UUID id) {
        Fighter f = fighters.get(id);
        return f != null && f.standing && (state == State.COUNTDOWN || state == State.LIVE);
    }

    /** During the countdown fighters can look around but not walk or throw anything. */
    public boolean isFrozen(UUID id) { return state == State.COUNTDOWN && isStanding(id); }

    /** TRUE = a fair gladiator hit, FALSE = block it, null = nothing to do with a fight (normal rules). */
    public Boolean hitAllowed(UUID attacker, UUID victim) {
        Fighter a = inArena(attacker), v = inArena(victim);
        if (a == null && v == null) {
            protectedUntil.remove(attacker);   // hitting someone ends your own protection
            return null;
        }
        return a != null && v != null && state == State.LIVE && a.standing && v.standing && a.side != v.side;
    }

    /** No damage before the start, after the end, after being knocked out, or just after coming back. */
    public boolean isSafe(UUID id) {
        if (inArena(id) != null) return state != State.LIVE || !fighters.get(id).standing;
        Long until = protectedUntil.get(id);
        if (until == null) return false;
        if (System.currentTimeMillis() < until) return true;
        protectedUntil.remove(id);
        return false;
    }

    // ---------------------------------------------------------------- text
    private int standing(int side) {
        int n = 0;
        for (Fighter f : fighters.values()) if (f.side == side && f.standing) n++;
        return n;
    }

    /** What this side gets for winning. */
    private int reward(int side) {
        PlayerTier top = PlayerTier.D;
        int size = 0;
        for (Fighter f : fighters.values()) {
            if (f.side == side) continue;
            size++;
            if (f.tier.ordinal() < top.ordinal()) top = f.tier;   // CAPTAIN, A, B, C, D
        }
        return rewardFor(top, size);
    }

    private String colour(UUID id) {
        Team t = teamManager.getTeamByPlayer(id);
        return t == null ? "§f" : t.getColorCode();
    }

    private String names(int side) {
        List<String> out = new ArrayList<>();
        for (Fighter f : fighters.values()) if (f.side == side) out.add(colour(f.id) + PlayerNames.getOrShort(f.id));
        return String.join("§7, ", out);
    }

    /** The fighters' names for 1v1s and S tier fights, the team name for squads. */
    private String label(int side) {
        Fighter first = null;
        int n = 0;
        for (Fighter f : fighters.values()) if (f.side == side) { if (first == null) first = f; n++; }
        if (first == null) return "?";
        Team t = teamManager.getTeamByPlayer(first.id);
        return n == 1 || first.tier == PlayerTier.CAPTAIN || t == null ? names(side) : t.getColorCode() + t.getName();
    }

    private static String fmt(int secs) { return secs / 60 + ":" + String.format("%02d", secs % 60); }

    private void updateBar() {
        if (bar == null) return;
        double full = state == State.COUNTDOWN ? Math.max(3, cfg("countdown-seconds", 10)) : Math.max(1, cfg("max-minutes", 5)) * 60;
        bar.setTitle("§6⚔ " + label(0) + " §f" + standing(0) + " §7vs §f" + standing(1) + " " + label(1) + " §8| "
                + (state == State.COUNTDOWN ? "§eStarts in " + secondsLeft : "§f" + fmt(secondsLeft)));
        bar.setProgress(Math.max(0, Math.min(1, secondsLeft / full)));
        for (Player p : Bukkit.getOnlinePlayers()) if (!bar.getPlayers().contains(p)) bar.addPlayer(p);
    }

    public void sendStatus(CommandSender s) {
        boolean set = spot("a") != null && spot("b") != null;
        s.sendMessage("§6§l[Gladiator] §7Arena: " + (set ? "§aready" : "§cnot set (/gladiator set a, /gladiator set b)"));
        if (!isRunning()) { s.sendMessage("§7No fight is running."); return; }
        s.sendMessage("  " + names(0) + " §7vs " + names(1));
        s.sendMessage("  §7Still standing: §f" + standing(0) + " §7vs §f" + standing(1)
                + (state == State.LIVE ? " §7with §e" + fmt(secondsLeft) + " §7left" : state == State.COUNTDOWN ? " §7(starting)" : " §7(finished)"));
    }

    // ---------------------------------------------------------------- reload / restart
    /** Remembers who still has to be sent back, and who has already had a turn. Call stop() first. */
    public void saveState(ConfigurationSection out) {
        for (Map.Entry<UUID, Location> e : pendingReturn.entrySet()) {
            Location l = e.getValue();
            if (l.getWorld() == null) continue;
            String k = "return." + e.getKey();
            out.set(k + ".world", l.getWorld().getName());
            out.set(k + ".x", l.getX());
            out.set(k + ".y", l.getY());
            out.set(k + ".z", l.getZ());
            out.set(k + ".yaw", (double) l.getYaw());
            out.set(k + ".pitch", (double) l.getPitch());
        }
        for (Map.Entry<UUID, Integer> e : fought.entrySet()) out.set("fought." + e.getKey(), e.getValue());
    }

    public void loadState(ConfigurationSection in) {
        if (in == null) return;
        ConfigurationSection r = in.getConfigurationSection("return");
        if (r != null) for (String key : r.getKeys(false)) {
            World w = Bukkit.getWorld(r.getString(key + ".world", ""));
            if (w == null) continue;
            pendingReturn.put(UUID.fromString(key), new Location(w, r.getDouble(key + ".x"), r.getDouble(key + ".y"), r.getDouble(key + ".z"),
                    (float) r.getDouble(key + ".yaw"), (float) r.getDouble(key + ".pitch")));
        }
        ConfigurationSection n = in.getConfigurationSection("fought");
        if (n != null) for (String key : n.getKeys(false)) fought.put(UUID.fromString(key), n.getInt(key));
    }
}
