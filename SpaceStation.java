package dev.galaxycraft.station;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.combat.SafeZoneListener;
import dev.galaxycraft.planets.Planet;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * The Galaxy Station: a hub floating in empty space with a launch pad for every planet.
 * New players start here, and /station brings you back.
 */
@SuppressWarnings("deprecation")
public class SpaceStation implements Listener {

    private static final int FLOOR_Y = 100;
    private static final int RADIUS = 22;
    private static final int PAD_RADIUS = 13;
    private static final Material[] PAD_BLOCKS = {
            Material.LIME_STAINED_GLASS, Material.WHITE_STAINED_GLASS, Material.RED_STAINED_GLASS,
            Material.PURPLE_STAINED_GLASS, Material.ORANGE_STAINED_GLASS, Material.BLUE_STAINED_GLASS,
            Material.YELLOW_STAINED_GLASS, Material.CYAN_STAINED_GLASS, Material.PINK_STAINED_GLASS};

    private final GalaxyCraft plugin;
    private final NamespacedKey keyDisplay;
    private final File file;
    private final Map<String, String> pads = new HashMap<>(); // "x,y,z" of pressure plate -> planet id
    private final Map<java.util.UUID, Long> padUse = new HashMap<>();
    private World world;
    /** Changes every rebuild. Floating text from any other build is old and gets removed. */
    private String buildId = "";

    public SpaceStation(GalaxyCraft plugin) {
        this.plugin = plugin;
        this.keyDisplay = new NamespacedKey(plugin, "station_display");
        this.file = new File(plugin.getDataFolder(), "station.yml");
    }

    public boolean enabled() {
        return plugin.getConfig().getBoolean("station.enabled", true);
    }

    public String worldName() {
        return plugin.getConfig().getString("station.world", "galaxy_station");
    }

    public boolean isStationWorld(World w) {
        return w != null && enabled() && w.getName().equals(worldName());
    }

    public Location spawn() {
        return world == null ? null : new Location(world, 0.5, FLOOR_Y + 1, 0.5, 0f, 0f);
    }

    // ------------------------------------------------------------------ setup

