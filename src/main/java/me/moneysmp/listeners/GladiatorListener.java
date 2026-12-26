package me.moneysmp.listeners;

import me.moneysmp.managers.GladiatorManager;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

/** Gladiator fights: knock-outs instead of deaths, the frozen countdown, and leaving or coming back mid-fight. */
public class GladiatorListener implements Listener {
    private final GladiatorManager glad;

    public GladiatorListener(GladiatorManager glad) { this.glad = glad; }

    /** A fighter who would die is knocked out instead: the death is cancelled, so nothing drops. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        if (!glad.isStanding(p.getUniqueId())) return;
        Player killer = p.getKiller();
        // Belt and braces: even if another plugin un-cancels the death, they keep everything.
        e.setKeepInventory(true);
        e.getDrops().clear();
        e.setKeepLevel(true);
        e.setDroppedExp(0);
        e.setCancelled(true);
        glad.knockOut(p.getUniqueId(), killer != null && !killer.equals(p) ? "beaten by " + killer.getName() : null);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && glad.isSafe(p.getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (!glad.isFrozen(e.getPlayer().getUniqueId())) return;
        Location from = e.getFrom(), to = e.getTo();
        if (from.getX() == to.getX() && from.getZ() == to.getZ()) return;   // looking around and landing is fine
        Location stay = to.clone();
        stay.setX(from.getX());
        stay.setZ(from.getZ());
        e.setTo(stay);
    }

    @EventHandler(ignoreCancelled = true)
    public void onThrow(ProjectileLaunchEvent e) {
        if (e.getEntity().getShooter() instanceof Player p && glad.isFrozen(p.getUniqueId())) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { glad.knockOut(e.getPlayer().getUniqueId(), "logged out"); }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { glad.handleReturn(e.getPlayer()); }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) { glad.handleReturn(e.getPlayer()); }
}
