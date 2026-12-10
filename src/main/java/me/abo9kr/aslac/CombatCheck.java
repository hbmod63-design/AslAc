package me.abo9kr.aslac;

import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

public final class CombatCheck {
    private final AslAC plugin;

    CombatCheck(AslAC plugin) { this.plugin = plugin; }

    void rotation(Player p, float yaw, float pitch) {
        PlayerData d = plugin.data(p);
        if (!d.hasRot) { d.yaw = yaw; d.pitch = pitch; d.hasRot = true; }
        d.lastYaw = d.yaw; d.lastPitch = d.pitch;
        d.yaw = yaw; d.pitch = pitch;
        float delta = Math.abs(wrap(yaw - d.lastYaw));
        long now = System.currentTimeMillis();
        if (now - d.lastTurnTime > 300) d.maxRecentTurn = 0;
        if (delta >= d.maxRecentTurn) { d.maxRecentTurn = delta; d.lastTurnTime = now; }

        boolean fighting = now - d.lastAttack < 2000;
        if (fighting && delta > 2 && Math.abs(delta - d.deltaYaw) < 0.001f) {
            if (++d.constantRot >= plugin.num("aim.constant-samples") && plugin.active(p, "aim")) {
                plugin.flag(p, "aim", String.format("constant %.3f", delta));
                d.constantRot = 0;
            }
        } else d.constantRot = 0;
        d.deltaYaw = delta;
    }

