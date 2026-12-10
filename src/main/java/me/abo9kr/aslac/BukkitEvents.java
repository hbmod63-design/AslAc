package me.abo9kr.aslac;

import com.destroystokyo.paper.event.player.PlayerElytraBoostEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;

public final class BukkitEvents implements Listener {
    private final AslAC plugin;

    BukkitEvents(AslAC plugin) { this.plugin = plugin; }

    @EventHandler
    public void join(PlayerJoinEvent e) { plugin.data(e.getPlayer()).exempt(3000); }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        plugin.bot.remove(e.getPlayer());
        plugin.remove(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent e) { reset(e.getPlayer()); }

    @EventHandler
    public void respawn(PlayerRespawnEvent e) { reset(e.getPlayer()); }

    @EventHandler
    public void world(PlayerChangedWorldEvent e) {
        plugin.bot.remove(e.getPlayer());
        plugin.data(e.getPlayer()).history.clear();
        reset(e.getPlayer());
    }

    private void reset(Player p) {
        PlayerData d = plugin.data(p);
        d.hasPos = false;
        d.exempt(1500 + p.getPing());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void velocity(PlayerVelocityEvent e) {
        long ms = 800 + (long) (e.getVelocity().length() * 800) + e.getPlayer().getPing();
        plugin.data(e.getPlayer()).exempt(ms);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void damaged(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p) plugin.data(p).exempt(800 + p.getPing());
    }

    @EventHandler
    public void riptide(PlayerRiptideEvent e) { plugin.data(e.getPlayer()).exempt(4000); }

    @EventHandler(ignoreCancelled = true)
    public void boost(PlayerElytraBoostEvent e) {
        plugin.data(e.getPlayer()).fireworkAt = System.currentTimeMillis();
    }

    @EventHandler
    public void death(PlayerDeathEvent e) {
        Player killer = e.getEntity().getKiller();
        if (killer != null && killer != e.getEntity()) plugin.bot.spawn(killer, e.getEntity());
    }
}
