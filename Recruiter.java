package dev.galaxycraft.villagers;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.items.CustomItemDef;
import dev.galaxycraft.util.Gui;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** /recruit - buy a villager with the job you choose, paid in Star Fragments. */
public class Recruiter implements Listener {

    /** Profession key -> workstation block used as the menu icon. */
    private static final LinkedHashMap<String, Material> JOBS = new LinkedHashMap<>();

    static {
        JOBS.put("librarian", Material.LECTERN);
        JOBS.put("farmer", Material.COMPOSTER);
        JOBS.put("armorer", Material.BLAST_FURNACE);
        JOBS.put("weaponsmith", Material.GRINDSTONE);
        JOBS.put("toolsmith", Material.SMITHING_TABLE);
        JOBS.put("cleric", Material.BREWING_STAND);
        JOBS.put("cartographer", Material.CARTOGRAPHY_TABLE);
        JOBS.put("fletcher", Material.FLETCHING_TABLE);
        JOBS.put("fisherman", Material.BARREL);
        JOBS.put("butcher", Material.SMOKER);
        JOBS.put("leatherworker", Material.CAULDRON);
        JOBS.put("mason", Material.STONECUTTER);
        JOBS.put("shepherd", Material.LOOM);
    }

    private static final Map<String, String> SELLS = Map.ofEntries(
            Map.entry("librarian", "enchanted books (Mending!)"),
            Map.entry("farmer", "food, buys crops"),
            Map.entry("armorer", "iron & diamond armor"),
            Map.entry("weaponsmith", "iron & diamond weapons"),
            Map.entry("toolsmith", "iron & diamond tools"),
            Map.entry("cleric", "ender pearls, redstone"),
            Map.entry("cartographer", "maps, banners"),
            Map.entry("fletcher", "arrows, bows"),
            Map.entry("fisherman", "fish, campfires"),
            Map.entry("butcher", "cooked meat"),
            Map.entry("leatherworker", "leather armor, saddles"),
            Map.entry("mason", "stone & terracotta blocks"),
            Map.entry("shepherd", "wool, beds, paintings"));

    private final GalaxyCraft plugin;
    private final Map<UUID, Long> cooldowns = new HashMap<>();

    public Recruiter(GalaxyCraft plugin) {
        this.plugin = plugin;
    }

    private int price(String job) {
        return plugin.getConfig().getInt("villagers.prices." + job, plugin.getConfig().getInt("villagers.price", 32));
    }

    private String currencyName() {
        CustomItemDef c = plugin.items().currency();
        return c == null ? "Star Fragments" : c.name() + "s";
    }

    public void open(Player p) {
        if (!plugin.getConfig().getBoolean("villagers.enabled", true)) {
            Text.msg(p, "&cVillager recruiting is turned off on this server.");
            return;
        }
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 18, Text.c("&2Villager Recruiter"));
        h.inventory = inv;
        CustomItemDef cur = plugin.items().currency();
        int have = cur == null ? 0 : plugin.items().count(p.getInventory(), cur.id());
        int slot = 0;
        for (Map.Entry<String, Material> e : JOBS.entrySet()) {
            String job = e.getKey();
            int cost = price(job);
            inv.setItem(slot, Gui.item(e.getValue(), "&a" + Text.pretty(job),
                    List.of("&7Trades: &f" + SELLS.getOrDefault(job, "?"),
                            "",
                            "&7Cost: &b" + cost + " " + currencyName(),
                            have >= cost ? "&eClick to recruit!" : "&cYou have " + have)));
            h.slots.put(slot, job);
            slot++;
        }
        inv.setItem(17, Gui.item(Material.EMERALD, "&aHow it works",
                "&7Pick a job and a villager appears", "&7right where you're standing.",
                "&7Its job is locked, so it keeps", "&7its trades forever.",
                "&8Tip: build it a little room first!"));
        p.openInventory(inv);
    }

    private void recruit(Player p, String job) {
        long now = System.currentTimeMillis();
        Long last = cooldowns.get(p.getUniqueId());
        if (last != null && now - last < 3000) return;

        Villager.Profession prof = null;
        try {
            prof = Registry.VILLAGER_PROFESSION.get(NamespacedKey.minecraft(job));
        } catch (Exception ignored) {
        }
        if (prof == null) {
            Text.msg(p, "&cThat job isn't available on this server version.");
            return;
        }
        CustomItemDef cur = plugin.items().currency();
        int cost = price(job);
        if (cur == null || !plugin.items().remove(p.getInventory(), cur.id(), cost)) {
            Text.msg(p, "&cYou need &b" + cost + " " + currencyName() + "&c to recruit a " + Text.pretty(job) + ".");
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
            return;
        }
        cooldowns.put(p.getUniqueId(), now);

        Location loc = p.getLocation();
        Villager v = loc.getWorld().spawn(loc, Villager.class);
        v.setProfession(prof);
        v.setVillagerLevel(1);
        v.setVillagerExperience(1); // any experience locks the job so it never resets
        loc.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, loc.clone().add(0, 1, 0), 30, 0.5, 0.8, 0.5, 0);
        p.playSound(loc, Sound.ENTITY_VILLAGER_CELEBRATE, 1f, 1f);
        Text.msg(p, "&aA " + Text.pretty(job) + " joined your crew! &7(-" + cost + " " + currencyName() + ")");
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        String job = h.slots.get(e.getRawSlot());
        if (job == null) return;
        p.closeInventory();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) recruit(p, job);
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    static class Holder implements InventoryHolder {
        final Map<Integer, String> slots = new HashMap<>();
        Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
