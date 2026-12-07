package dev.galaxycraft.combat;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.items.CustomItemDef;
import dev.galaxycraft.items.Rarity;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.ItemDespawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Custom weapon damage + abilities, armor defense, PvP looting, and protection for unique items. */
@SuppressWarnings("deprecation")
public class CombatListener implements Listener {

    private final GalaxyCraft plugin;

    public CombatListener(GalaxyCraft plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ damage

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onDamage(EntityDamageByEntityEvent e) {
        double damage = e.getDamage();
        Entity damager = e.getDamager();
        boolean projectile = damager instanceof Projectile;
        Player attacker = null;
        if (damager instanceof Player p) attacker = p;
        else if (damager instanceof Projectile proj && proj.getShooter() instanceof Player p) attacker = p;

        if (attacker != null && e.getEntity() instanceof LivingEntity target && !target.equals(attacker)) {
            ItemStack held = attacker.getInventory().getItemInMainHand();
            CustomItemDef weapon = plugin.items().getDef(held);
            if (weapon != null && matchesAttackType(weapon.material(), projectile)) {
                int lvl = plugin.items().level(held);
                damage += weapon.damage() + (weapon.damage() > 0 ? lvl : 0);
                for (CustomItemDef.AbilityRoll roll : weapon.abilities()) {
                    if (ThreadLocalRandom.current().nextDouble() < roll.chance() + 0.02 * lvl) {
                        damage = roll.ability().apply(attacker, target, damage);
                    }
                }
            }
        }

        if (e.getEntity() instanceof Player victim) {
            double defense = 0;
            for (ItemStack armor : victim.getInventory().getArmorContents()) {
                CustomItemDef d = plugin.items().getDef(armor);
                if (d != null) defense += d.defense() + (d.defense() > 0 ? 0.5 * plugin.items().level(armor) : 0);
            }
            defense += plugin.upgrades().level(victim, "shields");
            if (defense > 0) {
                double per = plugin.getConfig().getDouble("combat.defense-percent-per-point", 3.0);
                double max = plugin.getConfig().getDouble("combat.max-defense-percent", 60.0);
                double pct = Math.min(max, defense * per);
                damage *= (1 - pct / 100.0);
            }
        }
        e.setDamage(Math.max(0, damage));
    }

    private static boolean matchesAttackType(Material m, boolean projectile) {
        boolean ranged = m == Material.BOW || m == Material.CROSSBOW;
        if (m == Material.TRIDENT) return true; // melee or thrown
        return projectile == ranged;
    }

    // ------------------------------------------------------------------ PvP looting

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerDeath(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        Player killer = victim.getKiller();
        if (killer == null || killer.equals(victim)) return;
        if (!plugin.admin().featureOn("pvp-drops")) return;

        boolean announce = plugin.getConfig().getBoolean("pvp.announce-uniques", true);

        if (!e.getKeepInventory()) {
            // Everything drops anyway - just announce any one-of-a-kind items that are up for grabs.
            if (announce) {
                for (ItemStack s : e.getDrops()) announceUnique(s, victim, killer);
            }
            return;
        }

        if (!plugin.getConfig().getBoolean("pvp.steal-enabled", true)) return;
        boolean alwaysUniques = plugin.getConfig().getBoolean("pvp.always-drop-uniques", true);
        double chance = plugin.getConfig().getDouble("pvp.steal-chance", 0.25);
        Rarity minRarity = Rarity.parse(plugin.getConfig().getString("pvp.steal-min-rarity"), Rarity.RARE);

        PlayerInventory inv = victim.getInventory();
        List<ItemStack> taken = new ArrayList<>();
        for (int slot = 0; slot < inv.getSize(); slot++) {
            ItemStack s = inv.getItem(slot);
            CustomItemDef d = plugin.items().getDef(s);
            if (d == null) continue;
            boolean drop = (d.unique() && alwaysUniques)
                    || (d.rarity().atLeast(minRarity) && ThreadLocalRandom.current().nextDouble() < chance);
            if (drop) {
                taken.add(s);
                inv.setItem(slot, null);
            }
        }
        if (taken.isEmpty()) return;
        e.getDrops().addAll(taken);
        Text.msg(victim, "&c" + killer.getName() + " knocked " + taken.size() + " piece(s) of gear out of your hands!");
        Text.msg(killer, "&a" + victim.getName() + " dropped " + taken.size() + " piece(s) of gear. Grab them!");
        if (announce) {
            for (ItemStack s : taken) announceUnique(s, victim, killer);
        }
    }

    private void announceUnique(ItemStack s, Player victim, Player killer) {
        if (!plugin.items().isUnique(s)) return;
        Bukkit.broadcastMessage(Text.c(Text.PREFIX + "&c" + killer.getName() + " &7defeated &c" + victim.getName()
                + " &7and the ONE OF A KIND " + s.getItemMeta().getDisplayName() + " &7is up for grabs!"));
        for (Player o : Bukkit.getOnlinePlayers()) o.playSound(o.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.3f, 1.5f);
    }

    // ------------------------------------------------------------------ unique protection

    @EventHandler(ignoreCancelled = true)
    public void onItemDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Item item && plugin.items().isUnique(item.getItemStack())) {
            e.setCancelled(true);
            if (e.getCause() == EntityDamageEvent.DamageCause.VOID) {
                // Never lose a one-of-a-kind item to the void - bring it back to world spawn.
                item.teleport(item.getWorld().getSpawnLocation());
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onItemBurn(EntityCombustEvent e) {
        if (e.getEntity() instanceof Item item && plugin.items().isUnique(item.getItemStack())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDespawn(ItemDespawnEvent e) {
        if (plugin.items().isUnique(e.getEntity().getItemStack())) e.setCancelled(true);
    }

    /** Custom items can't be used as crafting ingredients (stops Star Fragments turning into sea lanterns, etc). */
    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        for (ItemStack s : e.getInventory().getMatrix()) {
            if (plugin.items().getId(s) != null) {
                e.getInventory().setResult(null);
                return;
            }
        }
    }
}
