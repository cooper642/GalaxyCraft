package dev.galaxycraft.teleport;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.combat.SafeZoneListener;
import dev.galaxycraft.planets.Planet;
import dev.galaxycraft.util.Text;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.ComponentBuilder;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Homes (/sethome, /home, /homes, /delhome) and teleport requests (/tpa, /tpahere, /tpaccept, /tpdeny).
 * Every teleport has a short warm-up that's cancelled if you move or get hurt.
 */
@SuppressWarnings("deprecation")
public class Teleports implements Listener, TabExecutor {

    /** A pending /tpa or /tpahere. */
    record Request(UUID from, boolean here, long time) {}

    private final GalaxyCraft plugin;
    private final File file;
    private final YamlConfiguration homes;
    private final Map<UUID, Map<UUID, Request>> requests = new HashMap<>(); // target -> (sender -> request)
    private final Map<UUID, BukkitTask> warmups = new HashMap<>();
    private final Map<UUID, Location> warmupStart = new HashMap<>();

    public Teleports(GalaxyCraft plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "homes.yml");
        this.homes = YamlConfiguration.loadConfiguration(file);
    }

    private int maxHomes(Player p) {
        if (p.hasPermission("galaxycraft.admin")) return Math.max(plugin.getConfig().getInt("homes.max", 3), 20);
        return plugin.getConfig().getInt("homes.max", 3);
    }

    private int warmupSeconds() { return Math.max(0, plugin.getConfig().getInt("teleport.warmup-seconds", 3)); }
    private long timeoutMs() { return plugin.getConfig().getLong("teleport.tpa-timeout-seconds", 60) * 1000L; }

    // ------------------------------------------------------------------ commands

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            Text.msg(sender, "&cOnly players can use this.");
            return true;
        }
        switch (cmd.getName().toLowerCase()) {
            case "sethome" -> setHome(p, args.length > 0 ? args[0] : "home");
            case "home" -> home(p, args.length > 0 ? args[0] : null);
            case "delhome" -> delHome(p, args.length > 0 ? args[0] : "home");
            case "homes" -> listHomes(p);
            case "tpa" -> request(p, args, false);
            case "tpahere" -> request(p, args, true);
            case "tpaccept" -> accept(p, args.length > 0 ? args[0] : null);
            case "tpdeny" -> deny(p, args.length > 0 ? args[0] : null);
        }
        return true;
    }

    // ------------------------------------------------------------------ homes

    private ConfigurationSection homesOf(Player p) {
        ConfigurationSection s = homes.getConfigurationSection(p.getUniqueId().toString());
        return s == null ? homes.createSection(p.getUniqueId().toString()) : s;
    }

    private void saveHomes() {
        try {
            homes.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save homes.yml: " + ex.getMessage());
        }
    }

    private void setHome(Player p, String rawName) {
        String name = rawName.toLowerCase().replaceAll("[^a-z0-9_-]", "");
        if (name.isEmpty() || name.length() > 16) {
            Text.msg(p, "&cHome names can only use letters, numbers, - and _ (max 16).");
            return;
        }
        if (plugin.station() != null && plugin.station().isStationWorld(p.getWorld())) {
            Text.msg(p, "&cYou can't set a home on the Galaxy Station. &7Use /station to come back here.");
            return;
        }
        ConfigurationSection s = homesOf(p);
        if (!s.contains(name) && s.getKeys(false).size() >= maxHomes(p)) {
            Text.msg(p, "&cYou already have " + maxHomes(p) + " homes (the max). &7Delete one with /delhome <name>.");
            return;
        }
        Location l = p.getLocation();
        s.set(name + ".world", l.getWorld().getName());
        s.set(name + ".x", l.getX());
        s.set(name + ".y", l.getY());
        s.set(name + ".z", l.getZ());
        s.set(name + ".yaw", (double) l.getYaw());
        s.set(name + ".pitch", (double) l.getPitch());
        saveHomes();
        Planet planet = plugin.planets().byWorld(l.getWorld());
        Text.msg(p, "&aHome &e" + name + " &aset" + (planet != null ? " on " + Text.c(planet.display()) : "") + "&a! &7Use /home"
                + (name.equals("home") ? "" : " " + name) + " to come back.");
        p.playSound(l, Sound.BLOCK_RESPAWN_ANCHOR_CHARGE, 0.7f, 1.4f);
    }

    private void home(Player p, String rawName) {
        ConfigurationSection s = homesOf(p);
        List<String> names = new ArrayList<>(s.getKeys(false));
        if (names.isEmpty()) {
            Text.msg(p, "&cYou don't have a home yet. &7Stand somewhere and type /sethome.");
            return;
        }
        String name = rawName == null ? (names.contains("home") ? "home" : names.get(0)) : rawName.toLowerCase();
        if (!s.contains(name)) {
            Text.msg(p, "&cNo home called '" + name + "'. &7Your homes: &f" + String.join(", ", names));
            return;
        }
        String worldName = s.getString(name + ".world");
        World w = Bukkit.getWorld(worldName);
        Planet planet = null;
        for (Planet pl : plugin.planets().all()) if (pl.worldName().equals(worldName)) planet = pl;
        if (planet != null && !plugin.admin().planetOn(planet.id()) && !p.hasPermission("galaxycraft.admin")) {
            Text.msg(p, "&cThat home is on " + Text.c(planet.display()) + "&c, which is closed right now.");
            return;
        }
        if (w == null && planet != null) w = plugin.planets().loadWorld(planet); // planet worlds load on demand
        if (w == null) {
            Text.msg(p, "&cThat home's world isn't available right now.");
            return;
        }
        Location dest = new Location(w, s.getDouble(name + ".x"), s.getDouble(name + ".y"), s.getDouble(name + ".z"),
                (float) s.getDouble(name + ".yaw"), (float) s.getDouble(name + ".pitch"));
        teleportWithWarmup(p, () -> dest, "home &e" + name);
    }

    private void delHome(Player p, String rawName) {
        String name = rawName.toLowerCase();
        ConfigurationSection s = homesOf(p);
        if (!s.contains(name)) {
            Text.msg(p, "&cNo home called '" + name + "'.");
            return;
        }
        s.set(name, null);
        saveHomes();
        Text.msg(p, "Deleted home &e" + name + "&7.");
    }

    private void listHomes(Player p) {
        ConfigurationSection s = homesOf(p);
        List<String> names = new ArrayList<>(s.getKeys(false));
        Text.msg(p, "&dYour homes &7(" + names.size() + "/" + maxHomes(p) + "):");
        if (names.isEmpty()) p.sendMessage(Text.c("  &7None yet. Stand somewhere and type &e/sethome [name]"));
        for (String n : names) {
            String world = s.getString(n + ".world", "?");
            Planet planet = null;
            for (Planet pl : plugin.planets().all()) if (pl.worldName().equals(world)) planet = pl;
            TextComponent line = new TextComponent(Text.c("  &e" + n + " &8- " + (planet != null ? planet.display() : "&7" + world)
                    + " &8(" + (int) s.getDouble(n + ".x") + ", " + (int) s.getDouble(n + ".y") + ", " + (int) s.getDouble(n + ".z") + ") "));
            TextComponent go = new TextComponent(Text.c("&a[GO]"));
            go.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/home " + n));
            p.spigot().sendMessage(new ComponentBuilder().append(line).append(go).create());
        }
    }

    // ------------------------------------------------------------------ teleport requests

    private void request(Player p, String[] args, boolean here) {
        if (args.length == 0) {
            Text.msg(p, "&cUsage: /" + (here ? "tpahere" : "tpa") + " <player>");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            Text.msg(p, "&cThat player isn't online.");
            return;
        }
        if (target.equals(p)) {
            Text.msg(p, "&cYou can't teleport to yourself.");
            return;
        }
        Map<UUID, Request> forTarget = requests.computeIfAbsent(target.getUniqueId(), k -> new HashMap<>());
        forTarget.put(p.getUniqueId(), new Request(p.getUniqueId(), here, System.currentTimeMillis()));
        Text.msg(p, "Teleport request sent to &e" + target.getName() + "&7. It expires in " + (timeoutMs() / 1000) + "s.");

        String ask = here ? "&e" + p.getName() + " &7wants &ayou &7to teleport to &athem&7. "
                : "&e" + p.getName() + " &7wants to teleport to &ayou&7. ";
        TextComponent msg = new TextComponent(Text.c(Text.PREFIX + ask));
        TextComponent yes = new TextComponent(Text.c("&a&l[ACCEPT]"));
        yes.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/tpaccept " + p.getName()));
        TextComponent no = new TextComponent(Text.c("&c&l[DENY]"));
        no.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/tpdeny " + p.getName()));
        target.spigot().sendMessage(new ComponentBuilder().append(msg).append(yes).append(new TextComponent(" ")).append(no).create());
        target.playSound(target.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.8f);
    }

    /** Finds the request to answer: from the named player, or the newest one. */
    private Request find(Player target, String fromName) {
        Map<UUID, Request> m = requests.get(target.getUniqueId());
        if (m == null || m.isEmpty()) return null;
        m.values().removeIf(r -> System.currentTimeMillis() - r.time() > timeoutMs());
        if (fromName != null) {
            Player from = Bukkit.getPlayerExact(fromName);
            return from == null ? null : m.get(from.getUniqueId());
        }
        Request newest = null;
        for (Request r : m.values()) if (newest == null || r.time() > newest.time()) newest = r;
        return newest;
    }

    private void accept(Player target, String fromName) {
        Request r = find(target, fromName);
        if (r == null) {
            Text.msg(target, "&cNo teleport request to accept (they expire after " + (timeoutMs() / 1000) + "s).");
            return;
        }
        requests.get(target.getUniqueId()).remove(r.from());
        Player from = Bukkit.getPlayer(r.from());
        if (from == null) {
            Text.msg(target, "&cThat player went offline.");
            return;
        }
        // Whoever is moving goes to whoever is staying.
        Player mover = r.here() ? target : from;
        Player stayer = r.here() ? from : target;
        Planet destPlanet = plugin.planets().byWorld(stayer.getWorld());
        if (destPlanet != null && !plugin.admin().planetOn(destPlanet.id()) && !mover.hasPermission("galaxycraft.admin")) {
            Text.msg(target, "&cCan't teleport there: " + Text.c(destPlanet.display()) + " &cis closed.");
            Text.msg(from, "&cCan't teleport there: " + Text.c(destPlanet.display()) + " &cis closed.");
            return;
        }
        Text.msg(target, "&aAccepted " + from.getName() + "'s request.");
        Text.msg(from, "&a" + target.getName() + " accepted your request.");
        teleportWithWarmup(mover, () -> stayer.isOnline() ? stayer.getLocation() : null, "&e" + stayer.getName());
    }

    private void deny(Player target, String fromName) {
        Request r = find(target, fromName);
        if (r == null) {
            Text.msg(target, "&cNo teleport request to deny.");
            return;
        }
        requests.get(target.getUniqueId()).remove(r.from());
        Text.msg(target, "Request denied.");
        Player from = Bukkit.getPlayer(r.from());
        if (from != null) Text.msg(from, "&c" + target.getName() + " denied your teleport request.");
    }

    // ------------------------------------------------------------------ warm-up

    private void teleportWithWarmup(Player p, java.util.function.Supplier<Location> dest, String what) {
        if (SafeZoneListener.blockIfInCombat(plugin, p)) return;
        cancelWarmup(p, null);
        int secs = p.hasPermission("galaxycraft.admin") ? 0 : warmupSeconds();
        Runnable go = () -> {
            warmups.remove(p.getUniqueId());
            warmupStart.remove(p.getUniqueId());
            if (!p.isOnline()) return;
            Location l = dest.get();
            if (l == null) {
                Text.msg(p, "&cTeleport cancelled: the other player went offline.");
                return;
            }
            if (SafeZoneListener.blockIfInCombat(plugin, p)) return;
            if (p.isInsideVehicle()) p.leaveVehicle();
            p.getWorld().spawnParticle(Particle.PORTAL, p.getLocation().add(0, 1, 0), 60, 0.4, 0.8, 0.4, 0.5);
            if (p.teleport(l)) {
                p.playSound(l, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.2f);
                Text.msg(p, "Teleported to " + what + "&7.");
            } else {
                Text.msg(p, "&cTeleport failed - try again.");
            }
        };
        if (secs <= 0) {
            go.run();
            return;
        }
        Text.msg(p, "Teleporting to " + what + " &7in " + secs + "s... &8(don't move)");
        warmupStart.put(p.getUniqueId(), p.getLocation().clone());
        warmups.put(p.getUniqueId(), Bukkit.getScheduler().runTaskLater(plugin, go, secs * 20L));
    }

    private void cancelWarmup(Player p, String reason) {
        BukkitTask t = warmups.remove(p.getUniqueId());
        warmupStart.remove(p.getUniqueId());
        if (t != null) {
            t.cancel();
            if (reason != null) Text.msg(p, "&cTeleport cancelled: " + reason + ".");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location start = warmupStart.get(e.getPlayer().getUniqueId());
        if (start == null || e.getTo() == null) return;
        if (start.getWorld() != e.getTo().getWorld() || start.distanceSquared(e.getTo()) > 0.5 * 0.5) {
            cancelWarmup(e.getPlayer(), "you moved");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && warmups.containsKey(p.getUniqueId())) cancelWarmup(p, "you got hurt");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        cancelWarmup(e.getPlayer(), null);
        requests.remove(e.getPlayer().getUniqueId());
        for (Map<UUID, Request> m : requests.values()) m.remove(e.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ tab completion

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (!(sender instanceof Player p) || args.length != 1) return out;
        String c = cmd.getName().toLowerCase();
        if (c.equals("home") || c.equals("delhome") || c.equals("sethome")) {
            out.addAll(homesOf(p).getKeys(false));
        } else {
            for (Player o : Bukkit.getOnlinePlayers()) if (!o.equals(p)) out.add(o.getName());
        }
        String last = args[0].toLowerCase();
        out.removeIf(s -> !s.toLowerCase().startsWith(last));
        return out;
    }
}
