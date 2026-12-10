package me.abo9kr.aslac;

import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;

import java.util.*;

public final class PlayerData {
    record Snapshot(long time, BoundingBox box) {}

    final Map<String, Integer> vl = new HashMap<>();
    final Map<String, Long> lastAlert = new HashMap<>();
    final Map<String, Double> buffers = new HashMap<>();
    final Deque<Snapshot> history = new ArrayDeque<>();

    boolean hasPos, hasRot;
    double x, y, z, lastDy, lastSpeed;
    float yaw, pitch, lastYaw, lastPitch, deltaYaw, maxRecentTurn;
    long lastTurnTime;

    int airTicks, speedCount;
    double speedSum, speedAllowed;

    long exemptUntil, fireworkAt, glideUntil, momentumUntil;

    long lastAttack;
    int swings, hits, constantRot, lockHits;
    final Deque<Double> intervals = new ArrayDeque<>();
    final Map<Integer, Long> recentTargets = new HashMap<>();

    void exempt(long ms) {
        exemptUntil = Math.max(exemptUntil, System.currentTimeMillis() + ms);
    }

    void record(Player p) {
        long now = System.currentTimeMillis();
        history.addLast(new Snapshot(now, p.getBoundingBox()));
        while (!history.isEmpty() && now - history.peekFirst().time() > 1200) history.removeFirst();
    }

    boolean buffer(String key, double max) {
        double v = buffers.merge(key, 1.0, Double::sum);
        if (v < max) return false;
        buffers.put(key, max / 2);
        return true;
    }

    void relax(String key, double amount) {
        buffers.computeIfPresent(key, (k, v) -> Math.max(0, v - amount));
    }
}
