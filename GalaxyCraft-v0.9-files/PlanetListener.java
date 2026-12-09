package dev.galaxycraft.planets;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.crates.CrateManager;
import dev.galaxycraft.items.CustomItemDef;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;

import java.util.concurrent.ThreadLocalRandom;

public class PlanetListener implements Listener {

    private final GalaxyCraft plugin;

    public PlanetListener(GalaxyCraft plugin) {
        this.plugin = plugin;
    }

    /** Mobs killed by players on planets drop Star Fragments and sometimes loot crates. */
    @EventHandler
    public void onMobDeath(EntityDeathEvent e) {
        if (e.getEntity() instanceof Player) return;
        Player killer = e.getEntity().getKiller();
        if (killer == null) return;
        Planet planet = plugin.planets().byWorld(e.getEntity().getWorld());
        if (planet == null) return;
        ThreadLocalRandom r = ThreadLocalRandom.current();

        if (planet.fragmentsMax() > 0 && !plugin.items().fragmentsOnlyFromQuests()) {
            CustomItemDef currency = plugin.items().get(plugin.getConfig().getString("currency-item", "star_fragment"));
            int amount = r.nextInt(planet.fragmentsMin(), planet.fragmentsMax() + 1);
            if (currency != null && amount > 0) e.getDrops().add(plugin.items().create(currency, amount));
        }
        CrateManager.CrateDef crate = plugin.crates().get(planet.mobCrate());
        if (crate != null && r.nextDouble() < planet.mobCrateChance()) {
            e.getDrops().add(plugin.crates().createCrateItem(crate, 1));
        }
    }

    @EventHandler
    public void onStarMapClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof PlanetManager.StarMap map)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getRawSlot() >= e.getView().getTopInventory().getSize()) return;
        Planet planet = plugin.planets().get(map.planetAt(e.getRawSlot()));
        if (planet == null) return;
        p.closeInventory();
        // Teleport on the next tick - teleporting inside an inventory click can glitch.
        org.bukkit.Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) plugin.planets().travel(p, planet);
        });
    }

    @EventHandler
    public void onStarMapDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof PlanetManager.StarMap) e.setCancelled(true);
    }
}