    void attack(Player p, int entityId, long nanos) {
        Entity target = SpigotConversionUtil.getEntityById(p.getWorld(), entityId);
        if (target == null || target == p) return;
        PlayerData d = plugin.data(p);
        timing(p, d, nanos);
        d.lastAttack = System.currentTimeMillis();
        multiTarget(p, d, entityId);
        if (!(target instanceof Player victim)) return;
        float oldYaw = d.yaw, oldPitch = d.pitch;
        // Wait one tick so the rotation belonging to this hit has arrived
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && victim.isOnline() && victim.getWorld() == p.getWorld()) {
                analyse(p, victim, oldYaw, oldPitch);
            }
        }, 1L);
    }

    private void timing(Player p, PlayerData d, long nanos) {
        d.hits++;
        double ms = nanos / 1_000_000.0;
        double previous = d.buffers.getOrDefault("lastHit", -1.0);
        d.buffers.put("lastHit", ms);
        if (previous < 0) return;
        double gap = ms - previous;
        if (gap > 2000) { d.intervals.clear(); d.hits = 1; d.swings = 0; return; }
        d.intervals.addLast(gap);
        if (d.intervals.size() < plugin.num("timing.samples")) return;
        double mean = d.intervals.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double dev = Math.sqrt(d.intervals.stream().mapToDouble(v -> (v - mean) * (v - mean)).average().orElse(0));
        boolean noMiss = d.swings <= d.hits;
        if (noMiss && dev < plugin.num("timing.max-deviation-ms") && plugin.active(p, "timing")) {
            plugin.flag(p, "timing", String.format("avg=%.0fms dev=%.1f", mean, dev));
        }
        d.intervals.clear();
        d.hits = 0;
        d.swings = 0;
    }

    private void multiTarget(Player p, PlayerData d, int id) {
        long now = System.currentTimeMillis();
        long window = (long) plugin.num("killaura.multi-window-ms");
        d.recentTargets.put(id, now);
        d.recentTargets.values().removeIf(t -> now - t > window);
        if (d.recentTargets.size() >= plugin.num("killaura.multi-targets") && plugin.active(p, "killaura")) {
            plugin.flag(p, "killaura", "targets=" + d.recentTargets.size());
            d.recentTargets.clear();
        }
    }

    private void analyse(Player p, Player victim, float oldYaw, float oldPitch) {
        PlayerData d = plugin.data(p);
        if (!d.hasRot) return;
        Location eye = p.getEyeLocation();
        if (d.hasPos) { eye.setX(d.x); eye.setY(d.y + p.getEyeHeight()); eye.setZ(d.z); }
        Vector from = eye.toVector();

        // Lag compensation: check every position the attacker may have seen
        long since = System.currentTimeMillis() - p.getPing() - 300;
        List<BoundingBox> boxes = new ArrayList<>();
        for (PlayerData.Snapshot s : plugin.data(victim).history) {
            if (s.time() >= since) boxes.add(s.box());
        }
        boxes.add(victim.getBoundingBox());

        Vector[] looks = {
                direction(d.yaw, d.pitch), direction(oldYaw, oldPitch), direction(d.lastYaw, d.lastPitch)
        };
        double expand = plugin.num("hitbox.expand");
        double best = Double.MAX_VALUE, bestAngle = 180;
        boolean onTarget = false;
        for (BoundingBox box : boxes) {
            double cx = Math.clamp(from.getX(), box.getMinX(), box.getMaxX());
            double cy = Math.clamp(from.getY(), box.getMinY(), box.getMaxY());
            double cz = Math.clamp(from.getZ(), box.getMinZ(), box.getMaxZ());
            best = Math.min(best, from.distance(new Vector(cx, cy, cz)));
            Vector toCenter = box.getCenter().subtract(from);
            BoundingBox big = box.clone().expand(expand);
            for (Vector look : looks) {
                if (big.contains(from) || big.rayTrace(from, look, 7) != null) onTarget = true;
                if (toCenter.lengthSquared() > 0) {
                    bestAngle = Math.min(bestAngle, Math.toDegrees(look.angle(toCenter)));
                }
            }
        }

        AttributeInstance a = p.getAttribute(Attribute.PLAYER_ENTITY_INTERACTION_RANGE);
        double max = (a == null ? 3.0 : a.getValue()) + plugin.num("reach.tolerance");
        if (plugin.active(p, "reach")) {
            if (best > max) {
                if (d.buffer("reach", plugin.num("reach.buffer"))) {
                    plugin.flag(p, "reach", String.format("%.2f > %.2f", best, max));
                }
            } else d.relax("reach", 0.2);
        }
        if (plugin.active(p, "hitbox")) {
            if (!onTarget) {
                if (d.buffer("hitbox", plugin.num("hitbox.buffer"))) {
                    plugin.flag(p, "hitbox", String.format("angle=%.1f", bestAngle));
                }
            } else d.relax("hitbox", 0.25);
        }
        wall(p, d, eye, victim);
        aim(p, d, victim, bestAngle);
        elytraTarget(p, d, bestAngle);
    }

    private void wall(Player p, PlayerData d, Location eye, Player victim) {
        if (!plugin.active(p, "killaura")) return;
        Location base = victim.getLocation();
        double h = victim.getHeight();
        for (double off : new double[]{0.1, h / 2, h - 0.1}) {
            Vector dir = base.clone().add(0, off, 0).toVector().subtract(eye.toVector());
            double len = dir.length();
            if (len < 0.5 || p.getWorld().rayTraceBlocks(eye, dir.normalize(), len, FluidCollisionMode.NEVER, true) == null) {
                d.relax("wall", 0.25);
                return;
            }
        }
        if (d.buffer("wall", plugin.num("killaura.wall-buffer"))) plugin.flag(p, "killaura", "through wall");
    }

    private void aim(Player p, PlayerData d, Player victim, double angle) {
        if (!plugin.active(p, "aim")) return;
        boolean moving = victim.isSprinting() || !victim.isOnGround();
        if (moving && angle < plugin.num("aim.lock-degrees")) {
            if (++d.lockHits >= plugin.num("aim.lock-hits")) {
                plugin.flag(p, "aim", String.format("lock %.2f", angle));
                d.lockHits = 0;
            }
        } else if (angle > plugin.num("aim.lock-degrees") * 3) d.lockHits = Math.max(0, d.lockHits - 2);
        if (d.maxRecentTurn > plugin.num("aim.snap-degrees") && angle < plugin.num("aim.lock-degrees")) {
            if (d.buffer("snap", plugin.num("aim.buffer"))) {
                plugin.flag(p, "aim", String.format("snap %.0f", d.maxRecentTurn));
            }
        } else d.relax("snap", 0.1);
    }

    private void elytraTarget(Player p, PlayerData d, double angle) {
        if (!p.isGliding() || d.lastSpeed < plugin.num("elytratarget.min-speed")
                || !plugin.active(p, "elytratarget")) return;
        if (System.currentTimeMillis() - d.fireworkAt > plugin.num("elytratarget.firework-window-ms")) return;
        boolean turned = d.maxRecentTurn > plugin.num("elytratarget.turn-degrees");
        if (angle < plugin.num("elytratarget.lock-degrees") || turned) {
            if (d.buffer("elytratarget", plugin.num("elytratarget.buffer"))) {
                plugin.flag(p, "elytratarget", String.format("speed=%.2f turn=%.0f", d.lastSpeed, d.maxRecentTurn));
            }
        } else d.relax("elytratarget", 0.5);
    }

    private static Vector direction(float yaw, float pitch) {
        return new Location(null, 0, 0, 0, yaw, pitch).getDirection();
    }

    private static float wrap(float a) {
        a %= 360;
        if (a >= 180) a -= 360;
        if (a < -180) a += 360;
        return a;
    }
}
