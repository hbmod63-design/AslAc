package me.abo9kr.aslac;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.potion.PotionEffectType;

public final class MovementCheck {
    private final AslAC plugin;

    MovementCheck(AslAC plugin) { this.plugin = plugin; }

    void move(Player p, double x, double y, double z) {
        PlayerData d = plugin.data(p);
        if (!d.hasPos) {
            d.x = x; d.y = y; d.z = z; d.hasPos = true;
            d.airTicks = 0; d.lastDy = 0;
            return;
        }
        double dx = x - d.x, dy = y - d.y, dz = z - d.z;
        double h = Math.hypot(dx, dz);
        double lastDy = d.lastDy;
        d.x = x; d.y = y; d.z = z; d.lastDy = dy;
        long now = System.currentTimeMillis();

        if (p.isGliding()) {
            elytra(p, d, h, dy, now);
            d.glideUntil = now + (long) plugin.num("elytra.grace-ms");
            d.momentumUntil = now + (long) plugin.num("elytra.momentum-max-ms");
            d.airTicks = 0;
            resetSpeed(d);
            return;
        }

        World w = p.getWorld();
        if (!w.isChunkLoaded((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4)) return;
        Location loc = new Location(w, x, y, z);
        boolean ground = nearGround(loc);

        // Keep momentum grace after elytra and fireworks to avoid false flags
        if (ground && now > d.glideUntil) d.momentumUntil = 0;
        boolean elytraGrace = now < d.glideUntil || now < d.momentumUntil
                || now - d.fireworkAt < plugin.num("elytra.grace-ms");

        if (elytraGrace || now < d.exemptUntil || special(p, loc)) {
            d.airTicks = 0;
            resetSpeed(d);
            return;
        }
        speed(p, d, loc, h);
        fly(p, d, ground, dy, lastDy);
    }

    private void speed(Player p, PlayerData d, Location loc, double h) {
        if (!plugin.active(p, "speed")) return;
        AttributeInstance a = p.getAttribute(Attribute.GENERIC_MOVEMENT_SPEED);
        double factor = a == null ? 1 : Math.max(1, a.getValue() / 0.13);
        Material below = loc.clone().subtract(0, 0.6, 0).getBlock().getType();
        if (Tag.ICE.isTagged(below) || Tag.ICE.isTagged(loc.clone().subtract(0, 1.5, 0).getBlock().getType())) factor *= 2.0;
        if (!loc.clone().add(0, 2.1, 0).getBlock().isPassable()) factor *= 1.7;
        if (below == Material.SOUL_SAND || below == Material.SOUL_SOIL) factor *= 1.6;
        if (below == Material.SLIME_BLOCK) factor *= 1.3;
        factor *= 1 + Math.min(p.getPing(), 400) / 2000.0;
        if (plugin.isBedrock(p)) factor *= plugin.num("speed.bedrock-multiplier");

        d.speedSum += h;
        d.speedAllowed += plugin.num("speed.max-average") * factor;
        if (++d.speedCount < plugin.num("speed.samples")) return;
        if (d.speedSum > d.speedAllowed) {
            plugin.flag(p, "speed", String.format("%.2f/%.2f", d.speedSum / d.speedCount, d.speedAllowed / d.speedCount));
        }
        resetSpeed(d);
    }

    private void resetSpeed(PlayerData d) {
        d.speedSum = 0; d.speedAllowed = 0; d.speedCount = 0;
    }

    private void fly(Player p, PlayerData d, boolean ground, double dy, double lastDy) {
        if (ground) { d.airTicks = 0; d.relax("fly", 0.5); return; }
        if (++d.airTicks <= 5 || !plugin.active(p, "fly")) return;
        // Vanilla gravity: (last velocity - 0.08) * 0.98
        double predicted = (lastDy - 0.08) * 0.98;
        double tolerance = plugin.num(plugin.isBedrock(p) ? "fly.bedrock-tolerance" : "fly.tolerance")
                + Math.min(p.getPing(), 400) / 8000.0;
        if (dy - predicted > tolerance) {
            if (d.buffer("fly", plugin.num("fly.buffer"))) {
                plugin.flag(p, "fly", String.format("dy=%.2f air=%d", dy, d.airTicks));
            }
        } else d.relax("fly", 0.25);
    }

    private void elytra(Player p, PlayerData d, double h, double dy, long now) {
        double speed = Math.sqrt(h * h + dy * dy);
        double last = d.lastSpeed;
        d.lastSpeed = speed;
        if (now < d.exemptUntil || !plugin.active(p, "elytra")) return;
        boolean noRocket = now - d.fireworkAt > plugin.num("elytra.grace-ms");
        boolean climbing = noRocket && dy > 0.1 && speed > last + 0.02;
        if (speed > plugin.num("elytra.max-speed") || climbing) {
            if (d.buffer("elytra", plugin.num("elytra.buffer"))) {
                plugin.flag(p, "elytra", String.format("speed=%.2f dy=%.2f", speed, dy));
            }
        } else d.relax("elytra", 0.5);
    }

    private boolean special(Player p, Location loc) {
        if (p.getAllowFlight() || p.isFlying() || p.isInsideVehicle() || p.isRiptiding()) return true;
        if (p.hasPotionEffect(PotionEffectType.LEVITATION) || p.hasPotionEffect(PotionEffectType.SLOW_FALLING)
                || p.hasPotionEffect(PotionEffectType.DOLPHINS_GRACE)) return true;
        for (double y : new double[]{0, 1}) {
            Block b = loc.clone().add(0, y, 0).getBlock();
            Material m = b.getType();
            if (b.isLiquid() || Tag.CLIMBABLE.isTagged(m) || m == Material.COBWEB
                    || m == Material.POWDER_SNOW || m == Material.HONEY_BLOCK || m == Material.BUBBLE_COLUMN) return true;
        }
        return p.getNearbyEntities(1.5, 1.5, 1.5).stream().anyMatch(e -> e instanceof Boat || e instanceof Shulker);
    }

    private boolean nearGround(Location l) {
        for (double ox : new double[]{-0.35, 0, 0.35}) {
            for (double oz : new double[]{-0.35, 0, 0.35}) {
                for (double oy : new double[]{0, -0.3, -0.6}) {
                    if (!l.clone().add(ox, oy, oz).getBlock().isPassable()) return true;
                }
                Material m = l.clone().add(ox, -1.1, oz).getBlock().getType();
                if (Tag.FENCES.isTagged(m) || Tag.WALLS.isTagged(m) || Tag.FENCE_GATES.isTagged(m)) return true;
            }
        }
        return false;
    }
}
