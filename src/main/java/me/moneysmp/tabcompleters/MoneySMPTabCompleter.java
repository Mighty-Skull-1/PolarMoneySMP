package me.moneysmp.tabcompleters;

import me.moneysmp.managers.EventManager;
import me.moneysmp.managers.TeamManager;
import me.moneysmp.managers.TierManager;
import me.moneysmp.models.PlayerTier;
import me.moneysmp.models.Team;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.util.StringUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public class MoneySMPTabCompleter implements TabCompleter {
    private final TierManager tierManager;
    private final TeamManager teamManager;
    private final EventManager eventManager;
    private final me.moneysmp.managers.BannedItemManager bannedItemManager;
    private me.moneysmp.managers.DraftManager draftManager;

    /** Lets /bid tab-complete the next valid bid amount. */
    public void setDraftManager(me.moneysmp.managers.DraftManager draftManager) { this.draftManager = draftManager; }

    private me.moneysmp.managers.SubManager subs;
    private me.moneysmp.managers.RankManager ranks;

    public void setSubs(me.moneysmp.managers.SubManager subs, me.moneysmp.managers.RankManager ranks) {
        this.subs = subs;
        this.ranks = ranks;
    }

    public MoneySMPTabCompleter(TierManager tierManager, TeamManager teamManager, EventManager eventManager,
                                me.moneysmp.managers.BannedItemManager bannedItemManager) {
        this.tierManager = tierManager;
        this.teamManager = teamManager;
        this.eventManager = eventManager;
        this.bannedItemManager = bannedItemManager;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> candidates = new ArrayList<>();

        if (command.getName().equalsIgnoreCase("smp")) {
            if (args.length == 1) {
                candidates.addAll(Arrays.asList("gui", "phase", "reload", "reset", "save", "sync", "webkey", "setip", "version"));
            } else if (args.length == 2 && args[0].equalsIgnoreCase("phase")) {
                candidates.addAll(Arrays.asList("draft", "grace", "pvp", "finale"));
            } else if (args.length == 2 && args[0].equalsIgnoreCase("reset")) {
                candidates.add("confirm");
            }
        } else if (command.getName().equalsIgnoreCase("bingo")) {
            if (args.length == 1) {
                candidates.addAll(Arrays.asList("start", "stop"));
            }
        } else if (command.getName().equalsIgnoreCase("fine")) {
            if (args.length == 1) {
                candidates.addAll(Arrays.asList("history", "undo"));
                for (Team team : teamManager.getTeams()) {
                    candidates.add(team.getName());
                    for (java.util.UUID m : team.getMembers()) {
                        String n = me.moneysmp.util.PlayerNames.get(m);
                        if (n != null) candidates.add(n);
                    }
                }
            } else if (args.length == 2 && !args[0].equalsIgnoreCase("history") && !args[0].equalsIgnoreCase("undo")) {
                candidates.addAll(Arrays.asList("10", "25", "50", "100"));
            } else if (args.length == 3 && !args[0].equalsIgnoreCase("history")) {
                candidates.addAll(Arrays.asList("stream-sniping", "cross-teaming", "unfair-advantage", "pie-chart", "tnt", "exploit"));
            }
        } else if (command.getName().equalsIgnoreCase("cp")) {
            if (args.length == 1) {
                candidates.addAll(Arrays.asList("set", "startday", "list", "open", "timer", "stopday", "remove"));
            } else if (args.length == 2 && args[0].equalsIgnoreCase("timer")) {
                candidates.addAll(Arrays.asList("3", "5", "0"));
            } else if (args.length == 2 && (args[0].equalsIgnoreCase("open") || args[0].equalsIgnoreCase("remove") || args[0].equalsIgnoreCase("set"))
                    && org.bukkit.Bukkit.getPluginManager().getPlugin("WillyMoneySMP") instanceof me.moneysmp.MoneySMP smp && smp.getCapturePointManager() != null) {
                candidates.addAll(smp.getCapturePointManager().pointNames());
            }
        } else if (command.getName().equalsIgnoreCase("gladiator")) {
            if (args.length == 1) {
                candidates.addAll(Arrays.asList("fight", "random", "set", "out", "stop", "status"));
            } else if (args[0].equalsIgnoreCase("set") && args.length == 2) {
                candidates.addAll(Arrays.asList("a", "b"));
            } else if (args[0].equalsIgnoreCase("random")) {
                candidates.addAll(args.length == 2 ? Arrays.asList("1v1", "2v2", "3v3", "4v4") : args.length == 3 ? List.of("s") : List.of());
            } else if (args[0].equalsIgnoreCase("fight") || (args[0].equalsIgnoreCase("out") && args.length == 2)) {
                List<String> used = Arrays.asList(args).subList(1, args.length - 1);
                for (Player p : Bukkit.getOnlinePlayers())
                    if (teamManager.getTeamByPlayer(p.getUniqueId()) != null && !used.contains(p.getName())) candidates.add(p.getName());
                if (args[0].equalsIgnoreCase("fight") && args.length > 2 && !used.contains("vs")) candidates.add("vs");
            }
        } else if (command.getName().equalsIgnoreCase("ffa")) {
            if (args.length == 1) {
                candidates.addAll(Arrays.asList("start", "status", "out", "end", "stop"));
            } else if (args.length == 2 && args[0].equalsIgnoreCase("out")) {
                for (org.bukkit.entity.Player p : org.bukkit.Bukkit.getOnlinePlayers()) candidates.add(p.getName());
            }
        } else if (command.getName().equalsIgnoreCase("freefall")) {
            if (args.length == 1) {
                candidates.addAll(Arrays.asList("start", "center", "status", "stop", "end", "reset"));
            } else if (args.length == 2 && args[0].equalsIgnoreCase("start")) {
                candidates.addAll(Arrays.asList("10", "15", "20", "30"));
            } else if (args.length == 3 && args[0].equalsIgnoreCase("start")) {
                candidates.addAll(Arrays.asList("25", "50", "100"));
            }
        } else if (command.getName().equalsIgnoreCase("bid")) {
            if (args.length == 1) {
                if (sender.hasPermission("moneysmp.admin")) {
                    candidates.add("nominate");
                    candidates.add("sold");
                    candidates.add("cancel");
                }
                if (draftManager != null && draftManager.isDraftActive()) {
                    candidates.add(String.valueOf(draftManager.getNextBid()));
                }
            } else if (args.length == 2 && args[0].equalsIgnoreCase("nominate") && sender.hasPermission("moneysmp.admin")) {
                // Everyone with a draftable tier and no team, online or not (includes never-joined players).
                for (java.util.Map.Entry<java.util.UUID, PlayerTier> e : tierManager.getAllTiers().entrySet()) {
                    PlayerTier tier = e.getValue();
                    if (tier == PlayerTier.A || tier == PlayerTier.B || tier == PlayerTier.C || tier == PlayerTier.D) {
                        if (teamManager.getTeamByPlayer(e.getKey()) == null) {
                            String n = me.moneysmp.util.PlayerNames.get(e.getKey());
                            if (n != null) candidates.add(n);
                        }
                    }
                }
            }
        } else if (command.getName().equalsIgnoreCase("rank")) {
            if (!me.moneysmp.commands.RankCommand.canUse(sender)) return new ArrayList<>();
            if (args.length == 1) {
                candidates.addAll(Arrays.asList("set", "list"));
            } else if (args.length == 2 && args[0].equalsIgnoreCase("set")) {
                for (Player player : Bukkit.getOnlinePlayers()) candidates.add(player.getName());
            } else if (args.length == 3 && args[0].equalsIgnoreCase("set")) {
                candidates.addAll(Arrays.asList("owner", "admin", "sub", "none"));
            }
        } else if (command.getName().equalsIgnoreCase("tier")) {
            if (args.length == 1) {
                candidates.addAll(Arrays.asList("set", "remove"));
            } else if (args.length == 2) {
                for (Player player : Bukkit.getOnlinePlayers()) {
                    candidates.add(player.getName());
                }
            } else if (args.length == 3 && args[0].equalsIgnoreCase("set")) {
                candidates.addAll(Arrays.asList("A", "B", "C", "D"));
            }
        } else if (command.getName().equalsIgnoreCase("team")) {
            if (args.length == 1) {
                candidates.addAll(Arrays.asList("list", "info", "rename"));
                if (sender.hasPermission("moneysmp.admin")) {
                    candidates.addAll(Arrays.asList("create", "remove", "disband", "sub", "tempsub"));
                }
            } else if (args.length == 3 && args[0].equalsIgnoreCase("tempsub") && args[1].equalsIgnoreCase("end")) {
                if (subs != null) for (me.moneysmp.managers.SubManager.TempSub t : subs.all()) {
                    candidates.add(me.moneysmp.util.PlayerNames.getOrShort(t.original()));
                    candidates.add(me.moneysmp.util.PlayerNames.getOrShort(t.sub()));
                }
            } else if (args.length == 4 && args[0].equalsIgnoreCase("tempsub") && !args[1].equalsIgnoreCase("end")) {
                candidates.addAll(Arrays.asList("today", "2d", "3h", "manual"));
            } else if (args.length == 2 && (args[0].equalsIgnoreCase("sub") || args[0].equalsIgnoreCase("tempsub"))) {
                if (args[0].equalsIgnoreCase("tempsub")) candidates.addAll(Arrays.asList("end", "list"));
                for (Team team : teamManager.getTeams()) {
                    for (java.util.UUID m : team.getMembers()) {
                        String n = me.moneysmp.util.PlayerNames.get(m);
                        if (n != null) candidates.add(n);
                    }
                }
            } else if (args.length == 3 && (args[0].equalsIgnoreCase("sub") || args[0].equalsIgnoreCase("tempsub"))) {
                // Players with the Sub rank first (also when they're offline), then anyone online without a team.
                if (ranks != null) for (Map.Entry<java.util.UUID, me.moneysmp.models.Rank> e : ranks.getAllRanks().entrySet()) {
                    String n = me.moneysmp.util.PlayerNames.get(e.getKey());
                    if (e.getValue() == me.moneysmp.models.Rank.SUB && n != null && teamManager.getTeamByPlayer(e.getKey()) == null && !candidates.contains(n)) candidates.add(n);
                }
                for (Player player : Bukkit.getOnlinePlayers()) {
                    if (teamManager.getTeamByPlayer(player.getUniqueId()) == null && !candidates.contains(player.getName())) candidates.add(player.getName());
                }
            } else if (args.length == 2 && args[0].equalsIgnoreCase("info")) {
                for (Team team : teamManager.getTeams()) {
                    candidates.add(team.getName());
                }
            } else if (args.length == 2 && args[0].equalsIgnoreCase("create")) {
                candidates.addAll(Arrays.asList("TeamRed", "TeamBlue", "TeamGreen", "TeamPink"));
            } else if (args.length == 3 && args[0].equalsIgnoreCase("create")) {
                for (Player player : Bukkit.getOnlinePlayers()) {
                    if (teamManager.getTeamByPlayer(player.getUniqueId()) == null) {
                        candidates.add(player.getName());
                    }
                }
            } else if (args.length == 2 && args[0].equalsIgnoreCase("remove")) {
                for (Team team : teamManager.getTeams()) {
                    for (java.util.UUID m : team.getMembers()) {
                        String n = me.moneysmp.util.PlayerNames.get(m);
                        if (n != null) candidates.add(n);
                    }
                }
            } else if (args.length == 2 && args[0].equalsIgnoreCase("disband")) {
                for (Team team : teamManager.getTeams()) {
                    candidates.add(team.getName());
                }
            }
        } else if (command.getName().equalsIgnoreCase("credits")) {
            if (args.length == 1) {
                candidates.addAll(Arrays.asList("give", "take", "set", "balance"));
            } else if (args.length == 2) {
                for (Player player : Bukkit.getOnlinePlayers()) {
                    candidates.add(player.getName());
                }
            } else if (args.length == 3 && !args[0].equalsIgnoreCase("balance")) {
                candidates.addAll(Arrays.asList("25", "50", "100", "250", "500"));
            } else if (args.length == 4 && !args[0].equalsIgnoreCase("balance")) {
                candidates.addAll(Arrays.asList("game", "draft"));
            }
        } else if (command.getName().equalsIgnoreCase("banneditems")) {
            if (args.length == 1) {
                candidates.addAll(Arrays.asList("gui", "list"));
                if (sender.hasPermission("moneysmp.admin")) {
                    candidates.addAll(Arrays.asList("add", "remove", "hand"));
                }
            } else if (args.length == 2 && args[0].equalsIgnoreCase("add") && sender.hasPermission("moneysmp.admin")) {
                for (org.bukkit.Material mat : org.bukkit.Material.values()) {
                    if (mat.isItem()) {
                        candidates.add(mat.name());
                    }
                }
            } else if (args.length == 2 && args[0].equalsIgnoreCase("remove") && sender.hasPermission("moneysmp.admin")) {
                if (bannedItemManager != null) {
                    for (org.bukkit.Material mat : bannedItemManager.getBannedItems().keySet()) {
                        candidates.add(mat.name());
                    }
                }
            }
        }

        List<String> completions = new ArrayList<>();
        String currentArg = args[args.length - 1];
        StringUtil.copyPartialMatches(currentArg, candidates, completions);
        Collections.sort(completions);
        return completions;
    }
}
