package me.moneysmp.managers;

import me.moneysmp.models.PlayerTier;
import me.moneysmp.models.SMPPhase;
import me.moneysmp.models.Team;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class DataManager {
    private final JavaPlugin plugin;
    private final TeamManager teamManager;
    private final CreditManager creditManager;
    private final TierManager tierManager;
    private final PhaseManager phaseManager;
    private final EliminationManager eliminationManager;
    private final StatsManager statsManager;
    private final RankManager rankManager;

    private final File dataFile;
    private FileConfiguration dataConfig;
    private final SubManager subManager;

    /** data.yml existed but couldn't be read: we NEVER save over it (that would wipe the tournament). */
    private boolean loadFailed = false;
    /** data.yml had teams when loaded: an empty save after that is refused unless it's a full reset. */
    private boolean hadTeamsOnLoad = false;
    private boolean resetInProgress = false;

    // --- Noticing when somebody changes data.yml themselves (upload, paste, web file editor) ---
    /** What data.yml looked like when this plugin last read or wrote it (null = there was no file). */
    private String knownHash = null;
    private String knownStamp = "";
    /** A change seen on the last check. It's only used once it stops changing, so a half-finished upload is never read. */
    private String pendingStamp = null;
    /** Where the server's own version was copied for the change being handled, so it's one copy per change. */
    private String copiedForHash = null;
    private File copyFile = null;
    private Runnable afterEdit = () -> {};

    /** Top-level keys this version reads and writes. Anything else in data.yml is kept exactly as it is. */
    private static final java.util.Set<String> MANAGED_KEYS = java.util.Set.of(
            "phase", "tiers", "draft-credits", "game-credits", "teams", "eliminated", "kills", "deaths", "names", "ranks", "temp-subs");

    public DataManager(JavaPlugin plugin, TeamManager teamManager, CreditManager creditManager,
                       TierManager tierManager, PhaseManager phaseManager, EliminationManager eliminationManager,
                       StatsManager statsManager, RankManager rankManager, SubManager subManager) {
        this.subManager = subManager;
        this.rankManager = rankManager;
        this.plugin = plugin;
        this.teamManager = teamManager;
        this.creditManager = creditManager;
        this.tierManager = tierManager;
        this.phaseManager = phaseManager;
        this.eliminationManager = eliminationManager;
        this.statsManager = statsManager;

        this.dataFile = new File(plugin.getDataFolder(), "data.yml");
        loadData();
    }

    public void loadData() {
        if (!dataFile.exists()) {
            return;
        }

        YamlConfiguration loaded = new YamlConfiguration();
        try {
            loaded.load(dataFile);
        } catch (Exception e) {
            loadFailed = true;
            File broken = new File(plugin.getDataFolder(), "data-unreadable-" + stamp() + ".yml");
            try { java.nio.file.Files.copy(dataFile.toPath(), broken.toPath()); } catch (IOException ignored) {}
            // Logs it, warns admins in chat (now and when they join) and blocks every save to data.yml.
            me.moneysmp.util.DataSafety.markUnreadable(plugin, "data.yml", e.getMessage() + " (a copy is at " + broken.getName() + ")");
            dataConfig = new YamlConfiguration();
            rememberFile(); // so fixing the file is noticed and loaded without a restart
            return;
        }
        backup();
        rememberFile();
        apply(loaded);
        plugin.getLogger().info("Tournament data loaded successfully from data.yml (" + teamManager.getTeams().size() + " teams)");
    }

    /** Puts everything from a data.yml into memory. */
    private void apply(YamlConfiguration loaded) {
        dataConfig = loaded;

        // Load Phase
        String phaseStr = dataConfig.getString("phase");
        if (phaseStr != null) {
            try {
                phaseManager.setPhaseSilently(SMPPhase.valueOf(phaseStr));
            } catch (IllegalArgumentException ignored) {}
        }

        // Load Tiers
        ConfigurationSection tiersSec = dataConfig.getConfigurationSection("tiers");
        if (tiersSec != null) {
            for (String key : tiersSec.getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(key);
                    PlayerTier tier = PlayerTier.valueOf(tiersSec.getString(key));
                    tierManager.setTier(uuid, tier);
                } catch (Exception ignored) {}
            }
        }

        // Load Draft Credits
        ConfigurationSection draftSec = dataConfig.getConfigurationSection("draft-credits");
        if (draftSec != null) {
            for (String key : draftSec.getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(key);
                    creditManager.setDraftCredits(uuid, draftSec.getInt(key));
                } catch (Exception ignored) {}
            }
        }

        // Load Game Credits
        ConfigurationSection gameSec = dataConfig.getConfigurationSection("game-credits");
        if (gameSec != null) {
            for (String key : gameSec.getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(key);
                    creditManager.setGameCredits(uuid, gameSec.getInt(key));
                } catch (Exception ignored) {}
            }
        }

        // Load Teams
        ConfigurationSection teamsSec = dataConfig.getConfigurationSection("teams");
        if (teamsSec != null) {
            for (String key : teamsSec.getKeys(false)) {
                String teamName = teamsSec.getString(key + ".name");
                String captainStr = teamsSec.getString(key + ".captain");
                if (teamName != null && captainStr != null) {
                    try {
                        UUID captainUuid = UUID.fromString(captainStr);
                        Team team = teamManager.createTeam(teamName, captainUuid);

                        List<String> memberList = teamsSec.getStringList(key + ".members");
                        for (String mStr : memberList) {
                            try {
                                UUID mUuid = UUID.fromString(mStr);
                                teamManager.addPlayerToTeam(team, mUuid);
                            } catch (Exception ignored) {}
                        }
                    } catch (Exception ignored) {}
                }
            }
        }

        // Load Eliminated Players
        List<String> elimList = dataConfig.getStringList("eliminated");
        for (String eStr : elimList) {
            try {
                eliminationManager.setEliminated(UUID.fromString(eStr), true);
            } catch (Exception ignored) {}
        }

        // Load PvP stats (kills / deaths)
        loadIntMap("kills", (uuid, value) -> statsManager.setKills(uuid, value));
        loadIntMap("deaths", (uuid, value) -> statsManager.setDeaths(uuid, value));

        // Load saved player names (players drafted before they ever joined)
        ConfigurationSection namesSec = dataConfig.getConfigurationSection("names");
        if (namesSec != null) {
            for (String key : namesSec.getKeys(false)) {
                try {
                    me.moneysmp.util.PlayerNames.remember(UUID.fromString(key), namesSec.getString(key));
                } catch (Exception ignored) {}
            }
        }

        // Load staff ranks (Owner / Admin)
        ConfigurationSection ranksSec = dataConfig.getConfigurationSection("ranks");
        if (ranksSec != null && rankManager != null) {
            for (String key : ranksSec.getKeys(false)) {
                try {
                    rankManager.loadRank(UUID.fromString(key), me.moneysmp.models.Rank.valueOf(ranksSec.getString(key)));
                } catch (Exception ignored) {}
            }
        }

        // Load temp subs (who is filling in for who, and until when)
        if (subManager != null) subManager.loadFrom(dataConfig);

        hadTeamsOnLoad = !teamManager.getTeams().isEmpty();
    }

    /** Saves to data.yml. Returns false if it was held back (see the console), so nobody's changes are lost. */
    public boolean saveData() {
        return saveData(false);
    }

    /** The last save when the server stops or reloads. A data.yml that was changed by hand is kept for the next start. */
    public boolean saveOnShutdown() {
        return saveData(true);
    }

    private boolean saveData(boolean shuttingDown) {
        if (!resetInProgress && changedByHand()) {
            // Still running: checkForEdit() loads it in a few seconds, once it has finished uploading.
            if (!shuttingDown) return false;
            YamlConfiguration edit = readEdit();
            if (edit != null) {
                keepServerCopy();
                plugin.getLogger().info("data.yml was changed by hand, so it was NOT saved over. It will be used on the next start ("
                        + countTeams(edit) + " teams)." + copyNote());
                return false;
            }
            if (!loadFailed) rejectEdit(); // broken: keep a copy of it, then save the good data below
        }
        if (loadFailed) {
            plugin.getLogger().warning("Not saving: data.yml couldn't be read at startup, so saving would overwrite it. Fix data.yml and it will be loaded.");
            return false;
        }
        if (hadTeamsOnLoad && teamManager.getTeams().isEmpty() && !resetInProgress) {
            plugin.getLogger().warning("Not saving: no teams in memory but data.yml has teams. Refusing to overwrite it.");
            return false;
        }
        YamlConfiguration now = buildConfig();
        if (!write(now, dataFile)) return false;
        dataConfig = now;
        rememberFile();
        return true;
    }

    /** Everything in memory, laid out as a data.yml. */
    private YamlConfiguration buildConfig() {
        // Start from what's in data.yml now and only replace the parts this version manages, so fields
        // added by other versions (or by hand) are never deleted.
        YamlConfiguration previous = dataConfig instanceof YamlConfiguration y ? y : new YamlConfiguration();
        YamlConfiguration out = new YamlConfiguration();
        for (String key : previous.getKeys(false)) {
            if (!MANAGED_KEYS.contains(key)) out.set(key, previous.get(key));
        }

        // Save Phase
        out.set("phase", phaseManager.getCurrentPhase().name());

        // Save Tiers
        for (Map.Entry<UUID, PlayerTier> entry : tierManager.getAllTiers().entrySet()) {
            out.set("tiers." + entry.getKey().toString(), entry.getValue().name());
        }

        // Save Draft Credits
        for (Map.Entry<UUID, Integer> entry : creditManager.getAllDraftCredits().entrySet()) {
            out.set("draft-credits." + entry.getKey().toString(), entry.getValue());
        }

        // Save Game Credits
        for (Map.Entry<UUID, Integer> entry : creditManager.getAllGameCredits().entrySet()) {
            out.set("game-credits." + entry.getKey().toString(), entry.getValue());
        }

        // Save Teams
        for (Team team : teamManager.getTeams()) {
            String key = "teams." + team.getName().toLowerCase();
            out.set(key + ".name", team.getName());
            out.set(key + ".captain", team.getCaptain().toString());

            List<String> memberUuids = new ArrayList<>();
            for (UUID mUuid : team.getMembers()) {
                memberUuids.add(mUuid.toString());
            }
            out.set(key + ".members", memberUuids);
        }

        // Save Eliminated Players
        List<String> elimList = new ArrayList<>();
        for (UUID uuid : eliminationManager.getEliminatedPlayers()) {
            elimList.add(uuid.toString());
        }
        out.set("eliminated", elimList);

        // Save PvP stats
        for (Map.Entry<UUID, Integer> entry : statsManager.getAllKills().entrySet()) {
            out.set("kills." + entry.getKey().toString(), entry.getValue());
        }
        for (Map.Entry<UUID, Integer> entry : statsManager.getAllDeaths().entrySet()) {
            out.set("deaths." + entry.getKey().toString(), entry.getValue());
        }

        // Save player names (so players who have never joined still show by name)
        for (Map.Entry<UUID, String> entry : me.moneysmp.util.PlayerNames.all().entrySet()) {
            out.set("names." + entry.getKey().toString(), entry.getValue());
        }

        // Save staff ranks (kept through a tournament reset)
        if (rankManager != null) {
            for (Map.Entry<UUID, me.moneysmp.models.Rank> entry : rankManager.getAllRanks().entrySet()) {
                out.set("ranks." + entry.getKey().toString(), entry.getValue().name());
            }
        }

        // Save temp subs
        if (subManager != null) subManager.saveTo(out);

        return out;
    }

    /** Writes to a temp file, then swaps it in: a crash or reload mid-save can never leave a half-written data.yml. */
    private boolean write(YamlConfiguration config, File target) {
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        try {
            config.save(tmp);
            try {
                java.nio.file.Files.move(tmp.toPath(), target.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException e) {
            plugin.getLogger().severe("Failed to save tournament data to " + target.getName() + ": " + e.getMessage());
            return false;
        }
    }

    // ------------------------------------------------------------------ data.yml changed by hand

    /** Runs after a hand-changed data.yml has been loaded (refresh the tab list, ranks and website). */
    public void setAfterEdit(Runnable afterEdit) { this.afterEdit = afterEdit; }

    /**
     * Runs every few seconds. If somebody uploaded or edited data.yml while the server is running, it's loaded
     * straight away. Before this, the next save put the server's own data back over it.
     */
    public void checkForEdit() {
        if (!dataFile.exists()) { pendingStamp = null; return; }
        String stamp = fileStamp();
        if (stamp.equals(knownStamp)) { pendingStamp = null; return; }
        if (!stamp.equals(pendingStamp)) { pendingStamp = stamp; return; } // may still be uploading: look again next time
        pendingStamp = null;
        if (!changedByHand()) { knownStamp = stamp; return; } // touched, but the same inside

        YamlConfiguration edit = readEdit();
        if (edit == null) {
            boolean wasUnreadable = loadFailed;
            rejectEdit();
            if (!wasUnreadable) saveData();
            return;
        }
        keepServerCopy();
        String note = copyNote();
        rememberFile();
        tierManager.clearAll();
        creditManager.resetAll();
        teamManager.clearAllTeams();
        eliminationManager.clearAll();
        statsManager.clearAll();
        if (rankManager != null) rankManager.clearRanks();
        apply(edit);
        if (loadFailed) {
            loadFailed = false;
            me.moneysmp.util.DataSafety.markReadable("data.yml");
        }
        int teams = teamManager.getTeams().size();
        plugin.getLogger().info("data.yml was changed by hand, so it has been loaded (" + teams + " teams)." + note);
        tellAdmins("§a[Polar Money SMP] data.yml was changed, so it has been loaded: §f" + teams + " teams§a. No restart needed.");
        try { afterEdit.run(); } catch (Throwable t) { plugin.getLogger().warning("After loading data.yml: " + t); }
    }

    private boolean changedByHand() {
        if (!dataFile.exists()) return false;
        String now = hashFile();
        return now != null && !now.equals(knownHash);
    }

    /** The changed data.yml, or null if it can't be used (broken, or no teams when the tournament has teams). */
    private YamlConfiguration readEdit() {
        YamlConfiguration edit = new YamlConfiguration();
        try {
            edit.load(dataFile);
        } catch (Exception e) {
            return null;
        }
        if (countTeams(edit) == 0 && !teamManager.getTeams().isEmpty()) return null;
        return edit;
    }

    private static int countTeams(YamlConfiguration y) {
        ConfigurationSection sec = y.getConfigurationSection("teams");
        if (sec == null) return 0;
        int n = 0;
        for (String key : sec.getKeys(false)) {
            if (sec.getString(key + ".name") == null) continue;
            try { UUID.fromString(String.valueOf(sec.getString(key + ".captain"))); n++; } catch (IllegalArgumentException ignored) {}
        }
        return n;
    }

    /** The changed file can't be used: keep a copy of it, say so, and carry on with the server's own data. */
    private void rejectEdit() {
        File dir = new File(plugin.getDataFolder(), "backups");
        File copy = new File(dir, "rejected-" + stamp() + ".yml");
        try {
            dir.mkdirs();
            java.nio.file.Files.copy(dataFile.toPath(), copy.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ignored) {}
        rememberFile();
        plugin.getLogger().warning("data.yml was changed by hand, but it's broken or has no teams in it, so it was NOT used. "
                + "The server kept its own data. Your version is in backups/" + copy.getName());
        tellAdmins("§c[Polar Money SMP] The new data.yml is broken or has no teams in it, so it wasn't used. The server kept its own data. "
                + "Your version is in backups/" + copy.getName());
    }

    /** Before a changed data.yml takes over, copies what the server had into backups/ (if it had any teams). */
    private void keepServerCopy() {
        if (teamManager.getTeams().isEmpty()) { copyFile = null; return; }
        String hash = hashFile();
        if (copyFile == null || hash == null || !hash.equals(copiedForHash)) {
            File dir = new File(plugin.getDataFolder(), "backups");
            dir.mkdirs();
            copyFile = new File(dir, "data-" + stamp() + "-before-edit.yml");
            copiedForHash = hash;
        }
        write(buildConfig(), copyFile);
    }

    private String copyNote() {
        return copyFile == null ? "" : " What the server had before is in backups/" + copyFile.getName();
    }

    private void rememberFile() {
        knownHash = dataFile.exists() ? hashFile() : null;
        knownStamp = fileStamp();
    }

    private String fileStamp() { return dataFile.lastModified() + ":" + dataFile.length(); }

    private String hashFile() {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(java.nio.file.Files.readAllBytes(dataFile.toPath()));
            return java.util.HexFormat.of().formatHex(d);
        } catch (Exception e) {
            return null;
        }
    }

    private void tellAdmins(String message) {
        for (org.bukkit.entity.Player p : org.bukkit.Bukkit.getOnlinePlayers()) {
            if (p.hasPermission("moneysmp.admin")) p.sendMessage(message);
        }
    }

    private void loadIntMap(String path, java.util.function.BiConsumer<UUID, Integer> setter) {
        ConfigurationSection sec = dataConfig.getConfigurationSection(path);
        if (sec == null) return;
        for (String key : sec.getKeys(false)) {
            try {
                setter.accept(UUID.fromString(key), sec.getInt(key));
            } catch (Exception ignored) {}
        }
    }

    public void resetData() {
        backup(); // keep a copy of the tournament before a full reset, just in case
        if (dataFile.exists()) {
            dataFile.delete();
        }
        dataConfig = new YamlConfiguration();
        resetInProgress = true;
        loadFailed = false;
        saveData();
        resetInProgress = false;
        hadTeamsOnLoad = false;
    }

    /** Copies data.yml into plugins/WillyMoneySMP/backups/ (keeps the newest 20). Runs on every start/reload and before a reset. */
    private void backup() {
        if (!dataFile.exists()) return;
        try {
            File dir = new File(plugin.getDataFolder(), "backups");
            if (!dir.exists() && !dir.mkdirs()) return;
            java.nio.file.Files.copy(dataFile.toPath(), new File(dir, "data-" + stamp() + ".yml").toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            File[] all = dir.listFiles((d, n) -> n.startsWith("data-") && n.endsWith(".yml"));
            if (all != null && all.length > 20) {
                java.util.Arrays.sort(all, java.util.Comparator.comparing(File::getName));
                for (int k = 0; k < all.length - 20; k++) all[k].delete();
            }
        } catch (IOException e) {
            plugin.getLogger().warning("Couldn't back up data.yml: " + e.getMessage());
        }
    }

    private static String stamp() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new java.util.Date());
    }
}
