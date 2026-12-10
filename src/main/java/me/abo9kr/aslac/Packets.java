package me.abo9kr.aslac;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.world.Location;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientInteractEntity;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerFlying;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

public final class Packets extends PacketListenerAbstract {
    private final AslAC plugin;
    private final MovementCheck movement;
    private final CombatCheck combat;

    Packets(AslAC plugin, MovementCheck movement, CombatCheck combat) {
        this.plugin = plugin;
        this.movement = movement;
        this.combat = combat;
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return;
        long time = System.nanoTime();
        if (WrapperPlayClientPlayerFlying.isFlying(e.getPacketType())) {
            WrapperPlayClientPlayerFlying w = new WrapperPlayClientPlayerFlying(e);
            boolean pos = w.hasPositionChanged(), rot = w.hasRotationChanged();
            Location l = w.getLocation();
            double x = l.getX(), y = l.getY(), z = l.getZ();
            float yaw = l.getYaw(), pitch = l.getPitch();
            run(p, () -> {
                if (rot) combat.rotation(p, yaw, pitch);
                if (pos) movement.move(p, x, y, z);
            });
        } else if (e.getPacketType() == PacketType.Play.Client.INTERACT_ENTITY) {
            WrapperPlayClientInteractEntity w = new WrapperPlayClientInteractEntity(e);
            if (w.getAction() != WrapperPlayClientInteractEntity.InteractAction.ATTACK) return;
            int id = w.getEntityId();
            run(p, () -> {
                if (!plugin.bot.hit(p, id)) combat.attack(p, id, time);
            });
        } else if (e.getPacketType() == PacketType.Play.Client.ANIMATION) {
            run(p, () -> plugin.data(p).swings++);
        }
    }

    private void run(Player p, Runnable r) {
        if (!plugin.isEnabled()) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) r.run();
        });
    }
}
