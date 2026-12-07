package dev.galaxycraft.stats;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.items.CustomItemDef;
import dev.galaxycraft.util.Gui;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Player stats for the /top leaderboards. */
public class Stats implements Listener {

    public static class Entry {
        String name = "?";
        int fragments;
        int bossKills;
        int bounties;
        int bestStreak;
        int quests;
    }

    private final GalaxyCraft plugin;
    private final File file;
    private final Map<UUID, Entry> data = new HashMap<>();
    private boolean dirty;

    public Stats(GalaxyCraft plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "stats.yml");
        load();
    }

    private void load() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = y.getConfigurationSection("players");
        if (root == null) return;
        for (String key : root.getKeys(false)) {
            try {
                Entry e = new Entry();
                e.name = root.getString(key + ".name", "?");
                e.fragments = root.getInt(key + ".fragments");
                e.bossKills = root.getInt(key + ".boss-kills");
                e.bounties = root.getInt(key + ".bounties");
                e.bestStreak = root.getInt(key + ".best-streak");
                e.quests = root.getInt(key + ".quests");
                data.put(UUID.fromString(key), e);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<UUID, Entry> en : data.entrySet()) {
            String p = "players." + en.getKey() + ".";
            Entry e = en.getValue();
            y.set(p + "name", e.name);
            y.set(p + "fragments", e.fragments);
            y.set(p + "boss-kills", e.bossKills);
            y.set(p + "bounties", e.bounties);
            y.set(p + "best-streak", e.bestStreak);
            y.set(p + "quests", e.quests);
        }
        try {
            y.save(file);
            dirty = false;
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save stats.yml: " + ex.getMessage());
        }
    }

    private Entry get(Player p) {
        Entry e = data.computeIfAbsent(p.getUniqueId(), k -> new Entry());
        if (!p.getName().equals(e.name)) {
            e.name = p.getName();
            dirty = true;
        }
        return e;
    }

    public String nameOf(UUID u) {
        Entry e = data.get(u);
        if (e != null && !"?".equals(e.name)) return e.name;
        String n = Bukkit.getOfflinePlayer(u).getName();
        return n == null ? "?" : n;
    }

    public void addBossKill(Player p) { get(p).bossKills++; dirty = true; }
    public void addBounty(Player p) { get(p).bounties++; dirty = true; }
    public void addQuest(Player p) { get(p).quests++; dirty = true; }
    public int quests(Player p) { return get(p).quests; }

    public void streak(Player p, int streak) {
        Entry e = get(p);
        if (streak > e.bestStreak) {
            e.bestStreak = streak;
            dirty = true;
        }
    }

    /** Updates everyone's Star Fragment count (inventory + ender chest). Runs every 30 seconds. */
    public void scan() {
        CustomItemDef cur = plugin.items().currency();
        if (cur != null) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                int n = count(p.getInventory().getContents(), cur.id()) + count(p.getEnderChest().getContents(), cur.id())
                        + plugin.bank().banked(p.getUniqueId());
                Entry e = get(p);
                if (e.fragments != n) {
                    e.fragments = n;
                    dirty = true;
                }
            }
        }
        if (dirty) save();
    }

    private int count(ItemStack[] items, String id) {
        int n = 0;
        for (ItemStack s : items) if (id.equals(plugin.items().getId(s))) n += s.getAmount();
        return n;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        get(e.getPlayer());
    }

    // ------------------------------------------------------------------ /top menu

    public void open(Player p) {
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 27, Text.c("&6★ &eGalaxy Leaderboards"));
        h.inventory = inv;
        for (int i = 0; i < 27; i++) inv.setItem(i, Gui.filler());

        Map<String, Integer> explorers = new HashMap<>();
        for (Map.Entry<UUID, Integer> e : plugin.planets().discoveryCounts().entrySet()) explorers.put(nameOf(e.getKey()), e.getValue());

        Map<String, Integer> rich = new HashMap<>();
        Map<String, Integer> bosses = new HashMap<>();
        Map<String, Integer> hunters = new HashMap<>();
        Map<String, Integer> streaks = new HashMap<>();
        Map<String, Integer> questers = new HashMap<>();
        for (Entry e : data.values()) {
            rich.put(e.name, e.fragments);
            bosses.put(e.name, e.bossKills);
            hunters.put(e.name, e.bounties);
            streaks.put(e.name, e.bestStreak);
            questers.put(e.name, e.quests);
        }

        Map<String, Integer> mythics = new HashMap<>();
        for (String id : plugin.uniques().all().keySet()) {
            String holder = plugin.uniques().holder(id);
            if (holder != null) mythics.merge(holder, 1, Integer::sum);
        }

        inv.setItem(10, board(Material.COMPASS, "&aTop Explorers", explorers, "planets"));
        inv.setItem(11, board(Material.PRISMARINE_CRYSTALS, "&bRichest Players", rich, "fragments"));
        inv.setItem(12, board(Material.NETHER_STAR, "&dMythic Hoarders", mythics, "relics"));
        inv.setItem(14, board(Material.WITHER_SKELETON_SKULL, "&cBoss Slayers", bosses, "bosses"));
        inv.setItem(15, board(Material.CROSSBOW, "&6Bounty Hunters", hunters, "bounties"));
        inv.setItem(16, board(Material.CLOCK, "&eBest Daily Streaks", streaks, "days"));
        inv.setItem(22, board(Material.WRITABLE_BOOK, "&aQuest Masters", questers, "quests"));
        p.openInventory(inv);
    }

    private ItemStack board(Material icon, String title, Map<String, Integer> values, String unit) {
        List<Map.Entry<String, Integer>> list = new ArrayList<>(values.entrySet());
        list.removeIf(e -> e.getValue() == null || e.getValue() <= 0);
        list.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        List<String> lore = new ArrayList<>();
        lore.add("");
        String[] medals = {"&6", "&f", "&c"};
        for (int i = 0; i < Math.min(10, list.size()); i++) {
            String color = i < 3 ? medals[i] : "&7";
            lore.add(color + "#" + (i + 1) + " " + list.get(i).getKey() + " &8- &f" + list.get(i).getValue() + " " + unit);
        }
        if (list.isEmpty()) lore.add("&8Nobody yet - be the first!");
        return Gui.item(icon, title, lore);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    static class Holder implements InventoryHolder {
        Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
