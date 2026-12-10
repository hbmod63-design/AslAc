package me.abo9kr.aslac;

import com.destroystokyo.paper.profile.ProfileProperty;
import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.player.GameMode;
import com.github.retrooper.packetevents.protocol.player.TextureProperty;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.protocol.world.Location;
import com.github.retrooper.packetevents.util.Vector3d;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class BotCheck {
    private record Bot(int id, UUID uuid) {}

    private final AslAC plugin;
    private final Map<UUID, Bot> bots = new HashMap<>();

    BotCheck(AslAC plugin) { this.plugin = plugin; }

    void spawn(Player killer, Player victim) {
        if (!plugin.active(killer, "bot")) return;
        if (ThreadLocalRandom.current().nextDouble() > plugin.num("bot.chance")) return;
        remove(killer);

        Player model = victim;
        if ("random".equalsIgnoreCase(plugin.getConfig().getString("checks.bot.skin"))) {
            List<Player> others = new ArrayList<>(Bukkit.getOnlinePlayers());
            others.remove(killer);
            if (!others.isEmpty()) model = others.get(ThreadLocalRandom.current().nextInt(others.size()));
        }
        List<TextureProperty> textures = new ArrayList<>();
        for (ProfileProperty pp : model.getPlayerProfile().getProperties()) {
            textures.add(new TextureProperty(pp.getName(), pp.getValue(), pp.getSignature()));
        }

        Bot bot = new Bot(ThreadLocalRandom.current().nextInt(1_500_000_000, 2_000_000_000), UUID.randomUUID());
        org.bukkit.Location at = killer.getLocation();
        Vector dir = at.getDirection().setY(0);
        if (dir.lengthSquared() < 0.01) dir = new Vector(1, 0, 0);
        dir.normalize().multiply(plugin.num("bot.distance"));
        boolean behind = "behind".equalsIgnoreCase(plugin.getConfig().getString("checks.bot.position"));
        if (behind) dir.multiply(-1);
        float yaw = behind ? at.getYaw() : at.getYaw() + 180;

        send(killer, new WrapperPlayServerPlayerInfoUpdate(
                EnumSet.of(WrapperPlayServerPlayerInfoUpdate.Action.ADD_PLAYER),
                List.of(new WrapperPlayServerPlayerInfoUpdate.PlayerInfo(
                        new UserProfile(bot.uuid(), model.getName(), textures),
                        false, 50, GameMode.SURVIVAL, null, null))));
        send(killer, new WrapperPlayServerSpawnEntity(bot.id(), bot.uuid(), EntityTypes.PLAYER,
                new Location(at.getX() + dir.getX(), at.getY(), at.getZ() + dir.getZ(), yaw, 0),
                yaw, 0, new Vector3d(0, 0, 0)));
        send(killer, new WrapperPlayServerEntityMetadata(bot.id(),
                List.of(new EntityData(17, EntityDataTypes.BYTE, (byte) 127))));
        bots.put(killer.getUniqueId(), bot);

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (bot.equals(bots.get(killer.getUniqueId()))) remove(killer);
        }, (long) plugin.num("bot.duration-ticks"));
    }

    boolean hit(Player p, int entityId) {
        Bot bot = bots.get(p.getUniqueId());
        if (bot == null || bot.id() != entityId) return false;
        plugin.flag(p, "bot", "hit a fake player (TriggerBot/KillAura)");
        remove(p);
        return true;
    }

    void remove(Player p) {
        Bot bot = bots.remove(p.getUniqueId());
        if (bot == null || !p.isOnline()) return;
        send(p, new WrapperPlayServerDestroyEntities(bot.id()));
        send(p, new WrapperPlayServerPlayerInfoRemove(bot.uuid()));
    }

    private void send(Player p, PacketWrapper<?> packet) {
        PacketEvents.getAPI().getPlayerManager().sendPacket(p, packet);
    }
}
