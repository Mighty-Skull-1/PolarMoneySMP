package me.moneysmp.listeners;

import me.moneysmp.managers.SubManager;
import me.moneysmp.util.PlayerNames;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/** Tells a player who joins that they have a temp sub, or that they are one. */
public class SubListener implements Listener {
    private final SubManager subs;

    public SubListener(SubManager subs) { this.subs = subs; }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        long now = System.currentTimeMillis();
        SubManager.TempSub away = subs.byOriginal(event.getPlayer().getUniqueId());
        if (away != null) {
            event.getPlayer().sendMessage("§e[SUB] §f" + PlayerNames.getOrShort(away.sub()) + " §eis playing in your spot "
                    + subs.describeEnd(away.endsAt(), now) + ". Here early? Ask an admin to bring you back.");
        }
        SubManager.TempSub filling = subs.bySub(event.getPlayer().getUniqueId());
        if (filling != null) {
            event.getPlayer().sendMessage("§e[SUB] You're filling in for §f" + PlayerNames.getOrShort(filling.original()) + " §e"
                    + subs.describeEnd(filling.endsAt(), now) + ".");
        }
    }
}
