package dev.borderreturn;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

public final class BorderReturn extends JavaPlugin implements Listener {
    private BukkitTask task;
    private BukkitTask shrinkTask;
    private File dataFile;
    private YamlConfiguration data;
    private static final ZoneId WAT = ZoneId.of("Africa/Lagos");
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("EEE d MMM yyyy HH:mm:ss 'WAT'");
    private final Set<String> worlds = new HashSet<>();
    private boolean allWorlds;
    private String message;
    private double margin;
    private final Map<UUID, Long> lastReturn = new HashMap<>();
    private long warnedSpawnOutside;

    @Override public void onEnable() {
        saveDefaultConfig();
        loadSettings();
        getServer().getPluginManager().registerEvents(this, this);
        Location s = spawn();
        getLogger().info("BorderReturn enabled. Spawn target: " + fmt(s) + "; worlds: " + (allWorlds ? "ALL" : worlds));
        for (World w : Bukkit.getWorlds()) {
            WorldBorder b = w.getWorldBorder();
            getLogger().info("Border " + w.getName() + ": size=" + (long) b.getSize() + " centre=" + (long) b.getCenter().getX() + "," + (long) b.getCenter().getZ());
        }
    }

    @Override public void onDisable() { if (task != null) task.cancel(); if (shrinkTask != null) shrinkTask.cancel(); }

    private void loadData() {
        dataFile = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
    }
    private void saveData() {
        try { data.save(dataFile); } catch (Exception e) { getLogger().warning("Could not save data.yml: " + e); }
    }
    private Instant parseAt(String at) {
        try { return OffsetDateTime.parse(at).toInstant(); } catch (Exception e) { return null; }
    }
    private static String wat(Instant i) { return i == null ? "?" : FMT.format(i.atZone(WAT)); }

    private void runShrinks() {
        ConfigurationSection sec = getConfig().getConfigurationSection("scheduled-shrinks");
        if (sec == null) return;
        Instant now = Instant.now();
        for (String id : sec.getKeys(false)) {
            ConfigurationSection e = sec.getConfigurationSection(id);
            if (e == null || data.getBoolean("done." + id + ".done", false)) continue;
            Instant at = parseAt(e.getString("at", ""));
            if (at == null) continue;
            if (now.isBefore(at)) continue;
            World w = Bukkit.getWorld(e.getString("world", "world"));
            if (w == null) { getLogger().warning("Scheduled shrink " + id + ": world " + e.getString("world") + " not loaded"); continue; }
            double width = e.getDouble("width");
            if (width < 1) { getLogger().warning("Scheduled shrink " + id + ": invalid width"); continue; }
            long dur = Math.max(0, e.getLong("duration-seconds", 0));
            WorldBorder b = w.getWorldBorder();
            double oldSize = b.getSize();
            b.setCenter(e.getDouble("center-x", 0), e.getDouble("center-z", 0));
            if (dur > 0) b.setSize(width, dur); else b.setSize(width);
            data.set("done." + id + ".done", true);
            data.set("done." + id + ".ran-at", Instant.now().toString());
            data.set("done." + id + ".from-size", oldSize);
            saveData();
            getLogger().info("Scheduled shrink " + id + " ran: " + w.getName() + " border " + (long) oldSize + " -> " + (long) width
                    + " centre " + e.getDouble("center-x", 0) + "," + e.getDouble("center-z", 0) + (dur > 0 ? " over " + dur + "s" : " (instant)")
                    + "; due " + wat(at) + ", ran " + wat(Instant.now()));
            int moved = sweep();
            getLogger().info("Scheduled shrink " + id + ": sent " + moved + " player(s) outside the border to spawn.");
            if (dur > 0) Bukkit.getScheduler().runTaskLater(this, () -> {
                int m = sweep();
                getLogger().info("Scheduled shrink " + id + " finished moving: sent " + m + " more player(s) to spawn.");
            }, dur * 20 + 20);
        }
    }

    private int sweep() {
        int moved = 0;
        for (Player p : Bukkit.getOnlinePlayers()) if (check(p)) moved++;
        return moved;
    }