    public void load() {
        if (!enabled()) return;
        world = Bukkit.getWorld(worldName());
        if (world == null) {
            plugin.getLogger().info("Creating the Galaxy Station world...");
            world = new WorldCreator(worldName()).environment(World.Environment.NORMAL).generator(new VoidGenerator()).createWorld();
        }
        if (world == null) {
            plugin.getLogger().warning("Could not create the station world.");
            return;
        }
        world.setSpawnLocation(0, FLOOR_Y + 1, 0);
        world.setTime(18000);
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        buildId = y.getString("build-id", "");
        if (!y.getBoolean("built", false) || buildId.isEmpty()) {
            // First start, or a station from before build IDs existed: build it fresh.
            build();
        } else {
            pads.clear();
            for (String line : y.getStringList("pads")) {
                String[] p = line.split("=");
                if (p.length == 2) pads.put(p[0], p[1]);
            }
            // New planets were added (or some removed): rebuild so every planet has a launch pad.
            if (pads.size() != plugin.planets().all().size()) build();
        }
        // Entities load a moment after the world, so check again shortly for old floating text.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (world != null) removeOldLabels(world.getEntities());
        }, 60L);
    }

    /** Is this one of the station's floating text labels (from any build)? */
    private boolean isStationLabel(Entity e) {
        return e.getPersistentDataContainer().has(keyDisplay, PersistentDataType.STRING)
                || e.getPersistentDataContainer().has(keyDisplay, PersistentDataType.BYTE);
    }

    /** Removes floating text left over from earlier builds (these caused the doubled-up text). */
    private int removeOldLabels(Iterable<? extends Entity> entities) {
        int removed = 0;
        for (Entity e : entities) {
            if (!isStationLabel(e)) continue;
            String id = e.getPersistentDataContainer().get(keyDisplay, PersistentDataType.STRING);
            if (id == null || !id.equals(buildId)) {
                e.remove();
                removed++;
            }
        }
        if (removed > 0) plugin.getLogger().info("Removed " + removed + " old station label(s).");
        return removed;
    }

    /** Catches old labels in chunks that load later (e.g. when the first player arrives). */
    @EventHandler
    public void onEntitiesLoad(org.bukkit.event.world.EntitiesLoadEvent e) {
        if (isStationWorld(e.getWorld())) removeOldLabels(e.getEntities());
    }

    /** Builds (or rebuilds) the platform, launch pads and floating signs. */
    public void build() {
        if (world == null) return;
        // New build ID: every label from before this moment now counts as old and gets cleaned up,
        // even ones in chunks that aren't loaded yet (they're removed as soon as they load).
        buildId = Long.toString(System.currentTimeMillis(), 36);
        removeOldLabels(world.getEntities());
        for (int x = -RADIUS - 2; x <= RADIUS + 2; x++) {
            for (int z = -RADIUS - 2; z <= RADIUS + 2; z++) {
                for (int yy = FLOOR_Y - 1; yy <= FLOOR_Y + 4; yy++) world.getBlockAt(x, yy, z).setType(Material.AIR, false);
            }
        }

        // Floor, lights and railing
        for (int x = -RADIUS; x <= RADIUS; x++) {
            for (int z = -RADIUS; z <= RADIUS; z++) {
                double d = Math.sqrt(x * x + z * z);
                if (d > RADIUS + 0.5) continue;
                Material floor = Material.SMOOTH_QUARTZ;
                if (d > RADIUS - 0.5) floor = Material.CYAN_TERRACOTTA;
                else if (x % 5 == 0 && z % 5 == 0) floor = Material.SEA_LANTERN;
                else if (d < 3.5) floor = Material.PURPLE_STAINED_GLASS;
                world.getBlockAt(x, FLOOR_Y, z).setType(floor, false);
                world.getBlockAt(x, FLOOR_Y - 1, z).setType(Material.LIGHT_GRAY_CONCRETE, false);
                if (d > RADIUS - 0.5) world.getBlockAt(x, FLOOR_Y + 1, z).setType(Material.LIGHT_BLUE_STAINED_GLASS, false);
            }
        }
        world.getBlockAt(0, FLOOR_Y, 0).setType(Material.SEA_LANTERN, false);

        // Launch pads, one per planet, in a ring
        pads.clear();
        List<Planet> planets = new ArrayList<>(plugin.planets().all());
        for (int i = 0; i < planets.size(); i++) {
            Planet p = planets.get(i);
            double ang = (Math.PI * 2 * i) / planets.size() - Math.PI / 2;
            int cx = (int) Math.round(Math.cos(ang) * PAD_RADIUS);
            int cz = (int) Math.round(Math.sin(ang) * PAD_RADIUS);
            Material pad = PAD_BLOCKS[i % PAD_BLOCKS.length];
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) world.getBlockAt(cx + dx, FLOOR_Y, cz + dz).setType(pad, false);
            }
            world.getBlockAt(cx, FLOOR_Y, cz).setType(Material.SEA_LANTERN, false);
            world.getBlockAt(cx, FLOOR_Y + 1, cz).setType(Material.HEAVY_WEIGHTED_PRESSURE_PLATE, false);
            pads.put(cx + "," + (FLOOR_Y + 1) + "," + cz, p.id());
            label(new Location(world, cx + 0.5, FLOOR_Y + 3.2, cz + 0.5),
                    p.display() + "\n&7Step on the pad to launch");
        }
        label(new Location(world, 0.5, FLOOR_Y + 3.6, 0.5),
                "&d&lGALAXY STATION\n&7Step on a launch pad to visit a planet\n&e/station &7brings you back here");

        YamlConfiguration y = new YamlConfiguration();
        y.set("built", true);
        y.set("build-id", buildId);
        List<String> lines = new ArrayList<>();
        for (Map.Entry<String, String> e : pads.entrySet()) lines.add(e.getKey() + "=" + e.getValue());
        y.set("pads", lines);
        try {
            y.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save station.yml: " + ex.getMessage());
        }
        plugin.getLogger().info("Galaxy Station built with " + pads.size() + " launch pads.");
    }

    private void label(Location l, String text) {
        TextDisplay d = l.getWorld().spawn(l, TextDisplay.class);
        d.setText(Text.c(text));
        d.setBillboard(Display.Billboard.CENTER);
        d.setPersistent(true);
        d.getPersistentDataContainer().set(keyDisplay, PersistentDataType.STRING, buildId);
    }

    // ------------------------------------------------------------------ teleporting

    public void send(Player p) {
        if (!enabled() || world == null) {
            Text.msg(p, "&cThe Galaxy Station is offline.");
            return;
        }
        if (SafeZoneListener.blockIfInCombat(plugin, p)) return;
        if (p.isInsideVehicle()) p.leaveVehicle();
        p.teleport(spawn());
        p.playSound(spawn(), Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.2f);
        world.spawnParticle(Particle.PORTAL, spawn().clone().add(0, 1, 0), 80, 0.5, 1, 0.5, 0.5);
        p.sendTitle(Text.c("&d&lGALAXY STATION"), Text.c("&7Choose a launch pad"), 10, 40, 15);
    }

    // ------------------------------------------------------------------ events

    @EventHandler
    public void onPad(PlayerInteractEvent e) {
        if (e.getAction() != Action.PHYSICAL || e.getClickedBlock() == null) return;
        Block b = e.getClickedBlock();
        if (!isStationWorld(b.getWorld())) return;
        String planetId = pads.get(b.getX() + "," + b.getY() + "," + b.getZ());
        if (planetId == null) return;
        Planet planet = plugin.planets().get(planetId);
        if (planet == null) return;
        Player p = e.getPlayer();
        long now = System.currentTimeMillis();
        Long last = padUse.get(p.getUniqueId());
        if (last != null && now - last < 2000) return; // standing on a plate fires every tick
        padUse.put(p.getUniqueId(), now);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && isStationWorld(p.getWorld())) plugin.planets().travel(p, planet);
        });
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        if (!enabled() || world == null || e.getPlayer().hasPlayedBefore()) return;
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                p.teleport(spawn());
                Text.msg(p, "&dWelcome to GalaxyCraft! &7Step on a launch pad to explore, and try &e/galaxy &7for help.");
            }
        }, 5L);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        if (!enabled() || world == null || !plugin.getConfig().getBoolean("station.respawn-here", true)) return;
        if (e.isBedSpawn() || e.isAnchorSpawn()) return;
        e.setRespawnLocation(spawn());
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (isStationWorld(e.getBlock().getWorld()) && !e.getPlayer().hasPermission("galaxycraft.admin")) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (isStationWorld(e.getBlock().getWorld()) && !e.getPlayer().hasPermission("galaxycraft.admin")) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        if (isStationWorld(e.getEntity().getWorld())) e.blockList().clear();
    }

    @EventHandler(ignoreCancelled = true)
    public void onMobSpawn(CreatureSpawnEvent e) {
        if (!isStationWorld(e.getLocation().getWorld())) return;
        CreatureSpawnEvent.SpawnReason r = e.getSpawnReason();
        if (r == CreatureSpawnEvent.SpawnReason.NATURAL || r == CreatureSpawnEvent.SpawnReason.REINFORCEMENTS
                || r == CreatureSpawnEvent.SpawnReason.PATROL || r == CreatureSpawnEvent.SpawnReason.RAID) {
            e.setCancelled(true);
        }
    }

    /** Falling off the station takes you back to the middle instead of killing you. */
    @EventHandler(ignoreCancelled = true)
    public void onVoid(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || !isStationWorld(p.getWorld())) return;
        if (e.getCause() == EntityDamageEvent.DamageCause.VOID || e.getCause() == EntityDamageEvent.DamageCause.FALL) {
            e.setCancelled(true);
            if (e.getCause() == EntityDamageEvent.DamageCause.VOID) {
                p.setFallDistance(0);
                p.teleport(spawn());
            }
        }
    }

    // ------------------------------------------------------------------ empty-space world generator

    public static class VoidGenerator extends ChunkGenerator {
        @Override public boolean shouldGenerateNoise() { return false; }
        @Override public boolean shouldGenerateSurface() { return false; }
        @Override public boolean shouldGenerateCaves() { return false; }
        @Override public boolean shouldGenerateDecorations() { return false; }
        @Override public boolean shouldGenerateMobs() { return false; }
        @Override public boolean shouldGenerateStructures() { return false; }
        @Override public boolean shouldGenerateNoise(WorldInfo w, Random r, int x, int z) { return false; }
        @Override public boolean shouldGenerateSurface(WorldInfo w, Random r, int x, int z) { return false; }
        @Override public boolean shouldGenerateCaves(WorldInfo w, Random r, int x, int z) { return false; }
        @Override public boolean shouldGenerateDecorations(WorldInfo w, Random r, int x, int z) { return false; }
        @Override public boolean shouldGenerateMobs(WorldInfo w, Random r, int x, int z) { return false; }
        @Override public boolean shouldGenerateStructures(WorldInfo w, Random r, int x, int z) { return false; }

        @Override
        public Location getFixedSpawnLocation(World world, Random random) {
            return new Location(world, 0.5, FLOOR_Y + 1, 0.5);
        }
    }
}
