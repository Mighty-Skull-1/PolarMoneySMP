package me.moneysmp.managers;

import me.moneysmp.models.PlayerTier;
import me.moneysmp.models.Team;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scoreboard.*;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public class DisplayManager {
    private final JavaPlugin plugin;
    private final TeamManager teamManager;
    private final CreditManager creditManager;
    private final TierManager tierManager;
    private final PhaseManager phaseManager;

    public DisplayManager(JavaPlugin plugin, TeamManager teamManager, CreditManager creditManager, TierManager tierManager, PhaseManager phaseManager) {
        this.plugin = plugin;
        this.teamManager = teamManager;
        this.creditManager = creditManager;
        this.tierManager = tierManager;
        this.phaseManager = phaseManager;
    }

    public void updateAllDisplays() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            updateTabList(player);
            updateScoreboard(player);
            cleanGlowEffects(player);
        }
    }

    public void cleanGlowEffects(Player player) {
        // Team Deathmatch bounty tier glows (outline in their team colour); everyone else never glows.
        if (plugin instanceof me.moneysmp.MoneySMP smp && smp.getFfaManager() != null && smp.getFfaManager().shouldGlow(player)) {
            if (!player.isGlowing()) player.setGlowing(true);
            return;
        }
        // Strip lingering global glowing flags to ensure no white outlines render
        if (player.hasPotionEffect(PotionEffectType.GLOWING)) {
            player.removePotionEffect(PotionEffectType.GLOWING);
        }
        if (player.isGlowing()) {
            player.setGlowing(false);
        }
    }

    public void updateTabList(Player player) {
        PlayerTier tier = tierManager.getTier(player.getUniqueId());
        Team team = teamManager.getTeamByPlayer(player.getUniqueId());

        String teamColor = (team != null) ? team.getColorCode() : "§7";
        String teamDisplay = (team != null) ? teamColor + "[" + team.getName() + "]" : "§7[No Team]";
        String isCaptainHighlight = (team != null && team.isCaptain(player.getUniqueId())) ? "§e★ " : "";

        // Staff rank goes first: "[Owner] [S-CAPTAIN] [TeamBlue] Name"
        String rankPrefix = "";
        if (plugin instanceof me.moneysmp.MoneySMP smp && smp.getRankManager() != null) {
            me.moneysmp.models.Rank rank = smp.getRankManager().getRank(player.getUniqueId());
            if (rank != me.moneysmp.models.Rank.NONE) rankPrefix = rank.getPrefix() + " §r";
        }
        String tabName = rankPrefix + tier.getPrefix(team != null ? team.getColorCode() : null) + " " + teamDisplay + " " + isCaptainHighlight + teamColor + player.getName();
        player.setPlayerListName(tabName);
        setListOrder(player, listOrder(player.getUniqueId(), team));

        player.setPlayerListHeader("§6§l★ POLAR MONEY SMP ★\n§7Phase: " + phaseManager.getCurrentPhase().getDisplayName() + "\n");
        player.setPlayerListFooter("\n§eOnline Players: §f" + Bukkit.getOnlinePlayers().size()
                + "\n§7Live standings: §b" + websiteDisplay() + "\n");
    }

    /**
     * Where a player goes in the tab list, highest first: Owners, Admins, Subs, players on a team, everyone else.
     * Players with the same number stay sorted by team, then by name. A Sub who is filling in counts as a team player.
     */
    int listOrder(UUID uuid, Team team) {
        me.moneysmp.models.Rank rank = plugin instanceof me.moneysmp.MoneySMP smp && smp.getRankManager() != null
                ? smp.getRankManager().getRank(uuid) : me.moneysmp.models.Rank.NONE;
        if (rank == me.moneysmp.models.Rank.OWNER) return 40;
        if (rank == me.moneysmp.models.Rank.ADMIN) return 30;
        if (rank == me.moneysmp.models.Rank.SUB && team == null) return 20;
        return team != null ? 10 : 0;
    }

    private static java.lang.reflect.Method getOrder, setOrder;
    private static boolean orderChecked = false;

    /** Tab list order needs Minecraft 1.21.2 or newer. On older servers the list just stays sorted by team and name. */
    private void setListOrder(Player player, int order) {
        try {
            if (!orderChecked) {
                orderChecked = true;
                getOrder = findMethod(player, "getPlayerListOrder");
                setOrder = findMethod(player, "setPlayerListOrder", int.class);
            }
            if (getOrder == null || setOrder == null) return;
            // This runs every second, so only send it when it has changed.
            if (((Number) getOrder.invoke(player)).intValue() != order) setOrder.invoke(player, order);
        } catch (Exception e) {
            setOrder = null;
            plugin.getLogger().warning("Could not sort the tab list by rank: " + e);
        }
    }

    private static java.lang.reflect.Method findMethod(Player player, String name, Class<?>... args) {
        try { return Player.class.getMethod(name, args); } catch (NoSuchMethodException ignored) {}
        for (Class<?> c : player.getClass().getInterfaces()) {
            try { return c.getMethod(name, args); } catch (NoSuchMethodException ignored) {}
        }
        return null;
    }

    /** Website address from config.yml (website-url), shown without https:// to keep it short. */
    private String websiteDisplay() {
        String url = plugin.getConfig().getString("website-url", "https://polar-money-smp-web.vercel.app/");
        return url.replaceFirst("^https?://", "").replaceAll("/+$", "");
    }

    public void updateScoreboard(Player player) {
        Scoreboard board = player.getScoreboard();
        ScoreboardManager manager = Bukkit.getScoreboardManager();
        if (manager == null) return;

        if (board == manager.getMainScoreboard() || board.getObjective("WillySMP") == null) {
            board = manager.getNewScoreboard();
            Objective obj = board.registerNewObjective("WillySMP", Criteria.DUMMY, "§6§lPOLAR MONEY SMP");
            obj.setDisplaySlot(DisplaySlot.SIDEBAR);
            try {
                obj.numberFormat(io.papermc.paper.scoreboard.numbers.NumberFormat.blank()); // hide the red numbers
            } catch (Throwable ignored) {
                // older server without number formats - numbers just stay visible
            }

            obj.getScore("§7--------------------").setScore(10);
            registerLine(board, obj, "line_phase", "§fPhase: ", 9, "§a");
            registerLine(board, obj, "line_tier", "§fTier: ", 8, "§b");
            registerLine(board, obj, "line_team", "§fTeam: ", 7, "§c");
            registerLine(board, obj, "line_capt", "§fCaptain: ", 6, "§d");
            registerLine(board, obj, "line_draft", "§fDraft Purse: ", 5, "§e");
            registerLine(board, obj, "line_game", "§fGame Balance: ", 4, "§f");
            obj.getScore("§7-------------------").setScore(3);
            obj.getScore("§b" + websiteDisplay()).setScore(2);

            player.setScoreboard(board);
        }

        Team team = teamManager.getTeamByPlayer(player.getUniqueId());
        PlayerTier tier = tierManager.getTier(player.getUniqueId());

        String teamColor = (team != null) ? team.getColorCode() : "§c";
        String captainName = "None";
        int draftCredits = 0;
        int gameCredits = creditManager.getGameCredits(player.getUniqueId());

        if (team != null) {
            Player capPlayer = Bukkit.getPlayer(team.getCaptain());
            captainName = (capPlayer != null) ? capPlayer.getName() : "Offline";
            draftCredits = creditManager.getDraftCredits(team.getCaptain());
        }

        int maxDraft = plugin != null ? plugin.getConfig().getInt("starting-draft-credits", 300) : 300;

        setLineText(board, "line_phase", "§fPhase: " + phaseManager.getCurrentPhase().getDisplayName());
        setLineText(board, "line_tier", "§fTier: " + tier.getPrefix(team != null ? team.getColorCode() : null));
        setLineText(board, "line_team", "§fTeam: " + (team != null ? teamColor + team.getName() : "§cNone"));
        setLineText(board, "line_capt", "§fCaptain: §e★ " + captainName);
        // The draft purse only matters during the Draft phase; hide the line once the phase moves on.
        Objective sidebar = board.getObjective("WillySMP");
        if (phaseManager.getCurrentPhase() == me.moneysmp.models.SMPPhase.DRAFT) {
            if (sidebar != null && !sidebar.getScore("§e").isScoreSet()) sidebar.getScore("§e").setScore(5);
            setLineText(board, "line_draft", "§fDraft Purse: §a" + draftCredits + " / " + maxDraft);
        } else {
            board.resetScores("§e");
        }

        // Every player's name (above their head and in tab) is coloured by their team, for everyone.
        // Done last and guarded so a problem here can never blank out the sidebar.
        try {
            syncNameColors(board);
        } catch (Exception e) {
            plugin.getLogger().warning("Could not update team name colours: " + e);
        }
        setLineText(board, "line_game", "§fGame Balance: §b" + gameCredits + " Credits");
    }

    /**
     * Puts every tournament team on this player's scoreboard as a coloured scoreboard team, so names
     * above heads show in their team's colour (blue team = blue) no matter who is looking.
     */
    private void syncNameColors(Scoreboard board) {
        org.bukkit.scoreboard.Team legacy = board.getTeam("tm_tag"); // old "teammates only" colouring
        if (legacy != null) legacy.unregister();

        Set<String> wanted = new HashSet<>();
        for (Team team : teamManager.getTeams()) {
            String id = "wm_" + Integer.toHexString(team.getName().toLowerCase().hashCode());
            wanted.add(id);
            org.bukkit.scoreboard.Team sbTeam = board.getTeam(id);
            if (sbTeam == null) sbTeam = board.registerNewTeam(id);
            NamedTextColor color = getNamedColor(team.getName());
            if (!sbTeam.hasColor() || !color.equals(sbTeam.color())) sbTeam.color(color);

            Set<String> names = new HashSet<>();
            for (UUID memberUuid : team.getMembers()) {
                String name = me.moneysmp.util.PlayerNames.get(memberUuid);
                if (name != null) names.add(name);
            }
            for (String entry : new HashSet<>(sbTeam.getEntries())) {
                if (!names.contains(entry)) sbTeam.removeEntry(entry);
            }
            for (String name : names) {
                if (!sbTeam.hasEntry(name)) sbTeam.addEntry(name);
            }
        }

        // Remove teams that were disbanded or renamed.
        for (org.bukkit.scoreboard.Team sbTeam : new HashSet<>(board.getTeams())) {
            if (sbTeam.getName().startsWith("wm_") && !wanted.contains(sbTeam.getName())) sbTeam.unregister();
        }
    }

    private NamedTextColor getNamedColor(String teamName) {
        String lower = teamName.toLowerCase();
        if (lower.contains("red")) return NamedTextColor.RED;
        if (lower.contains("blue")) return NamedTextColor.BLUE;
        if (lower.contains("yellow")) return NamedTextColor.YELLOW;
        if (lower.contains("green")) return NamedTextColor.GREEN;
        if (lower.contains("pink") || lower.contains("purple")) return NamedTextColor.LIGHT_PURPLE;
        if (lower.contains("gold") || lower.contains("orange")) return NamedTextColor.GOLD;
        if (lower.contains("aqua") || lower.contains("cyan")) return NamedTextColor.AQUA;
        return NamedTextColor.WHITE;
    }

    private void registerLine(Scoreboard board, Objective obj, String teamKey, String defaultPrefix, int score, String entryKey) {
        org.bukkit.scoreboard.Team lineTeam = board.registerNewTeam(teamKey);
        lineTeam.addEntry(entryKey);
        lineTeam.setPrefix(defaultPrefix);
        obj.getScore(entryKey).setScore(score);
    }

    private void setLineText(Scoreboard board, String teamKey, String text) {
        org.bukkit.scoreboard.Team lineTeam = board.getTeam(teamKey);
        if (lineTeam != null) {
            lineTeam.setPrefix(text);
        }
    }
}
