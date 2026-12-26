package me.moneysmp.commands;

import me.moneysmp.managers.DataManager;
import me.moneysmp.managers.EventManager;
import me.moneysmp.managers.PhaseManager;
import me.moneysmp.managers.SMPGuiManager;
import me.moneysmp.models.SMPPhase;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public class SMPCommand implements CommandExecutor {
    private final JavaPlugin plugin;
    private final PhaseManager phaseManager;
    private final EventManager eventManager;
    private final DataManager dataManager;
    private final SMPGuiManager smpGuiManager;

    public SMPCommand(JavaPlugin plugin, PhaseManager phaseManager, EventManager eventManager,
                      DataManager dataManager, SMPGuiManager smpGuiManager) {
        this.plugin = plugin;
        this.phaseManager = phaseManager;
        this.eventManager = eventManager;
        this.dataManager = dataManager;
        this.smpGuiManager = smpGuiManager;
    }

    /** /smp subcommands that reset data or change config - Owners (and ops/console) only. */
    private static boolean isOwnerOnly(String sub) {
        String s = sub.toLowerCase();
        return s.equals("reset") || s.equals("reload") || s.equals("setip") || s.equals("setaddress");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        // /smp version - shows which plugin version the server is running.
        if (args.length >= 1 && (args[0].equalsIgnoreCase("version") || args[0].equalsIgnoreCase("ver"))) {
            sender.sendMessage("§6§l[Polar Money SMP] §eRunning version §f" + plugin.getPluginMeta().getVersion()
                    + " §7(see CHANGELOG.md for what changed)");
            return true;
        }

        if (!sender.hasPermission("moneysmp.admin")) {
            sender.sendMessage("§cAdmin only!");
            return true;
        }

        // Owner-only: reset data and change config. Admins can do everything else in /smp.
        if (args.length >= 1 && isOwnerOnly(args[0]) && !sender.hasPermission(me.moneysmp.managers.RankManager.OWNER_PERMISSION)) {
            sender.sendMessage("§cOnly Owners can do that (reset data or change config).");
            return true;
        }

        // Open Control Panel GUI if no arguments or /smp gui
        if (args.length == 0 || (args.length == 1 && args[0].equalsIgnoreCase("gui"))) {
            if (sender instanceof Player player) {
                if (smpGuiManager != null) {
                    smpGuiManager.openControlPanel(player);
                }
            } else {
                sender.sendMessage("§cOnly players can open the GUI. Usage: /smp phase <phase> | /smp reload | /smp save");
            }
            return true;
        }

        if (args[0].equalsIgnoreCase("reload")) {
            if (plugin != null) {
                plugin.reloadConfig();
            }
            sender.sendMessage("§a[Polar Money SMP] Configuration reloaded successfully!");
            return true;
        }

        if (args[0].equalsIgnoreCase("save")) {
            if (dataManager != null) {
                sender.sendMessage(dataManager.saveData()
                        ? "§a[Polar Money SMP] All tournament data successfully saved to data.yml!"
                        : "§e[Polar Money SMP] Not saved over data.yml: it was just changed by hand (it loads in a few seconds) or can't be read. Check the console.");
            }
            return true;
        }

        if (args[0].equalsIgnoreCase("sync")) {
            if (!(plugin instanceof me.moneysmp.MoneySMP smp) || smp.getWebServerManager() == null) {
                sender.sendMessage("§c[Polar Money SMP] Website sync is not active!");
                return true;
            }
            sender.sendMessage("§e[Polar Money SMP] Pushing live tournament standings to the website...");
            sender.sendMessage(smp.getWebServerManager().hasNtfyToken()
                    ? "§7ntfy access token: §aset §7(your ntfy account's limits apply)"
                    : "§7ntfy access token: §cnot set §7(free limit: 250 updates a day). Add it to config.yml under web-sync.ntfy-token, then /smp reload.");
            smp.getWebServerManager().forcePush(result ->
                    org.bukkit.Bukkit.getScheduler().runTask(plugin, () ->
                            sender.sendMessage((result.startsWith("Website updated") ? "§a" : "§c") + "[Polar Money SMP] " + result)));
            return true;
        }

        if (args[0].equalsIgnoreCase("setip") || args[0].equalsIgnoreCase("setaddress")) {
            if (args.length < 2) {
                sender.sendMessage("§eCurrent server address on the website: §f"
                        + plugin.getConfig().getString("server-address", "(not set)"));
                sender.sendMessage("§cUsage: /smp setip <address>   e.g. /smp setip play.example.net");
                return true;
            }
            String address = args[1].trim().replaceFirst("^https?://", "");
            if (!address.matches("[A-Za-z0-9.:\\-]{3,100}")) {
                sender.sendMessage("§cThat doesn't look like a server address (letters, numbers, dots, dashes and :port only).");
                return true;
            }
            plugin.getConfig().set("server-address", address);
            plugin.saveConfig();
            sender.sendMessage("§a[Polar Money SMP] Server address set to §f" + address + "§a. The website updates in a few seconds.");
            if (plugin instanceof me.moneysmp.MoneySMP smp && smp.getWebServerManager() != null) {
                smp.getWebServerManager().requestPush();
            }
            return true;
        }

        if (args[0].equalsIgnoreCase("webkey")) {
            if (!(plugin instanceof me.moneysmp.MoneySMP smp) || smp.getWebServerManager() == null
                    || smp.getWebServerManager().getPublicKey() == null) {
                sender.sendMessage("§c[Polar Money SMP] No website signing key is loaded. Check the console for errors.");
                return true;
            }
            String key = smp.getWebServerManager().getPublicKey();
            sender.sendMessage("§6[Polar Money SMP] Website public key §7(goes in the website's src/config.ts):");
            if (sender instanceof Player player) {
                net.md_5.bungee.api.chat.TextComponent comp = new net.md_5.bungee.api.chat.TextComponent("§e" + key);
                comp.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(
                        net.md_5.bungee.api.chat.ClickEvent.Action.COPY_TO_CLIPBOARD, key));
                player.spigot().sendMessage(comp);
                sender.sendMessage("§7(Click the key to copy it.)");
            } else {
                sender.sendMessage(key);
            }
            sender.sendMessage("§7Last sync result: §f" + smp.getWebServerManager().getLastResult());
            return true;
        }

        if (args[0].equalsIgnoreCase("reset")) {
            if (args.length >= 2 && args[1].equalsIgnoreCase("confirm")) {
                if (plugin instanceof me.moneysmp.MoneySMP smp) {
                    smp.resetTournament(sender);
                }
            } else {
                sender.sendMessage("§c§l[RESET WARNING] §eAre you sure you want to completely reset the tournament?");
                sender.sendMessage("§7• All players will be set to Survival at spawn.");
                sender.sendMessage("§7• All eliminations cleared & all players revived.");
                sender.sendMessage("§7• All teams disbanded, player tiers reset, credits restored to starting defaults.");
                sender.sendMessage("§7• All events stopped and saved data wiped clean.");
                sender.sendMessage("§cType §f/smp reset confirm §cor Shift-Click the TNT in §f/smp §cto confirm!");
            }
            return true;
        }

        if (args.length >= 2 && args[0].equalsIgnoreCase("phase")) {
            try {
                SMPPhase phase = SMPPhase.valueOf(args[1].toUpperCase());
                phaseManager.setPhase(phase);
            } catch (IllegalArgumentException e) {
                sender.sendMessage("§cInvalid phase! Choose: draft, grace, pvp, finale");
            }
            return true;
        }

        sender.sendMessage("§cUsage:\n/smp (opens GUI)\n/smp phase <draft|grace|pvp|finale>\n/smp reset [confirm]\n/smp reload\n/smp save\n/smp sync\n/smp webkey\n/smp setip <address>");
        return true;
    }
}
