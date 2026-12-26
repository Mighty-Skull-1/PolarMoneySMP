package me.moneysmp.commands;

import me.moneysmp.managers.CreditManager;
import me.moneysmp.managers.EliminationManager;
import me.moneysmp.managers.TeamManager;
import me.moneysmp.managers.TierManager;
import me.moneysmp.models.PlayerTier;
import me.moneysmp.models.Team;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Collection;
import java.util.UUID;

public class TeamCommand implements CommandExecutor {
    private final JavaPlugin plugin;
    private final TeamManager teamManager;
    private final CreditManager creditManager;
    private final TierManager tierManager;
    private final EliminationManager eliminationManager;
    private final me.moneysmp.managers.SubManager subs;

    public TeamCommand(JavaPlugin plugin, TeamManager teamManager, CreditManager creditManager,
                       TierManager tierManager, EliminationManager eliminationManager, me.moneysmp.managers.SubManager subs) {
        this.subs = subs;
        this.plugin = plugin;
        this.teamManager = teamManager;
        this.creditManager = creditManager;
        this.tierManager = tierManager;
        this.eliminationManager = eliminationManager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length < 1) {
            sendHelp(sender);
            return true;
        }

        String sub = args[0].toLowerCase();

        // --- /team list ---
        if (sub.equals("list")) {
            Collection<Team> teams = teamManager.getTeams();
            if (teams.isEmpty()) {
                sender.sendMessage("§cNo teams have been created yet!");
                return true;
            }

            sender.sendMessage("§6§m--------------------------------------------------");
            sender.sendMessage("§e§l         ★ POLAR MONEY SMP TEAMS ★");
            sender.sendMessage("§6§m--------------------------------------------------");
            for (Team team : teams) {
                Player cap = Bukkit.getPlayer(team.getCaptain());
                String capName = (cap != null) ? cap.getName() : me.moneysmp.util.PlayerNames.getOrShort(team.getCaptain()) + " §7(offline)";
                sender.sendMessage(team.getColorCode() + "• " + team.getName() +
                        " §8| §fCaptain: §e" + capName +
                        " §8| §fMembers: §a" + team.getMembers().size());
                StringBuilder roster = new StringBuilder();
                for (UUID m : team.getMembers()) {
                    if (m.equals(team.getCaptain())) continue;
                    if (roster.length() > 0) roster.append("§7, ");
                    roster.append(Bukkit.getPlayer(m) != null ? "§a" : "§7").append(me.moneysmp.util.PlayerNames.getOrShort(m));
                }
                if (roster.length() > 0) sender.sendMessage("   §8» " + roster);
            }
            sender.sendMessage("§6§m--------------------------------------------------");
            return true;
        }

        // --- /team info [teamName] ---
        if (sub.equals("info")) {
            Team targetTeam = null;
            if (args.length >= 2) {
                targetTeam = teamManager.getTeamByName(args[1]);
            } else if (sender instanceof Player player) {
                targetTeam = teamManager.getTeamByPlayer(player.getUniqueId());
            }

            if (targetTeam == null) {
                sender.sendMessage("§cTeam not found! Use /team info <teamName>");
                return true;
            }

            Player capPlayer = Bukkit.getPlayer(targetTeam.getCaptain());
            String capName = (capPlayer != null) ? "§a" + capPlayer.getName() : "§7" + me.moneysmp.util.PlayerNames.getOrShort(targetTeam.getCaptain()) + " (offline)";
            int draftPurse = creditManager.getDraftCredits(targetTeam.getCaptain());
            int maxDraft = plugin != null ? plugin.getConfig().getInt("starting-draft-credits", 300) : 300;

            sender.sendMessage("§6§m--------------------------------------------------");
            sender.sendMessage("§6Team: " + targetTeam.getColorCode() + "§l" + targetTeam.getName());
            sender.sendMessage("§fCaptain: §e★ " + capName);
            sender.sendMessage("§fDraft Purse: §a" + draftPurse + " / " + maxDraft + " Credits");
            sender.sendMessage("§fMembers (" + targetTeam.getMembers().size() + "):");

            for (UUID mUuid : targetTeam.getMembers()) {
                Player mPlayer = Bukkit.getPlayer(mUuid);
                String mName = (mPlayer != null) ? "§a" + mPlayer.getName() : "§7" + me.moneysmp.util.PlayerNames.getOrShort(mUuid);
                PlayerTier tier = tierManager.getTier(mUuid);
                String elimStatus = (eliminationManager != null && eliminationManager.isEliminated(mUuid)) ? " §c[ELIMINATED]" : "";
                sender.sendMessage(" §8- " + tier.getPrefix(targetTeam.getColorCode()) + " " + mName + elimStatus + " §7(" + creditManager.getGameCredits(mUuid) + " Credits)");
            }
            sender.sendMessage("§6§m--------------------------------------------------");
            return true;
        }