    private void loadSettings() {
        reloadConfig();
        loadData();
        FileConfiguration c = getConfig();
        worlds.clear();
        for (String w : c.getStringList("worlds")) worlds.add(w.toLowerCase(Locale.ROOT));
        allWorlds = worlds.contains("*");
        message = ChatColor.translateAlternateColorCodes('&', c.getString("message", "&eYou were outside the border, so you were sent to spawn."));
        margin = Math.max(0, c.getDouble("margin", 0.0));
        long ticks = Math.max(5, Math.round(c.getDouble("check-interval-seconds", 2.0) * 20));
        if (task != null) task.cancel();
        task = Bukkit.getScheduler().runTaskTimer(this, () -> { for (Player p : Bukkit.getOnlinePlayers()) check(p); }, ticks, ticks);
        if (shrinkTask != null) shrinkTask.cancel();
        long st = Math.max(20, Math.round(c.getDouble("schedule-check-seconds", 20) * 20));
        shrinkTask = Bukkit.getScheduler().runTaskTimer(this, this::runShrinks, 100, st);
    }

    private boolean applies(World w) { return w != null && (allWorlds || worlds.contains(w.getName().toLowerCase(Locale.ROOT))); }

    public boolean outside(Location l) {
        World w = l.getWorld();
        if (w == null) return false;
        WorldBorder b = w.getWorldBorder();
        double half = b.getSize() / 2.0 - margin;
        Location c = b.getCenter();
        if (Math.abs(l.getX() - c.getX()) > half || Math.abs(l.getZ() - c.getZ()) > half) return true;
        return !b.isInside(l);
    }

    public Location spawn() {
        FileConfiguration c = getConfig();
        if (c.getBoolean("spawn-override.enabled", false)) {
            World w = Bukkit.getWorld(c.getString("spawn-override.world", "world"));
            if (w != null) return new Location(w, c.getDouble("spawn-override.x"), c.getDouble("spawn-override.y"), c.getDouble("spawn-override.z"),
                    (float) c.getDouble("spawn-override.yaw"), (float) c.getDouble("spawn-override.pitch"));
        }
        World w = Bukkit.getWorld(c.getString("spawn-world", "world"));
        if (w == null) w = Bukkit.getWorlds().get(0);
        return w.getSpawnLocation().clone().add(0.5, 0, 0.5);
    }

    /** returns true if player was sent to spawn */
    public boolean check(Player p) {
        if (p == null || !p.isOnline() || p.isDead()) return false;
        if (!applies(p.getWorld())) return false;
        if (p.hasPermission("borderreturn.bypass")) return false;
        if (!outside(p.getLocation())) return false;
        Long last = lastReturn.get(p.getUniqueId());
        if (last != null && System.currentTimeMillis() - last < 1000) return false;
        Location s = spawn();
        if (outside(s)) {
            if (System.currentTimeMillis() - warnedSpawnOutside > 60000) {
                warnedSpawnOutside = System.currentTimeMillis();
                getLogger().warning("Spawn " + fmt(s) + " is itself outside the world border! Not teleporting " + p.getName() + ".");
            }
            return false;
        }
        Location from = p.getLocation();
        if (p.isInsideVehicle()) p.leaveVehicle();
        for (Entity e : new ArrayList<>(p.getPassengers())) p.removePassenger(e);
        if (p.isGliding()) p.setGliding(false);
        p.setFallDistance(0f);
        lastReturn.put(p.getUniqueId(), System.currentTimeMillis());
        boolean ok = p.teleport(s, PlayerTeleportEvent.TeleportCause.PLUGIN);
        p.setFallDistance(0f);
        if (ok) {
            if (!message.isEmpty()) p.sendMessage(message);
            getLogger().info("Sent " + p.getName() + " to spawn (was outside border at " + fmt(from) + ")");
        } else {
            getLogger().warning("Teleport of " + p.getName() + " to spawn was cancelled by another plugin (at " + fmt(from) + ")");
        }
        return ok;
    }

    private void later(Player p, long ticks) { Bukkit.getScheduler().runTaskLater(this, () -> check(p), ticks); }

