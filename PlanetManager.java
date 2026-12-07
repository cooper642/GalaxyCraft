package dev.galaxycraft.planets;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.crates.CrateManager;
import dev.galaxycraft.items.CustomItemDef;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

@SuppressWarnings("deprecation")
public class PlanetManager {

    private final GalaxyCraft plugin;
    private final Map<String, Planet> planets = new LinkedHashMap<>();
    private final Map<String, Planet> byWorld = new HashMap<>();
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Map<UUID, Set<String>> discovered = new HashMap<>();
    private final File dataFile;
    private int tickCounter = 0;

    public PlanetManager(GalaxyCraft plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "players.yml");
        loadData();
    }

    // ------------------------------------------------------------------ config

    public void load() {
        planets.clear();
        byWorld.clear();
        ConfigurationSection root = plugin.getConfig().getConfigurationSection("planets");
        if (root == null) return;
        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            if (s == null) continue;
            World.Environment env;
            try {
                env = World.Environment.valueOf(s.getString("environment", "NORMAL").toUpperCase());
            } catch (IllegalArgumentException ex) {
                env = World.Environment.NORMAL;
            }
            Material icon = Material.matchMaterial(s.getString("icon", "ENDER_PEARL"));
            int[] frag = parseRange(s.getString("fragments", "0-0"));
            Planet p = new Planet(
                    id.toLowerCase(),
                    s.getString("display", Text.pretty(id)),
                    icon == null ? Material.ENDER_PEARL : icon,
                    s.getString("world", "planet_" + id.toLowerCase()),
                    env,
                    s.getLong("seed", 0),
                    s.getInt("radius", 0),
                    s.getBoolean("breathable", true),
                    plugin.items().parseEffects(s.getStringList("effects"), "planet " + id),
                    s.getStringList("description"),
                    s.getString("discovery-crate", ""),
                    s.getString("mob-crate", ""),
                    s.getDouble("mob-crate-chance", 0),
                    frag[0], frag[1], s.getString("biome"));
            planets.put(p.id(), p);
            byWorld.put(p.worldName(), p);
        }
        plugin.getLogger().info("Loaded " + planets.size() + " planets.");
        if (plugin.getConfig().getBoolean("travel.preload-planets", false)) {
            for (Planet p : planets.values()) loadWorld(p);
        }
    }

    private static int[] parseRange(String s) {
        try {
            String[] p = s.split("-");
            int a = Integer.parseInt(p[0].trim());
            int b = p.length > 1 ? Integer.parseInt(p[1].trim()) : a;
            return new int[]{Math.min(a, b), Math.max(a, b)};
        } catch (Exception e) {
            return new int[]{0, 0};
        }
    }

    public Planet get(String id) {
        return id == null ? null : planets.get(id.toLowerCase());
    }

    public Planet byWorld(World w) {
        return w == null ? null : byWorld.get(w.getName());
    }

    public Collection<Planet> all() {
        return planets.values();
    }

    // ------------------------------------------------------------------ discovery data

    private void loadData() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        ConfigurationSection s = y.getConfigurationSection("discovered");
        if (s == null) return;
        for (String uuid : s.getKeys(false)) {
            try {
                discovered.put(UUID.fromString(uuid), new HashSet<>(s.getStringList(uuid)));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    public void saveData() {
        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<UUID, Set<String>> e : discovered.entrySet()) {
            y.set("discovered." + e.getKey(), new ArrayList<>(e.getValue()));
        }
        try {
            y.save(dataFile);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save players.yml: " + ex.getMessage());
        }
    }

    public boolean hasDiscovered(Player p, Planet planet) {
        return discovered.getOrDefault(p.getUniqueId(), Set.of()).contains(planet.id());
    }

    // ------------------------------------------------------------------ travel

    public World loadWorld(Planet p) {
        World w = Bukkit.getWorld(p.worldName());
        if (w != null) return w;
        plugin.getLogger().info("Generating planet " + p.id() + " (" + p.worldName() + ")... this can take a moment.");
        WorldCreator wc = new WorldCreator(p.worldName()).environment(p.environment());
        if (p.biome() != null && !p.biome().isBlank()) {
            org.bukkit.block.Biome b = null;
            try {
                b = org.bukkit.Registry.BIOME.get(org.bukkit.NamespacedKey.minecraft(p.biome().trim().toLowerCase()));
            } catch (Exception ignored) {
            }
            if (b != null) wc.biomeProvider(new SingleBiome(b));
            else plugin.getLogger().warning("Planet " + p.id() + ": unknown biome " + p.biome());
        }
        if (p.seed() != 0) wc.seed(p.seed());
        return wc.createWorld();
    }

    public void travel(Player player, Planet planet) {
        if (!plugin.admin().planetOn(planet.id())) {
            if (!player.hasPermission("galaxycraft.admin")) {
                Text.msg(player, "&c" + Text.c(planet.display()) + " &cis closed right now.");
                return;
            }
            Text.msg(player, "&8(This planet is closed to players; you can go because you're an admin.)");
        }
        if (dev.galaxycraft.combat.SafeZoneListener.blockIfInCombat(plugin, player)) return;
        long now = System.currentTimeMillis();
        long cd = (long) (plugin.getConfig().getLong("travel.cooldown-seconds", 30) * 1000L * plugin.upgrades().warpMultiplier(player));
        Long last = cooldowns.get(player.getUniqueId());
        if (last != null && now - last < cd && !player.hasPermission("galaxycraft.travel.bypasscooldown")) {
            Text.msg(player, "&cYour warp drive is recharging. &7(" + ((cd - (now - last)) / 1000 + 1) + "s)");
            return;
        }

        World w = loadWorld(planet);
        if (w == null) {
            Text.msg(player, "&cCould not reach that planet. Ask an admin to check the console.");
            return;
        }
        Location dest = findLanding(w, planet.radius());
        if (player.isInsideVehicle()) player.leaveVehicle();
        cooldowns.put(player.getUniqueId(), now);

        player.getWorld().spawnParticle(Particle.PORTAL, player.getLocation().add(0, 1, 0), 120, 0.5, 1, 0.5, 1);
        if (!player.teleport(dest)) {
            Text.msg(player, "&cWarp failed - try again.");
            return;
        }
        plugin.quests().progress(player, "VISIT", planet.id(), 1);
        player.playSound(dest, Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.4f);
        player.sendTitle(Text.c(planet.display()), Text.c(planet.breathable() ? "&7Atmosphere: breathable"
                : "&cAtmosphere: NONE — oxygen required"), 10, 60, 20);

        if (!planet.breathable() && !hasOxygen(player)) {
            Text.msg(player, "&cWarning: &7there's no air here! Equip an &bOxygen Sealed &7helmet or warp back fast.");
        }

        Set<String> seen = discovered.computeIfAbsent(player.getUniqueId(), k -> new HashSet<>());
        if (seen.add(planet.id())) {
            saveData();
            Text.msg(player, "&a&lNEW DISCOVERY! &7You are the explorer of " + planet.display() + "&7.");
            player.playSound(dest, Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
            CrateManager.CrateDef crate = plugin.crates().get(planet.discoveryCrate());
            if (crate != null) {
                give(player, plugin.crates().createCrateItem(crate, 1));
                Text.msg(player, "Discovery reward: " + crate.name());
            }
        }
    }

    private Location findLanding(World w, int radius) {
        if (radius <= 0) return w.getSpawnLocation().add(0.5, 0, 0.5);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int attempt = 0; attempt < 15; attempt++) {
            int x = r.nextInt(-radius, radius + 1);
            int z = r.nextInt(-radius, radius + 1);
            Location l = safeSpot(w, x, z);
            if (l != null) return l;
        }
        return w.getSpawnLocation().add(0.5, 0, 0.5);
    }

    /** A safe spot to stand somewhere between minR and maxR blocks from (cx, cz), or null. */
    public Location landingNear(World w, int cx, int cz, int minR, int maxR) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        for (int attempt = 0; attempt < 12; attempt++) {
            double ang = r.nextDouble(Math.PI * 2);
            double dist = minR + r.nextDouble(Math.max(1, maxR - minR));
            Location l = safeSpot(w, cx + (int) (Math.cos(ang) * dist), cz + (int) (Math.sin(ang) * dist));
            if (l != null) return l;
        }
        return null;
    }

    /** How many planets each player has discovered. */
    public Map<UUID, Integer> discoveryCounts() {
        Map<UUID, Integer> out = new HashMap<>();
        for (Map.Entry<UUID, Set<String>> e : discovered.entrySet()) out.put(e.getKey(), e.getValue().size());
        return out;
    }

    private Location safeSpot(World w, int x, int z) {
        if (w.getEnvironment() == World.Environment.NETHER) {
            for (int y = 110; y > 32; y--) {
                Block ground = w.getBlockAt(x, y, z);
                if (ground.getType().isSolid() && ground.getType() != Material.BEDROCK
                        && w.getBlockAt(x, y + 1, z).getType().isAir()
                        && w.getBlockAt(x, y + 2, z).getType().isAir()) {
                    return new Location(w, x + 0.5, y + 1, z + 0.5);
                }
            }
            return null;
        }
        int y = w.getHighestBlockYAt(x, z);
        if (y <= w.getMinHeight()) return null; // void
        Block ground = w.getBlockAt(x, y, z);
        if (ground.isLiquid() || !ground.getType().isSolid()) return null;
        return new Location(w, x + 0.5, y + 1, z + 0.5);
    }

    private static void give(Player p, ItemStack item) {
        for (ItemStack left : p.getInventory().addItem(item).values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
    }

    // ------------------------------------------------------------------ star map GUI

    public void openStarMap(Player p) {
        StarMap holder = new StarMap();
        int size = Math.min(54, Math.max(9, ((planets.size() + 8) / 9) * 9));
        Inventory inv = Bukkit.createInventory(holder, size, Text.c("&5✦ &dStar Map"));
        holder.inventory = inv;
        int slot = 0;
        for (Planet planet : planets.values()) {
            if (slot >= size) break;
            ItemStack icon = new ItemStack(planet.icon());
            ItemMeta m = icon.getItemMeta();
            m.setDisplayName(Text.c(planet.display()));
            List<String> lore = new ArrayList<>();
            for (String d : planet.description()) lore.add("&7" + d);
            lore.add("");
            lore.add(planet.breathable() ? "&aAtmosphere: breathable" : "&cAtmosphere: none (oxygen needed)");
            for (CustomItemDef.PassiveEffect e : planet.effects()) {
                lore.add("&d✧ " + Text.pretty(e.type().getKey().getKey()) + " " + Text.roman(e.amplifier() + 1));
            }
            if (planet.fragmentsMax() > 0 && !plugin.items().fragmentsOnlyFromQuests()) lore.add("&bMobs drop Star Fragments");
            CrateManager.CrateDef mc = plugin.crates().get(planet.mobCrate());
            if (mc != null && planet.mobCrateChance() > 0) lore.add("&7Mobs may drop " + mc.name());
            lore.add("");
            lore.add(hasDiscovered(p, planet) ? "&a✔ Discovered" : "&e? Undiscovered &7(bonus reward!)");
            lore.add(plugin.admin().planetOn(planet.id()) ? "&eClick to warp" : "&c&lCLOSED &7(switched off by an admin)");
            m.setLore(Text.c(lore));
            if (p.getWorld().getName().equals(planet.worldName())) m.setEnchantmentGlintOverride(true);
            icon.setItemMeta(m);
            inv.setItem(slot, icon);
            holder.slots.put(slot, planet.id());
            slot++;
        }
        p.openInventory(inv);
    }

    public static class StarMap implements InventoryHolder {
        final Map<Integer, String> slots = new HashMap<>();
        Inventory inventory;

        public String planetAt(int slot) {
            return slots.get(slot);
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    // ------------------------------------------------------------------ repeating task (every second)

    public void tick() {
        tickCounter++;
        int oxygenInterval = Math.max(1, plugin.getConfig().getInt("oxygen.interval-seconds", 2));
        double oxygenDamage = plugin.getConfig().getDouble("oxygen.damage", 2.0);

        for (Player p : Bukkit.getOnlinePlayers()) {
            // Passive effects from custom gear (armor + held item)
            List<ItemStack> gear = new ArrayList<>();
            for (ItemStack a : p.getInventory().getArmorContents()) gear.add(a);
            gear.add(p.getInventory().getItemInMainHand());
            for (ItemStack s : gear) {
                CustomItemDef d = plugin.items().getDef(s);
                if (d == null) continue;
                for (CustomItemDef.PassiveEffect e : d.effects()) applyEffect(p, e);
            }

            Planet planet = byWorld(p.getWorld());
            if (planet == null) continue;
            for (CustomItemDef.PassiveEffect e : planet.effects()) applyEffect(p, e);

            if (!planet.breathable() && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE)) {
                if (hasOxygen(p)) continue;
                int recycler = plugin.upgrades().level(p, "oxygen_recycler");
                if (recycler >= 2) continue;
                p.spigot().sendMessage(ChatMessageType.ACTION_BAR,
                        TextComponent.fromLegacyText(Text.c("&c&l⚠ NO OXYGEN ⚠ &7Equip a sealed helmet!")));
                if (tickCounter % oxygenInterval == 0) {
                    p.damage(recycler >= 1 ? oxygenDamage / 2 : oxygenDamage);
                    p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_HURT_DROWN, 0.8f, 1f);
                }
            }
        }
    }

    private static void applyEffect(Player p, CustomItemDef.PassiveEffect e) {
        // Night vision flickers below 10s, so give it a longer duration.
        int duration = e.type().equals(PotionEffectType.NIGHT_VISION) ? 300 : 60;
        PotionEffect current = p.getPotionEffect(e.type());
        if (current != null && current.getAmplifier() > e.amplifier()) return; // don't override stronger effects
        p.addPotionEffect(new PotionEffect(e.type(), duration, e.amplifier(), true, false, true));
    }

    public boolean hasOxygen(Player p) {
        ItemStack helmet = p.getInventory().getHelmet();
        CustomItemDef d = plugin.items().getDef(helmet);
        if (d != null && d.oxygen()) return true;
        for (ItemStack a : p.getInventory().getArmorContents()) {
            CustomItemDef ad = plugin.items().getDef(a);
            if (ad != null && ad.oxygen()) return true;
        }
        return false;
    }

    /** Makes a whole planet one biome (all ocean, all ice spikes, all jungle...). */
    static class SingleBiome extends org.bukkit.generator.BiomeProvider {
        private final org.bukkit.block.Biome biome;

        SingleBiome(org.bukkit.block.Biome biome) {
            this.biome = biome;
        }

        @Override
        public org.bukkit.block.Biome getBiome(org.bukkit.generator.WorldInfo info, int x, int y, int z) {
            return biome;
        }

        @Override
        public List<org.bukkit.block.Biome> getBiomes(org.bukkit.generator.WorldInfo info) {
            return List.of(biome);
        }
    }
}
