package dev.galaxycraft.bosses;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.crates.CrateManager;
import dev.galaxycraft.items.CustomItemDef;
import dev.galaxycraft.planets.Planet;
import dev.galaxycraft.util.Gui;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.MagmaCube;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.SmallFireball;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Planet bosses: timed spawns, boss bars, special attacks and big loot. */
@SuppressWarnings("deprecation")
public class BossManager implements Listener {

    record BossDef(String id, String planet, String name, EntityType type, double health, double damage, double scale,
                   double speed, Material weapon, BarColor color, List<String> abilities, EntityType minion,
                   int intervalMinutes, int fragments, List<String> crates, double relicChance) {}

    static class Active {
        final BossDef def;
        final LivingEntity entity;
        final BossBar bar;
        final Map<UUID, Double> damage = new HashMap<>();
        int timer;

        Active(BossDef def, LivingEntity entity, BossBar bar) {
            this.def = def;
            this.entity = entity;
            this.bar = bar;
        }
    }

    private final GalaxyCraft plugin;
    private final NamespacedKey keyBoss;
    private final Map<String, BossDef> defs = new LinkedHashMap<>();
    private final Map<UUID, Active> active = new HashMap<>();
    private final Map<String, Long> nextSpawn = new HashMap<>();
    private int ticks;

    public BossManager(GalaxyCraft plugin) {
        this.plugin = plugin;
        this.keyBoss = new NamespacedKey(plugin, "boss_id");
    }

    // ------------------------------------------------------------------ config

