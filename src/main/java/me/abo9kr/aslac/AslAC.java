package me.abo9kr.aslac;

import com.github.retrooper.packetevents.PacketEvents;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.geysermc.floodgate.api.FloodgateApi;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class AslAC extends JavaPlugin {
    private final Map<UUID, PlayerData> data = new ConcurrentHashMap<>();
    private final Set<UUID> muted = new HashSet<>();
    private boolean floodgate;
    private int seconds;
    public BotCheck bot;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        floodgate = Bukkit.getPluginManager().isPluginEnabled("floodgate");
        bot = new BotCheck(this);
        CombatCheck combat = new CombatCheck(this);
        MovementCheck movement = new MovementCheck(this);
        Bukkit.getPluginManager().registerEvents(new BukkitEvents(this), this);
        PacketEvents.getAPI().getEventManager().registerListener(new Packets(this, movement, combat));
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) data(p).record(p);
        }, 1L, 1L);
        Bukkit.getScheduler().runTaskTimer(this, this::decay, 20L, 20L);
    }

    private void decay() {
        if (++seconds < getConfig().getInt("vl-decay-seconds", 60)) return;
        seconds = 0;
        data.values().forEach(d -> d.vl.replaceAll((k, v) -> Math.max(0, v - 1)));
    }

    public PlayerData data(Player p) {
        return data.computeIfAbsent(p.getUniqueId(), k -> new PlayerData());
    }

    public void remove(Player p) {
        data.remove(p.getUniqueId());
        muted.remove(p.getUniqueId());
    }

    public boolean isBedrock(Player p) {
        return floodgate && FloodgateApi.getInstance().isFloodgatePlayer(p.getUniqueId());
    }

    public boolean active(Player p, String check) {
        if (!p.isOnline() || p.hasPermission("aslac.bypass")) return false;
        if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) return false;
        if (p.getPing() > getConfig().getInt("max-ping", 600)) return false;
        if (!getConfig().getBoolean("checks." + check + ".enabled", true)) return false;
        return !isBedrock(p) || getConfig().getBoolean("checks." + check + ".bedrock", false);
    }

    public double num(String path) {
        return getConfig().getDouble("checks." + path);
    }

    public void flag(Player p, String check, String info) {
        PlayerData d = data(p);
        int vl = d.vl.merge(check, 1, Integer::sum);
        long now = System.currentTimeMillis();
        if (now - d.lastAlert.getOrDefault(check, 0L) < getConfig().getLong("alert-cooldown-ms")) return;
        d.lastAlert.put(check, now);
        String msg = getConfig().getString("alert-format", "{player} {check} {vl}")
                .replace("{player}", p.getName())
                .replace("{bedrock}", isBedrock(p) ? " [Bedrock]" : "")
                .replace("{check}", check)
                .replace("{vl}", String.valueOf(vl))
                .replace("{ping}", String.valueOf(p.getPing()))
                .replace("{info}", info);
        var component = LegacyComponentSerializer.legacyAmpersand().deserialize(msg);
        for (Player staff : Bukkit.getOnlinePlayers()) {
            if (staff.hasPermission("aslac.alerts") && !muted.contains(staff.getUniqueId())) {
                staff.sendMessage(component);
            }
        }
        if (getConfig().getBoolean("console-alerts")) Bukkit.getConsoleSender().sendMessage(component);
    }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] args) {
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";
        if (sub.equals("reload")) {
            if (!s.hasPermission("aslac.reload")) { s.sendMessage("§cNo permission"); return true; }
            reloadConfig();
            s.sendMessage("§a[AslAC] Config reloaded");
        } else if (sub.equals("alerts") && s instanceof Player p) {
            if (!p.hasPermission("aslac.alerts")) { p.sendMessage("§cNo permission"); return true; }
            boolean off = muted.add(p.getUniqueId());
            if (!off) muted.remove(p.getUniqueId());
            p.sendMessage(off ? "§c[AslAC] Alerts disabled" : "§a[AslAC] Alerts enabled");
        } else {
            s.sendMessage("§e/aslac reload §7| §e/aslac alerts");
        }
        return true;
    }
}