        // --- /team rename <newName> ---
        if (sub.equals("rename")) {
            if (!(sender instanceof Player captain)) {
                sender.sendMessage("Only players can rename teams.");
                return true;
            }

            Team team = teamManager.getTeamByPlayer(captain.getUniqueId());
            if (team == null || !team.isCaptain(captain.getUniqueId())) {
                captain.sendMessage("§cOnly team captains can rename their team!");
                return true;
            }

            if (args.length < 2) {
                captain.sendMessage("§cUsage: /team rename <newName>");
                return true;
            }

            String oldName = team.getName();
            String newName = args[1];

            if (teamManager.teamExists(newName)) {
                captain.sendMessage("§cA team with the name '" + newName + "' already exists!");
                return true;
            }

            teamManager.renameTeam(team, newName);
            Bukkit.broadcastMessage("§6[Polar Money SMP] Captain " + captain.getName() + " renamed " + oldName + " to §a" + newName + "§6!");
            triggerCloudSync();
            return true;
        }

        // Admin subcommands below
        if (!sender.hasPermission("moneysmp.admin")) {
            sender.sendMessage("§cOnly server admins can run this team command!");
            return true;
        }

        // --- /team create <teamName> <captain> ---
        if (sub.equals("create")) {
            if (args.length < 3) {
                sender.sendMessage("§cUsage: /team create <teamName> <captain>");
                return true;
            }
            String teamName = args[1];
            if (createTeamProblem(sender, teamName)) return true;

            // Captain can be online, offline or someone who has never joined (Mojang lookup runs off the main thread).
            me.moneysmp.util.PlayerLookup.resolve(plugin, args[2], result -> {
                if (!result.found()) { sender.sendMessage(me.moneysmp.util.PlayerLookup.failMessage(result, args[2])); return; }
                createTeam(sender, teamName, result.uuid(), result.name() != null ? result.name() : args[2]);
            });
        } else if (sub.equals("remove")) {
            if (args.length < 2) {
                sender.sendMessage("§cUsage: /team remove <player>");
                return true;
            }

            // Works for offline players too: find them among team members by name.
            UUID targetId = null;
            String targetName = args[1];
            Player online = Bukkit.getPlayerExact(args[1]);
            if (online != null) { targetId = online.getUniqueId(); targetName = online.getName(); }
            else {
                targetId = findMember(args[1]);
                if (targetId != null) targetName = me.moneysmp.util.PlayerNames.getOrShort(targetId);
            }
            if (targetId == null) {
                sender.sendMessage("§c" + args[1] + " isn't on any team. Check the spelling with /team info <team>.");
                return true;
            }

            Team team = teamManager.getTeamByPlayer(targetId);
            if (team == null) {
                sender.sendMessage("§c" + targetName + " is not currently in any team.");
                return true;
            }

            // Removing a temp sub would lose the spot of the player who is away.
            me.moneysmp.managers.SubManager.TempSub filling = subs.bySub(targetId);
            if (filling != null && (args.length < 3 || !args[2].equalsIgnoreCase("confirm"))) {
                String away = me.moneysmp.util.PlayerNames.getOrShort(filling.original());
                sender.sendMessage("§c" + targetName + " is a temp sub for " + away + " - removing them loses " + away + "'s spot and credits too.");
                sender.sendMessage("§7To bring " + away + " back use §e/team tempsub end " + away + "§7. To really remove, type §c/team remove " + targetName + " confirm");
                return true;
            }

            if (team.isCaptain(targetId)) {
                if (args.length < 3 || !args[2].equalsIgnoreCase("confirm")) {
                    sender.sendMessage("§c" + targetName + " is the captain of " + team.getName() + " - removing them DISBANDS the whole team.");
                    sender.sendMessage("§7To replace a captain use §e/team sub " + targetName + " <newPlayer>§7. To really disband, type §c/team remove " + targetName + " confirm");
                    return true;
                }
                teamManager.disbandTeam(team);
                sender.sendMessage("§aCaptain " + targetName + " removed. Team " + team.getName() + " was disbanded.");
            } else {
                teamManager.removePlayerFromTeam(targetId);
                tierManager.removeTier(targetId);
                sender.sendMessage("§aRemoved " + targetName + " from " + team.getName() + (online == null ? " §7(they were offline)" : "") + "§a!");
                sender.sendMessage("§7Their credits no longer count for " + team.getName() + ". To keep them for the team, use §e/team sub§7 instead.");
            }
            subs.prune();
            if (plugin instanceof me.moneysmp.MoneySMP smp && smp.getDataManager() != null) smp.getDataManager().saveData();
            triggerCloudSync();
        } else if (sub.equals("sub") || sub.equals("swap") || sub.equals("substitute")) {
            substitute(sender, args);
        } else if (sub.equals("tempsub") || sub.equals("daysub")) {
            tempSub(sender, args);
        } else if (sub.equals("disband")) {
            if (args.length < 2) {
                sender.sendMessage("§cUsage: /team disband <teamName>");
                return true;
            }

            String teamName = args[1];
            Team team = teamManager.getTeamByName(teamName);
            if (team == null) {
                sender.sendMessage("§cTeam '" + teamName + "' not found!");
                return true;
            }

            teamManager.disbandTeam(team);
            subs.prune();
            sender.sendMessage("§aSuccessfully disbanded team " + teamName + "!");
            triggerCloudSync();
        } else {
            sendHelp(sender);
        }
        return true;
    }

    /**
     * /team sub <oldPlayer> <newPlayer>
     * The new player takes the old player's exact spot: same team, tier, Game Credits, kills and deaths
     * (and captain role + draft purse if the old player was captain). The old player is removed completely.
     * Works while the old player is offline. Team totals don't change. Saves straight away.
     */
    private void substitute(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage("§cUsage: /team sub <player leaving> <player coming in>");
            sender.sendMessage("§7The new player keeps the old player's team, tier, credits, kills and deaths. Works if the old player is offline.");
            return;
        }
        String busy = subs.busyReason();
        if (busy != null) {
            sender.sendMessage("§cYou can't sub players while " + busy + ". Do it before or after.");
            return;
        }

        if (findMember(args[1]) == null) {
            sender.sendMessage("§c" + args[1] + " isn't on any team. Check the spelling with /team info <team>.");
            return;
        }
        // New player: online, offline or never joined (Mojang lookup runs off the main thread).
        me.moneysmp.util.PlayerLookup.resolve(plugin, args[2], result -> {
            if (!result.found()) { sender.sendMessage(me.moneysmp.util.PlayerLookup.failMessage(result, args[2])); return; }
            doSubstitute(sender, args[1], result.uuid(), result.name() != null ? result.name() : args[2]);
        });
    }

    /** Checks the team name and team limit for /team create. Returns true (and tells the sender) if it can't be made. */
    private boolean createTeamProblem(CommandSender sender, String teamName) {
        if (teamManager.teamExists(teamName)) {
            sender.sendMessage("§cA team named '" + teamName + "' already exists!");
            return true;
        }
        int maxTeams = plugin != null ? plugin.getConfig().getInt("max-teams", 4) : 4;
        if (teamManager.getTeams().size() >= maxTeams) {
            sender.sendMessage("§cThere are already " + maxTeams + " teams (max-teams in config.yml).");
            return true;
        }
        return false;
    }

    /**
     * Makes the team with this captain. Works for captains who have never joined: they're saved by UUID
     * (with their name), so they show in /team list and on the website now, and are captain when they first join.
     */
    private void createTeam(CommandSender sender, String teamName, UUID captainId, String captainName) {
        // Check again: things may have changed while we were asking Mojang.
        if (createTeamProblem(sender, teamName)) return;
        Team current = teamManager.getTeamByPlayer(captainId);
        if (current != null) {
            sender.sendMessage("§c" + captainName + " is already on " + current.getName() + "! Remove them first.");
            return;
        }

        int draftCredits = plugin != null ? plugin.getConfig().getInt("starting-draft-credits", 300) : 300;
        int gameCredits = plugin != null ? plugin.getConfig().getInt("starting-game-credits", 100) : 100;

        teamManager.createTeam(teamName, captainId);
        tierManager.setTier(captainId, PlayerTier.CAPTAIN);
        creditManager.setDraftCredits(captainId, draftCredits);
        creditManager.setGameCredits(captainId, gameCredits);

        boolean online = Bukkit.getPlayer(captainId) != null;
        sender.sendMessage("§aTeam " + teamName + " created with Captain " + captainName +
                " (" + draftCredits + " Draft / " + gameCredits + " Game Credits)!"
                + (online ? "" : " §7(" + captainName + " isn't online - they'll be captain when they join.)"));
        if (plugin instanceof me.moneysmp.MoneySMP smp) {
            if (smp.getDataManager() != null) smp.getDataManager().saveData();
            if (smp.getDisplayManager() != null) smp.getDisplayManager().updateAllDisplays();
        }
        triggerCloudSync();
    }

    /** Finds a team member by name (works for offline and never-joined players). */
    private UUID findMember(String name) {
        for (Team t : teamManager.getTeams()) {
            for (UUID m : t.getMembers()) {
                String n = me.moneysmp.util.PlayerNames.get(m);
                if (n != null && n.equalsIgnoreCase(name)) return m;
            }
        }
        return null;
    }

    private void doSubstitute(CommandSender sender, String oldInput, UUID newId, String newName) {
        // Look the old player up again: things may have changed while we were asking Mojang.
        UUID oldId = findMember(oldInput);
        if (oldId == null) {
            sender.sendMessage("§c" + oldInput + " isn't on any team any more.");
            return;
        }
        String oldName = me.moneysmp.util.PlayerNames.getOrShort(oldId);
        String problem = swapProblem(oldId, newId, newName);
        if (problem != null) { sender.sendMessage(problem); return; }
        me.moneysmp.managers.SubManager.TempSub wasTemp = subs.bySub(oldId);

        me.moneysmp.managers.SubManager.Swap swap = subs.swap(oldId, newId);
        saveAndSync();

        Team team = swap.team();
        Bukkit.broadcastMessage("§6§l[SUB] " + team.getColorCode() + newName + " §ereplaces " + team.getColorCode() + oldName
                + " §eon " + team.getColorCode() + team.getName() + (swap.captain() ? " §6as Captain" : "") + "§e!");
        sendSwapDetails(sender, swap, oldName, newName);
        if (wasTemp != null && !wasTemp.original().equals(newId)) {
            sender.sendMessage("§7(" + oldName + " was a temp sub for " + me.moneysmp.util.PlayerNames.getOrShort(wasTemp.original()) + ". "
                    + newName + " fills in for them now, " + subs.describeEnd(wasTemp.endsAt(), System.currentTimeMillis()) + ".)");
        }
        Player oldOnline = Bukkit.getPlayer(oldId);
        if (oldOnline != null) oldOnline.sendMessage("§eYou've been subbed out of " + team.getName() + " by an admin.");
        Player newOnline = Bukkit.getPlayer(newId);
        if (newOnline != null) newOnline.sendMessage("§aYou've been subbed into " + team.getColorCode() + team.getName() + "§a! You take over " + oldName + "'s spot.");
    }

    /** Why these two can't be swapped, ready to send, or null if they can. */
    private String swapProblem(UUID oldId, UUID newId, String newName) {
        if (newId.equals(oldId)) return "§cThat's the same player.";
        String busy = subs.busyReason();
        if (busy != null) return "§cYou can't sub players while " + busy + ". Do it before or after.";
        Team current = teamManager.getTeamByPlayer(newId);
        if (current != null) return "§c" + newName + " is already on " + current.getName() + ". Remove them first.";
        me.moneysmp.managers.SubManager.TempSub away = subs.byOriginal(newId);
        if (away != null && !away.sub().equals(oldId)) {
            return "§c" + newName + " is away and has a temp sub (" + me.moneysmp.util.PlayerNames.getOrShort(away.sub())
                    + "). End that first: /team tempsub end " + newName;
        }
        return null;
    }

    private void sendSwapDetails(CommandSender sender, me.moneysmp.managers.SubManager.Swap s, String oldName, String newName) {
        sender.sendMessage("§aDone. " + newName + " now has " + oldName + "'s spot: tier " + s.tier().name() + ", " + s.game()
                + " Game Credits, " + s.kills() + " kills, " + s.deaths() + " deaths" + (s.captain() ? ", captain + " + s.draft() + " draft purse" : "") + ".");
        if (s.replacedCredits() >= 0) {
            sender.sendMessage("§7(" + newName + " had " + s.replacedCredits() + " credits of their own from before - those were replaced, so the team total stays the same.)");
        }
    }

    private void saveAndSync() {
        if (plugin instanceof me.moneysmp.MoneySMP smp) {
            if (smp.getDataManager() != null) smp.getDataManager().saveData();
            if (smp.getDisplayManager() != null) smp.getDisplayManager().updateAllDisplays();
        }
        triggerCloudSync();
    }

    /**
     * /team tempsub <player away> <sub> [today|2d|3h|manual], /team tempsub end <player>, /team tempsub list
     * Same swap as /team sub, but the first player gets the spot back by themselves when the time is up.
     */
    private void tempSub(CommandSender sender, String[] args) {
        long now = System.currentTimeMillis();
        if (args.length == 1 || (args.length == 2 && !args[1].equalsIgnoreCase("list"))) {
            sender.sendMessage("§e/team tempsub <player away> <sub> [time] §7- fill in for someone, then swap back by itself");
            sender.sendMessage("§7   time: §ftoday §7(default), §f2d §7(today and tomorrow), §f3h§7, §f90m§7, or §fmanual §7(until you end it)");
            sender.sendMessage("§e/team tempsub end <player> §7- bring them back now");
            sender.sendMessage("§e/team tempsub list §7- who is filling in for who");
            return;
        }
        if (args[1].equalsIgnoreCase("list")) {
            if (subs.all().isEmpty()) { sender.sendMessage("§7Nobody has a temp sub right now."); return; }
            sender.sendMessage("§6§l[Temp subs]");
            for (me.moneysmp.managers.SubManager.TempSub t : subs.all()) {
                Team team = teamManager.getTeamByPlayer(t.sub());
                sender.sendMessage("§e" + me.moneysmp.util.PlayerNames.getOrShort(t.sub()) + " §7is filling in for §f" + me.moneysmp.util.PlayerNames.getOrShort(t.original())
                        + (team == null ? "" : " §7on " + team.getColorCode() + team.getName()) + "§7, " + subs.describeEnd(t.endsAt(), now));
            }
            return;
        }
        if (args[1].equalsIgnoreCase("end") || args[1].equalsIgnoreCase("stop")) {
            // Either name works: the player who is away, or the sub.
            for (me.moneysmp.managers.SubManager.TempSub t : subs.all()) {
                if (!args[2].equalsIgnoreCase(me.moneysmp.util.PlayerNames.getOrShort(t.original())) && !args[2].equalsIgnoreCase(me.moneysmp.util.PlayerNames.getOrShort(t.sub()))) continue;
                String busy = subs.busyReason();
                if (busy != null) { sender.sendMessage("§cYou can't sub players while " + busy + ". Do it before or after."); return; }
                String problem = subs.end(t);
                if (problem != null) saveAndSync();
                sender.sendMessage(problem == null ? "§aDone. " + me.moneysmp.util.PlayerNames.getOrShort(t.original()) + " has their spot back." : "§c" + problem);
                return;
            }
            sender.sendMessage("§c" + args[2] + " doesn't have a temp sub and isn't one. See /team tempsub list.");
            return;
        }

        long endsAt = subs.parseEnd(args.length >= 4 ? args[3] : null, now);
        if (endsAt < 0) { sender.sendMessage("§cI don't know the time '" + args[3] + "'. Use today, 2d, 3h, 90m or manual."); return; }
        if (findMember(args[1]) == null) {
            sender.sendMessage("§c" + args[1] + " isn't on any team. Check the spelling with /team info <team>.");
            return;
        }
        me.moneysmp.util.PlayerLookup.resolve(plugin, args[2], result -> {
            if (!result.found()) { sender.sendMessage(me.moneysmp.util.PlayerLookup.failMessage(result, args[2])); return; }
            UUID outId = findMember(args[1]);
            if (outId == null) { sender.sendMessage("§c" + args[1] + " isn't on any team any more."); return; }
            UUID inId = result.uuid();
            String inName = result.name() != null ? result.name() : args[2];
            String problem = swapProblem(outId, inId, inName);
            if (problem != null) { sender.sendMessage(problem); return; }
            me.moneysmp.managers.SubManager.TempSub current = subs.bySub(outId);
            if (current != null && current.original().equals(inId)) { // bringing the first player back
                subs.end(current);
                sender.sendMessage("§aDone. " + inName + " has their spot back.");
                return;
            }
            String outName = me.moneysmp.util.PlayerNames.getOrShort(outId);
            String awayName = current != null ? me.moneysmp.util.PlayerNames.getOrShort(current.original()) : outName;
            me.moneysmp.managers.SubManager.Swap swap = subs.start(outId, inId, endsAt);
            saveAndSync();
            Team team = swap.team();
            String until = subs.describeEnd(endsAt, now);
            Bukkit.broadcastMessage("§6§l[TEMP SUB] " + team.getColorCode() + inName + " §eis filling in for " + team.getColorCode() + awayName
                    + " §eon " + team.getColorCode() + team.getName() + (swap.captain() ? " §6as Captain" : "") + "§e, " + until + ".");
            sendSwapDetails(sender, swap, outName, inName);
            sender.sendMessage(endsAt > 0 ? "§7" + awayName + " gets the spot back by themselves. To do it sooner: §f/team tempsub end " + awayName
                    : "§7To bring " + awayName + " back: §f/team tempsub end " + awayName);
            Player outOnline = Bukkit.getPlayer(outId);
            if (outOnline != null) outOnline.sendMessage("§e" + inName + " is playing in your spot " + until + ".");
            Player inOnline = Bukkit.getPlayer(inId);
            if (inOnline != null) inOnline.sendMessage("§aYou're filling in for " + awayName + " on " + team.getColorCode() + team.getName() + "§a, " + until + ".");
        });
    }

    private void triggerCloudSync() {
        if (plugin instanceof me.moneysmp.MoneySMP smp && smp.getWebServerManager() != null) {
            smp.getWebServerManager().requestPush();
        }
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage("§6§l[Polar Money SMP Team Commands]");
        sender.sendMessage("§e/team list §7- View all registered tournament teams");
        sender.sendMessage("§e/team info [team] §7- View team roster, tiers, and credits");
        sender.sendMessage("§e/team rename <newName> §7- Captain only: Rename your team");
        if (sender.hasPermission("moneysmp.admin")) {
            sender.sendMessage("§c/team create <name> <captain> §7- Create new team");
            sender.sendMessage("§c/team remove <player> §7- Remove member or disband if captain");
            sender.sendMessage("§c/team sub <old> <new> §7- Swap a player out (works offline); new player keeps their spot, credits and stats");
            sender.sendMessage("§c/team tempsub <away> <sub> [today|2d|3h] §7- Fill in for someone, then swap back by itself (also end, list)");
            sender.sendMessage("§c/team disband <name> §7- Disband an existing team");
        }
    }
}