    public void load() {
        defs.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), "bosses.yml"));
        ConfigurationSection root = y.getConfigurationSection("bosses");
        if (root == null) return;
        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            if (s == null) continue;
            EntityType type = entityType(s.getString("entity", "zombie"));
            if (type == null) {
                plugin.getLogger().warning("Boss '" + id + "' has an unknown entity type.");
                continue;
            }
            BarColor color;
            try {
                color = BarColor.valueOf(s.getString("bar-color", "RED").toUpperCase());
            } catch (IllegalArgumentException e) {
                color = BarColor.RED;
            }
            Material weapon = s.getString("weapon") == null ? null : Material.matchMaterial(s.getString("weapon"));
            defs.put(id.toLowerCase(), new BossDef(id.toLowerCase(), s.getString("planet", ""),
                    s.getString("name", Text.pretty(id)), type,
                    s.getDouble("health", 300), s.getDouble("damage", 10), s.getDouble("scale", 2.0),
                    s.getDouble("speed", 0.28), weapon, color, s.getStringList("abilities"),
                    entityType(s.getString("minion", "")), Math.max(1, s.getInt("spawn-every-minutes", 20)),
                    s.getInt("drops.fragments", 0), s.getStringList("drops.crates"), s.getDouble("drops.relic-chance", 0)));
        }
        plugin.getLogger().info("Loaded " + defs.size() + " bosses.");
    }

    private static EntityType entityType(String name) {
        if (name == null || name.isBlank()) return null;
        try {
            return Registry.ENTITY_TYPE.get(NamespacedKey.minecraft(name.trim().toLowerCase()));
        } catch (Exception e) {
            return null;
        }
    }

    public Collection<String> ids() {
        return defs.keySet();
    }

    // ------------------------------------------------------------------ spawning

    private boolean isBoss(Entity e) {
        return e != null && e.getPersistentDataContainer().has(keyBoss, PersistentDataType.STRING);
    }

    private boolean aliveFor(BossDef def) {
        for (Active a : active.values()) if (a.def.id().equals(def.id()) && a.entity.isValid()) return true;
        return false;
    }

    /** Re-attaches to bosses that already exist in loaded worlds (after a restart or /reload). */
    private void adoptExisting() {
        for (World w : Bukkit.getWorlds()) {
            for (LivingEntity e : w.getLivingEntities()) {
                if (active.containsKey(e.getUniqueId()) || !isBoss(e)) continue;
                BossDef def = defs.get(e.getPersistentDataContainer().get(keyBoss, PersistentDataType.STRING));
                if (def == null) {
                    e.remove();
                    continue;
                }
                active.put(e.getUniqueId(), new Active(def, e, newBar(def)));
            }
        }
    }

    private BossBar newBar(BossDef def) {
        return Bukkit.createBossBar(Text.c(def.name()), def.color(), BarStyle.SEGMENTED_10);
    }

    public LivingEntity spawn(BossDef def, Location loc) {
        Entity raw = loc.getWorld().spawnEntity(loc, def.type());
        if (!(raw instanceof LivingEntity e)) {
            raw.remove();
            return null;
        }
        e.getPersistentDataContainer().set(keyBoss, PersistentDataType.STRING, def.id());
        e.setCustomName(Text.c(def.name()));
        e.setCustomNameVisible(true);
        e.setRemoveWhenFarAway(false);
        e.setPersistent(true);
        attr(e, "max_health", def.health());
        attr(e, "attack_damage", def.damage());
        attr(e, "scale", def.scale());
        attr(e, "movement_speed", def.speed());
        attr(e, "knockback_resistance", 0.8);
        attr(e, "follow_range", 48);
        e.setHealth(Math.min(def.health(), e.getMaxHealth()));
        EntityEquipment eq = e.getEquipment();
        if (eq != null && def.weapon() != null) {
            eq.setItemInMainHand(new ItemStack(def.weapon()));
            eq.setItemInMainHandDropChance(0f);
        }
        active.put(e.getUniqueId(), new Active(def, e, newBar(def)));

        Planet planet = plugin.planets().get(def.planet());
        Bukkit.broadcastMessage(Text.c(Text.PREFIX + "&c⚠ " + def.name() + " &chas awakened on "
                + (planet == null ? def.planet() : planet.display()) + "&c!"));
        for (Player p : loc.getWorld().getPlayers()) p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.8f, 0.8f);
        loc.getWorld().spawnParticle(Particle.EXPLOSION, loc.clone().add(0, 1, 0), 10, 1.5, 1, 1.5, 0);
        return e;
    }

    private static void attr(LivingEntity e, String key, double value) {
        try {
            Attribute a = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(key));
            if (a == null) return;
            AttributeInstance inst = e.getAttribute(a);
            if (inst != null) inst.setBaseValue(value);
        } catch (Exception ignored) {
        }
    }

    /** Admin spawn: by boss id or planet id, next to the player. */
    public boolean spawnNear(String idOrPlanet, Player p) {
        BossDef def = defs.get(idOrPlanet.toLowerCase());
        if (def == null) {
            for (BossDef d : defs.values()) if (d.planet().equalsIgnoreCase(idOrPlanet)) def = d;
        }
        if (def == null) return false;
        Location l = p.getLocation().add(p.getLocation().getDirection().setY(0).normalize().multiply(6));
        return spawn(def, l) != null;
    }

    public boolean hasBossFor(String planetId) {
        for (BossDef d : defs.values()) if (d.planet().equalsIgnoreCase(planetId)) return true;
        return false;
    }

    /** Spawns this planet's boss near a random player there right now (used by the Boss Rush event). */
    public boolean spawnForPlanet(String planetId) {
        Planet planet = plugin.planets().get(planetId);
        if (planet == null || !plugin.admin().featureOn("bosses") || !plugin.admin().planetOn(planetId)) return false;
        World w = Bukkit.getWorld(planet.worldName());
        if (w == null) return false;
        List<Player> players = new ArrayList<>();
        for (Player p : w.getPlayers()) {
            if (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE) players.add(p);
        }
        if (players.isEmpty()) return false;
        for (BossDef def : defs.values()) {
            if (!def.planet().equalsIgnoreCase(planetId) || aliveFor(def)) continue;
            Player target = players.get(ThreadLocalRandom.current().nextInt(players.size()));
            for (int attempt = 0; attempt < 5; attempt++) {
                Location l = plugin.planets().landingNear(w, target.getLocation().getBlockX(), target.getLocation().getBlockZ(), 10, 22);
                if (l != null && spawn(def, l) != null) {
                    nextSpawn.put(def.id(), System.currentTimeMillis() + def.intervalMinutes() * 60_000L);
                    return true;
                }
            }
        }
        return false;
    }

    public int killAll() {
        int n = 0;
        for (Active a : new ArrayList<>(active.values())) {
            a.bar.removeAll();
            if (a.entity.isValid()) {
                a.entity.remove();
                n++;
            }
        }
        active.clear();
        return n;
    }

    public void shutdown() {
        for (Active a : active.values()) a.bar.removeAll();
        active.clear();
    }

    // ------------------------------------------------------------------ every second

    public void tick() {
        ticks++;
        if (ticks % 30 == 1) adoptExisting();
        long now = System.currentTimeMillis();

        for (Active a : new ArrayList<>(active.values())) {
            if (!a.entity.isValid()) {
                // Dead bosses are handled in onDeath; this one is just in an unloaded chunk.
                a.bar.removeAll();
                active.remove(a.entity.getUniqueId());
                continue;
            }
            updateBar(a);
            List<Player> near = nearbyPlayers(a.entity, 32);
            if (a.entity instanceof Mob m && !near.isEmpty()) {
                LivingEntity t = m.getTarget();
                if (!(t instanceof Player tp) || !tp.isValid() || tp.getWorld() != m.getWorld()
                        || tp.getLocation().distanceSquared(m.getLocation()) > 40 * 40) {
                    m.setTarget(closest(a.entity, near));
                }
            }
            a.timer++;
            if (a.timer >= 6 && !near.isEmpty() && !a.def.abilities().isEmpty()) {
                a.timer = 0;
                String ab = a.def.abilities().get(ThreadLocalRandom.current().nextInt(a.def.abilities().size()));
                useAbility(a, ab.toUpperCase(), near);
            }
        }

        // Timed spawns
        if (!plugin.admin().featureOn("bosses")) return;
        for (BossDef def : defs.values()) {
            Planet planet = plugin.planets().get(def.planet());
            if (planet == null || !plugin.admin().planetOn(planet.id())) continue;
            World w = Bukkit.getWorld(planet.worldName());
            if (w == null) continue;
            List<Player> players = new ArrayList<>();
            for (Player p : w.getPlayers()) {
                if (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE) players.add(p);
            }
            if (players.isEmpty() || aliveFor(def)) continue;
            long interval = def.intervalMinutes() * 60_000L;
            Long due = nextSpawn.get(def.id());
            if (due == null) {
                nextSpawn.put(def.id(), now + interval / 2);
                continue;
            }
            if (now < due) continue;
            Player target = players.get(ThreadLocalRandom.current().nextInt(players.size()));
            Location l = plugin.planets().landingNear(w, target.getLocation().getBlockX(), target.getLocation().getBlockZ(), 12, 22);
            if (l == null) continue; // try again next second
            if (spawn(def, l) != null) nextSpawn.put(def.id(), now + interval);
        }
    }

    private void updateBar(Active a) {
        double max = a.entity.getMaxHealth();
        a.bar.setProgress(Math.max(0, Math.min(1, a.entity.getHealth() / max)));
        List<Player> in = nearbyPlayers(a.entity, 60);
        for (Player p : new ArrayList<>(a.bar.getPlayers())) if (!in.contains(p)) a.bar.removePlayer(p);
        for (Player p : in) if (!a.bar.getPlayers().contains(p)) a.bar.addPlayer(p);
    }

    private static List<Player> nearbyPlayers(LivingEntity e, double r) {
        List<Player> out = new ArrayList<>();
        for (Player p : e.getWorld().getPlayers()) {
            if (p.getGameMode() == GameMode.SPECTATOR || p.getGameMode() == GameMode.CREATIVE) continue;
            if (p.getLocation().distanceSquared(e.getLocation()) <= r * r) out.add(p);
        }
        return out;
    }

    private static Player closest(LivingEntity e, List<Player> list) {
        Player best = null;
        double bd = Double.MAX_VALUE;
        for (Player p : list) {
            double d = p.getLocation().distanceSquared(e.getLocation());
            if (d < bd) {
                bd = d;
                best = p;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ abilities

    private void useAbility(Active a, String ability, List<Player> near) {
        LivingEntity b = a.entity;
        World w = b.getWorld();
        Location c = b.getLocation();
        String label;
        switch (ability) {
            case "FIREBALLS" -> {
                label = "Fireball Barrage";
                for (Player p : near) {
                    Vector dir = p.getEyeLocation().toVector().subtract(b.getEyeLocation().toVector()).normalize();
                    b.launchProjectile(SmallFireball.class, dir.multiply(1.2));
                }
                w.playSound(c, Sound.ENTITY_BLAZE_SHOOT, 1.5f, 0.7f);
            }
            case "SHOCKWAVE" -> {
                label = "Ground Slam";
                for (Player p : nearbyPlayers(b, 7)) {
                    Vector push = p.getLocation().toVector().subtract(c.toVector());
                    if (push.lengthSquared() < 0.01) push = new Vector(0, 0, 1);
                    p.setVelocity(push.normalize().multiply(1.6).setY(0.7));
                    p.damage(6, b);
                }
                w.spawnParticle(Particle.EXPLOSION, c, 8, 3, 0.3, 3, 0);
                w.playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 0.6f);
            }
            case "MINIONS" -> {
                label = "Summon Minions";
                if (a.def.minion() == null) return;
                int existing = 0;
                for (Entity e : w.getNearbyEntities(c, 20, 10, 20)) if (e.getType() == a.def.minion()) existing++;
                for (int i = 0; i < Math.min(3, 8 - existing); i++) {
                    Location l = c.clone().add(ThreadLocalRandom.current().nextDouble(-3, 3), 0.5, ThreadLocalRandom.current().nextDouble(-3, 3));
                    Entity m = w.spawnEntity(l, a.def.minion());
                    if (m instanceof MagmaCube cube) cube.setSize(1);
                }
                w.playSound(c, Sound.ENTITY_EVOKER_PREPARE_SUMMON, 1.5f, 1f);
            }
            case "LIGHTNING" -> {
                label = "Storm Call";
                for (Player p : nearbyPlayers(b, 20)) {
                    w.strikeLightningEffect(p.getLocation());
                    p.damage(6, b);
                }
            }
            case "LEAP" -> {
                label = "Crushing Leap";
                Player t = closest(b, near);
                if (t == null) return;
                Vector v = t.getLocation().toVector().subtract(c.toVector());
                if (v.lengthSquared() > 0.01) v = v.normalize().multiply(1.4);
                b.setVelocity(v.setY(1.1));
                w.playSound(c, Sound.ENTITY_RAVAGER_ROAR, 1.5f, 0.8f);
            }
            case "VOID_PULL" -> {
                label = "Void Pull";
                for (Player p : nearbyPlayers(b, 16)) {
                    Vector v = c.toVector().subtract(p.getLocation().toVector());
                    if (v.lengthSquared() > 0.01) p.setVelocity(v.normalize().multiply(1.3).setY(0.4));
                    p.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 60, 1));
                }
                w.spawnParticle(Particle.PORTAL, c.clone().add(0, 2, 0), 200, 3, 2, 3, 1);
                w.playSound(c, Sound.ENTITY_ENDERMAN_SCREAM, 1.5f, 0.6f);
            }
            default -> {
                return;
            }
        }
        for (Player p : near) Text.msg(p, a.def.name() + " &7uses &e" + label + "&7!");
    }

    // ------------------------------------------------------------------ events

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        Active a = active.get(e.getEntity().getUniqueId());
        if (a == null) return;
        Player p = null;
        if (e.getDamager() instanceof Player pl) p = pl;
        else if (e.getDamager() instanceof Projectile proj && proj.getShooter() instanceof Player pl) p = pl;
        if (p != null) a.damage.merge(p.getUniqueId(), e.getFinalDamage(), Double::sum);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBossDamage(EntityDamageEvent e) {
        if (!isBoss(e.getEntity())) return;
        EntityDamageEvent.DamageCause c = e.getCause();
        if (c == EntityDamageEvent.DamageCause.FALL || c == EntityDamageEvent.DamageCause.SUFFOCATION
                || c == EntityDamageEvent.DamageCause.DROWNING) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(EntityTeleportEvent e) {
        if (isBoss(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onCombust(EntityCombustEvent e) {
        if (isBoss(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler
    public void onDeath(EntityDeathEvent e) {
        if (!isBoss(e.getEntity())) return;
        Active a = active.remove(e.getEntity().getUniqueId());
        BossDef def = a != null ? a.def
                : defs.get(e.getEntity().getPersistentDataContainer().get(keyBoss, PersistentDataType.STRING));
        if (a != null) a.bar.removeAll();
        e.getDrops().clear();
        if (def == null) return;
        e.setDroppedExp(400);
        nextSpawn.put(def.id(), System.currentTimeMillis() + def.intervalMinutes() * 60_000L);
        Location loc = e.getEntity().getLocation();

        // Star Fragments
        CustomItemDef cur = plugin.items().currency();
        int frags = plugin.items().fragmentsOnlyFromQuests() ? 0 : def.fragments();
        while (cur != null && frags > 0) {
            int n = Math.min(cur.material().getMaxStackSize(), frags);
            e.getDrops().add(plugin.items().create(cur, n));
            frags -= n;
        }
        // Crates
        for (String raw : def.crates()) {
            String[] parts = raw.split(":");
            CrateManager.CrateDef crate = plugin.crates().get(parts[0]);
            double chance = parts.length > 1 ? parseDouble(parts[1]) : 1.0;
            if (crate != null && ThreadLocalRandom.current().nextDouble() < chance) {
                e.getDrops().add(plugin.crates().createCrateItem(crate, 1));
            }
        }

        // Who helped?
        Player killer = e.getEntity().getKiller();
        Player top = null;
        double topDmg = 0;
        List<Player> helpers = new ArrayList<>();
        if (a != null) {
            for (Map.Entry<UUID, Double> d : a.damage.entrySet()) {
                Player p = Bukkit.getPlayer(d.getKey());
                if (p == null) continue;
                helpers.add(p);
                if (d.getValue() > topDmg) {
                    topDmg = d.getValue();
                    top = p;
                }
            }
        }
        if (top == null) top = killer;
        if (killer != null && !helpers.contains(killer)) helpers.add(killer);
        for (Player p : helpers) {
            plugin.stats().addBossKill(p);
            plugin.quests().progress(p, "BOSS", def.id(), 1);
        }

        Bukkit.broadcastMessage(Text.c(Text.PREFIX + def.name() + " &7has been defeated"
                + (top != null ? " &7by &e" + top.getName() : "") + "&7!"));
        loc.getWorld().playSound(loc, Sound.UI_TOAST_CHALLENGE_COMPLETE, 2f, 1f);

        // Relic roll for the top damage dealer
        if (top != null && ThreadLocalRandom.current().nextDouble() < def.relicChance()) {
            List<CustomItemDef> pool = new ArrayList<>();
            for (CustomItemDef d : plugin.items().all()) {
                if (d.unique() && !plugin.uniques().isMinted(d.id())) pool.add(d);
            }
            if (!pool.isEmpty()) {
                CustomItemDef relic = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
                ItemStack item = plugin.items().mintUnique(relic, top.getName());
                if (item != null) {
                    Gui.give(top, item);
                    Bukkit.broadcastMessage(Text.c(Text.PREFIX + "&d&l" + top.getName() + " &dclaimed the ONE OF A KIND "
                            + item.getItemMeta().getDisplayName() + " &dfrom " + def.name() + "&d!"));
                    for (Player o : Bukkit.getOnlinePlayers()) o.playSound(o.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.5f, 1.2f);
                }
            }
        }
    }

    private static double parseDouble(String s) {
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return 1.0;
        }
    }
}
