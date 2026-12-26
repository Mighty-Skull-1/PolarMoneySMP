package me.moneysmp.commands;

import me.moneysmp.managers.GladiatorManager;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** /gladiator (or /glad): set the arena, start a picked or random fight, call one off. */
public class GladiatorCommand implements CommandExecutor {
    private final GladiatorManager glad;

    public GladiatorCommand(GladiatorManager glad) { this.glad = glad; }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length > 0 ? args[0].toLowerCase() : "help";
        switch (sub) {
            case "set" -> {
                if (!(sender instanceof Player p)) { sender.sendMessage("§cStand on the spot and run this in-game."); return true; }
                String which = args.length > 1 ? args[1].toLowerCase() : "";
                if (!which.equals("a") && !which.equals("b")) { sender.sendMessage("§cUsage: /gladiator set a   or   /gladiator set b"); return true; }
                glad.setSpot(which, p.getLocation());
                sender.sendMessage("§a[Gladiator] Side " + which.toUpperCase() + " saved where you're standing, facing the way you're looking.");
            }
            case "fight" -> {
                List<Player> a = new ArrayList<>(), b = new ArrayList<>();
                boolean second = false;
                for (int i = 1; i < args.length; i++) {
                    if (args[i].equalsIgnoreCase("vs") || args[i].equalsIgnoreCase("v")) { second = true; continue; }
                    Player p = Bukkit.getPlayerExact(args[i]);
                    if (p == null) { sender.sendMessage("§c" + args[i] + " isn't online."); return true; }
                    (second ? b : a).add(p);
                }
                if (!second || a.isEmpty() || b.isEmpty()) {
                    sender.sendMessage("§cUsage: /gladiator fight <player> vs <player>");
                    sender.sendMessage("§cFor a 2v2: /gladiator fight <player> <player> vs <player> <player>");
                    return true;
                }
                tell(sender, glad.start(a, b));
            }
            case "random" -> {
                int size = 1;
                boolean sTier = false;
                for (int i = 1; i < args.length; i++) {
                    if (args[i].equalsIgnoreCase("s")) sTier = true;
                    else if (args[i].matches("([1-4])([vV]\\1)?")) size = args[i].charAt(0) - '0';
                    else { sender.sendMessage("§cUsage: /gladiator random <1v1|2v2|3v3|4v4> [s]"); return true; }
                }
                tell(sender, glad.startRandom(size, sTier));
            }
            case "out" -> {
                Player p = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : null;
                if (p == null || !glad.isStanding(p.getUniqueId())) { sender.sendMessage("§cUsage: /gladiator out <player in the fight>"); return true; }
                glad.knockOut(p.getUniqueId(), "taken out by an admin");
            }
            case "stop", "cancel" -> {
                if (!glad.stop(true)) sender.sendMessage("§cNo gladiator fight is running.");
            }
            case "status" -> glad.sendStatus(sender);
            default -> {
                sender.sendMessage("§6§lGladiator §7(S only fights S, A to D can be mixed)");
                sender.sendMessage("§e/gladiator set a §7and §e/gladiator set b §7- save the two sides of the arena");
                sender.sendMessage("§e/gladiator fight <player> vs <player> §7- you pick (add more names for 2v2 up to 4v4)");
                sender.sendMessage("§e/gladiator random <1v1|2v2|3v3|4v4> §7- random A to D fight");
                sender.sendMessage("§e/gladiator random <1v1|2v2> s §7- random S tier fight");
                sender.sendMessage("§e/gladiator out <player> §7- take someone out (AFK)");
                sender.sendMessage("§e/gladiator stop §7- call the fight off, no credits");
                sender.sendMessage("§e/gladiator status §7- arena and current fight");
            }
        }
        return true;
    }

    private static void tell(CommandSender s, String error) { if (error != null) s.sendMessage("§c" + error); }
}
