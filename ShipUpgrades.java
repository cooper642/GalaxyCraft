package dev.galaxycraft.upgrades;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.items.CustomItemDef;
import dev.galaxycraft.util.Gui;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** /upgrades - permanent personal upgrades bought with Star Fragments. */
public class ShipUpgrades implements Listener {

    record Upgrade(String id, String name, Material icon, int[] costs, String[] perLevel) {}

    private static final Map<String, Upgrade> UPGRADES = new LinkedHashMap<>();

    static {
        add(new Upgrade("warp_drive", "&bWarp Drive", Material.ENDER_EYE, new int[]{50, 100, 200},
                new String[]{"Warp cooldown -25%", "Warp cooldown -50%", "Warp cooldown -75%"}));
        add(new Upgrade("shields", "&9Deflector Shields", Material.SHIELD, new int[]{75, 150, 300},
                new String[]{"+1 defense at all times", "+2 defense at all times", "+3 defense at all times"}));
        add(new Upgrade("oxygen_recycler", "&3Oxygen Recycler", Material.GLASS_BOTTLE, new int[]{100, 250},
                new String[]{"Half damage when out of air", "Breathe on airless planets, no helmet needed"}));
        add(new Upgrade("cargo_hold", "&6Cargo Hold", Material.CHEST_MINECART, new int[]{40, 80, 160},
                new String[]{"+2 Auction House listings", "+4 Auction House listings", "+6 Auction House listings"}));
        add(new Upgrade("quest_computer", "&aQuest Computer", Material.WRITABLE_BOOK, new int[]{300},
                new String[]{"+1 daily quest every day"}));
    }

    private static void add(Upgrade u) {
        UPGRADES.put(u.id(), u);
    }

    private final GalaxyCraft plugin;
    private final File file;
    private final YamlConfiguration data;
    private final Map<String, Integer> cache = new HashMap<>();

    public ShipUpgrades(GalaxyCraft plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "upgrades.yml");
        this.data = YamlConfiguration.loadConfiguration(file);
    }

    public int level(Player p, String id) {
        String k = p.getUniqueId() + "." + id;
        return cache.computeIfAbsent(k, key -> data.getInt(key, 0));
    }

    /** Multiplier for the warp cooldown (1.0 = normal). */
    public double warpMultiplier(Player p) {
        return 1.0 - 0.25 * level(p, "warp_drive");
    }

    private String cur() {
        CustomItemDef c = plugin.items().currency();
        return c == null ? "Star Fragments" : c.name() + "s";
    }

    public void open(Player p) {
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 27, Text.c("&8⚙ Ship Upgrades"));
        h.inventory = inv;
        for (int i = 0; i < 27; i++) inv.setItem(i, Gui.filler());
        CustomItemDef c = plugin.items().currency();
        int have = c == null ? 0 : plugin.items().count(p.getInventory(), c.id());
        int slot = 11;
        for (Upgrade u : UPGRADES.values()) {
            int lvl = level(p, u.id());
            int max = u.costs().length;
            List<String> lore = new ArrayList<>();
            lore.add("&7Level: &f" + lvl + "/" + max);
            lore.add("");
            for (int i = 0; i < max; i++) {
                lore.add((i < lvl ? "&a✔ " : "&8• ") + "&7Lv " + (i + 1) + ": &f" + u.perLevel()[i]);
            }
            lore.add("");
            if (lvl >= max) {
                lore.add("&a&lMAXED OUT");
            } else {
                int cost = u.costs()[lvl];
                lore.add("&7Next level: &b" + cost + " " + cur());
                lore.add(have >= cost ? "&eClick to upgrade!" : "&cYou have " + have);
            }
            ItemStack icon = Gui.item(u.icon(), u.name() + (lvl > 0 ? " &7" + Text.roman(lvl) : ""), lore);
            if (lvl >= max) {
                ItemMeta m = icon.getItemMeta();
                if (m != null) {
                    m.setEnchantmentGlintOverride(true);
                    icon.setItemMeta(m);
                }
            }
            inv.setItem(slot, icon);
            h.slots.put(slot, u.id());
            slot++;
        }
        p.openInventory(inv);
    }

    private void buy(Player p, String id) {
        Upgrade u = UPGRADES.get(id);
        if (u == null) return;
        int lvl = level(p, id);
        if (lvl >= u.costs().length) {
            Text.msg(p, "&aThat upgrade is already maxed out.");
            return;
        }
        int cost = u.costs()[lvl];
        CustomItemDef c = plugin.items().currency();
        if (c == null || !plugin.items().remove(p.getInventory(), c.id(), cost)) {
            Text.msg(p, "&cYou need &b" + cost + " " + cur() + "&c for that upgrade.");
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
            return;
        }
        String k = p.getUniqueId() + "." + id;
        data.set(k, lvl + 1);
        cache.put(k, lvl + 1);
        try {
            data.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save upgrades.yml: " + ex.getMessage());
        }
        p.playSound(p.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.4f);
        Text.msg(p, "&aUpgraded " + u.name() + " &ato level " + (lvl + 1) + "! &7" + u.perLevel()[lvl]);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        String id = h.slots.get(e.getRawSlot());
        if (id == null) return;
        buy(p, id);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline()) open(p);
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
