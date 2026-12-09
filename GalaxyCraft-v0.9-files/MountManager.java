package dev.galaxycraft.mounts;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.items.CustomItemDef;
import dev.galaxycraft.util.Text;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Breedable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Horse;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Summonable mounts. A mount item summons its mount; it disappears when you get off. */
@SuppressWarnings("deprecation")
public class MountManager implements Listener {

    record MountDef(String id, String name, EntityType type, double speed, double jump, double health,
                    double flyingSpeed, String color) {}

    private final GalaxyCraft plugin;
    private final NamespacedKey keyOwner;
    private final Map<String, MountDef> defs = new LinkedHashMap<>();
    private final Map<UUID, LivingEntity> active = new HashMap<>(); // owner -> mount
    private final Map<UUID, Integer> idle = new HashMap<>();
    private final Map<UUID, Long> lastUse = new HashMap<>();

    public MountManager(GalaxyCraft plugin) {
        this.plugin = plugin;
        this.keyOwner = new NamespacedKey(plugin, "mount_owner");
    }

    public void load() {
        defs.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), "mounts.yml"));
        ConfigurationSection root = y.getConfigurationSection("mounts");
        if (root == null) return;
        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            if (s == null) continue;
            EntityType type = null;
            try {
                type = Registry.ENTITY_TYPE.get(NamespacedKey.minecraft(s.getString("entity", "horse").toLowerCase()));
            } catch (Exception ignored) {
            }
            if (type == null) {
                plugin.getLogger().warning("Mount '" + id + "' uses an entity this server doesn't have.");
                continue;
            }
            defs.put(id.toLowerCase(), new MountDef(id.toLowerCase(), s.getString("name", Text.pretty(id)), type,
                    s.getDouble("speed", 0), s.getDouble("jump", 0), s.getDouble("health", 30),
                    s.getDouble("flying-speed", 0), s.getString("color", "")));
        }
        plugin.getLogger().info("Loaded " + defs.size() + " mounts.");
    }

    private boolean isMount(Entity e) {
        return e != null && e.getPersistentDataContainer().has(keyOwner, PersistentDataType.STRING);
    }

    // ------------------------------------------------------------------ summon / dismiss

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        CustomItemDef item = plugin.items().getDef(p.getInventory().getItemInMainHand());
        if (item == null || item.mount() == null) return;
        e.setCancelled(true);
        if (!plugin.admin().featureOn("mounts") && !p.hasPermission("galaxycraft.admin")) {
            Text.msg(p, "&cMounts are turned off right now.");
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastUse.get(p.getUniqueId());
        if (last != null && now - last < 1000) return;
        lastUse.put(p.getUniqueId(), now);

        if (active.containsKey(p.getUniqueId())) {
            dismiss(p, true);
            return;
        }
        MountDef def = defs.get(item.mount().toLowerCase());
        if (def == null) {
            Text.msg(p, "&cThis mount can't be summoned on this server.");
            return;
        }
        summon(p, def);
    }

    private void summon(Player p, MountDef def) {
        if (p.isInsideVehicle()) p.leaveVehicle();
        Location loc = p.getLocation();
        Entity raw = loc.getWorld().spawnEntity(loc, def.type());
        if (!(raw instanceof LivingEntity m)) {
            raw.remove();
            Text.msg(p, "&cThat mount couldn't be summoned here.");
            return;
        }
        m.getPersistentDataContainer().set(keyOwner, PersistentDataType.STRING, p.getUniqueId().toString());
        m.setPersistent(false);
        m.setInvulnerable(true);
        m.setCustomName(Text.c(def.name() + " &7(" + p.getName() + ")"));
        m.setCustomNameVisible(true);
        if (m instanceof Breedable b) b.setBreed(false);

        attr(m, def.health(), "max_health", "generic.max_health");
        m.setHealth(Math.min(def.health(), m.getMaxHealth()));
        if (def.speed() > 0) attr(m, def.speed(), "movement_speed", "generic.movement_speed");
        if (def.jump() > 0) attr(m, def.jump(), "jump_strength", "horse.jump_strength");
        if (def.flyingSpeed() > 0) attr(m, def.flyingSpeed(), "flying_speed", "generic.flying_speed");

        if (m instanceof AbstractHorse h) {
            h.setTamed(true);
            h.setOwner(p);
            h.getInventory().setSaddle(new ItemStack(Material.SADDLE));
        }
        if (m instanceof Horse horse && !def.color().isBlank()) {
            try {
                horse.setColor(Horse.Color.valueOf(def.color().toUpperCase()));
                horse.setStyle(Horse.Style.NONE);
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (!(m instanceof AbstractHorse)) {
            // Flying mounts like the happy ghast need a harness to be ridden.
            Material harness = Material.matchMaterial("light_blue_harness");
            EntityEquipment eq = m.getEquipment();
            if (harness != null && eq != null) {
                try {
                    eq.setItem(EquipmentSlot.BODY, new ItemStack(harness));
                } catch (Exception ignored) {
                }
            }
        }

        active.put(p.getUniqueId(), m);
        idle.put(p.getUniqueId(), 0);
        m.addPassenger(p);
        loc.getWorld().spawnParticle(Particle.END_ROD, loc.clone().add(0, 1, 0), 40, 0.6, 0.8, 0.6, 0.05);
        p.playSound(loc, Sound.ENTITY_HORSE_SADDLE, 1f, 1f);
        Text.msg(p, "Summoned your " + def.name() + "&7! Hop off and it flies back to the stars.");
    }

    public void dismiss(Player p, boolean message) {
        LivingEntity m = active.remove(p.getUniqueId());
        idle.remove(p.getUniqueId());
        if (m == null) return;
        if (m.isValid()) {
            m.getWorld().spawnParticle(Particle.END_ROD, m.getLocation().add(0, 1, 0), 30, 0.6, 0.8, 0.6, 0.05);
            m.eject();
            m.remove();
        }
        if (message) Text.msg(p, "Your mount returned to the stars.");
    }

    public void removeAll() {
        for (LivingEntity m : active.values()) if (m.isValid()) m.remove();
        active.clear();
        idle.clear();
    }

    private static void attr(LivingEntity e, double value, String... keys) {
        for (String key : keys) {
            try {
                Attribute a = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(key));
                if (a == null) continue;
                AttributeInstance inst = e.getAttribute(a);
                if (inst != null) {
                    inst.setBaseValue(value);
                    return;
                }
            } catch (Exception ignored) {
            }
        }
    }

    /** Every second: send away mounts nobody is riding. */
    public void tick() {
        for (UUID owner : new ArrayList<>(active.keySet())) {
            LivingEntity m = active.get(owner);
            Player p = plugin.getServer().getPlayer(owner);
            if (m == null || !m.isValid() || p == null) {
                if (m != null && m.isValid()) m.remove();
                active.remove(owner);
                idle.remove(owner);
                continue;
            }
            if (m.getPassengers().contains(p)) {
                idle.put(owner, 0);
            } else {
                int n = idle.merge(owner, 1, Integer::sum);
                if (n >= 2) dismiss(p, true);
            }
        }
    }

    // ------------------------------------------------------------------ protection

    @EventHandler(ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent e) {
        if (e.getInventory().getHolder() instanceof Entity ent && isMount(ent)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onRide(PlayerInteractEntityEvent e) {
        // Mount items are saddles/bones/horse armor - don't let them be used up on real animals.
        CustomItemDef held = plugin.items().getDef(e.getPlayer().getInventory().getItemInMainHand());
        CustomItemDef off = plugin.items().getDef(e.getPlayer().getInventory().getItemInOffHand());
        if ((held != null && held.mount() != null) || (off != null && off.mount() != null)) {
            e.setCancelled(true);
            return;
        }
        Entity ent = e.getRightClicked();
        if (!isMount(ent)) return;
        String owner = ent.getPersistentDataContainer().get(keyOwner, PersistentDataType.STRING);
        boolean isOwner = e.getPlayer().getUniqueId().toString().equals(owner);
        // Friends may ride along on big flying mounts, but nobody can steal your horse.
        if (!isOwner && ent instanceof AbstractHorse) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        dismiss(e.getPlayer(), false);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        dismiss(e.getEntity(), false);
    }
}