    @EventHandler(priority = EventPriority.MONITOR) public void onJoin(PlayerJoinEvent e) { later(e.getPlayer(), 5); later(e.getPlayer(), 40); }
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void onTp(PlayerTeleportEvent e) {
        if (e.getTo() != null && applies(e.getTo().getWorld()) && outside(e.getTo())) later(e.getPlayer(), 1);
    }
    @EventHandler(priority = EventPriority.MONITOR) public void onRespawn(PlayerRespawnEvent e) { later(e.getPlayer(), 2); }
    @EventHandler(priority = EventPriority.MONITOR) public void onWorld(PlayerChangedWorldEvent e) { later(e.getPlayer(), 2); }

    private static Instant parseInstant(String v) { try { return v == null ? null : Instant.parse(v); } catch (Exception e) { return null; } }

    private static String fmt(Location l) {
        return l.getWorld().getName() + " " + Math.round(l.getX()) + "," + Math.round(l.getY()) + "," + Math.round(l.getZ());
    }

    @Override public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (!s.hasPermission("borderreturn.admin")) { s.sendMessage(ChatColor.RED + "No permission."); return true; }
        String sub = a.length > 0 ? a[0].toLowerCase(Locale.ROOT) : "";
        if (sub.equals("reload")) {
            loadSettings();
            s.sendMessage(ChatColor.GREEN + "BorderReturn reloaded. Spawn: " + fmt(spawn()));
            return true;
        }
        if (sub.equals("schedule")) {
            ConfigurationSection sec = getConfig().getConfigurationSection("scheduled-shrinks");
            s.sendMessage(ChatColor.YELLOW + "Scheduled shrinks (now " + wat(Instant.now()) + "):");
            if (sec == null || sec.getKeys(false).isEmpty()) { s.sendMessage(ChatColor.GRAY + " none"); return true; }
            for (String id : sec.getKeys(false)) {
                ConfigurationSection e = sec.getConfigurationSection(id);
                if (e == null) continue;
                Instant at = parseAt(e.getString("at", ""));
                boolean done = data.getBoolean("done." + id + ".done", false);
                String st = done ? ChatColor.GREEN + "DONE (ran " + wat(parseInstant(data.getString("done." + id + ".ran-at"))) + ")"
                        : (at == null ? ChatColor.RED + "INVALID time '" + e.getString("at") + "'" : ChatColor.GOLD + "PENDING");
                s.sendMessage(ChatColor.GRAY + " " + id + ": " + e.getString("world") + " -> width " + (long) e.getDouble("width")
                        + ", centre " + e.getDouble("center-x", 0) + "," + e.getDouble("center-z", 0) + ", at " + wat(at)
                        + ", duration " + e.getLong("duration-seconds", 0) + "s - " + st);
            }
            return true;
        }
        if (sub.equals("check")) {
            s.sendMessage(ChatColor.YELLOW + "Spawn target: " + fmt(spawn()) + (outside(spawn()) ? ChatColor.RED + " (OUTSIDE BORDER!)" : ""));
            for (World w : Bukkit.getWorlds()) {
                WorldBorder b = w.getWorldBorder();
                s.sendMessage(ChatColor.GRAY + w.getName() + ": size " + (long) b.getSize() + ", centre " + Math.round(b.getCenter().getX()) + "," + Math.round(b.getCenter().getZ()) + (applies(w) ? " [checked]" : " [ignored]"));
            }
            int n = 0, moved = 0;
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (applies(p.getWorld()) && outside(p.getLocation())) {
                    n++;
                    boolean bypass = p.hasPermission("borderreturn.bypass");
                    s.sendMessage(ChatColor.GOLD + " outside: " + p.getName() + " @ " + fmt(p.getLocation()) + (bypass ? " (bypass)" : ""));
                    if (!bypass && check(p)) moved++;
                }
            }
            s.sendMessage(ChatColor.GREEN + "Players outside border: " + n + ", sent to spawn now: " + moved);
            return true;
        }
        s.sendMessage(ChatColor.YELLOW + "/" + label + " check | schedule | reload");
        return true;
    }

    @Override public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        return a.length == 1 ? Arrays.asList("check", "schedule", "reload") : Collections.emptyList();
    }
}
