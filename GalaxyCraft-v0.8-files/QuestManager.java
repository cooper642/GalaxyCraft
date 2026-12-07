package dev.galaxycraft.quests;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.crates.CrateManager;
import dev.galaxycraft.items.CustomItemDef;
import dev.galaxycraft.planets.Planet;
import dev.galaxycraft.util.Gui;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.IOException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Daily quests (new every day) and weekly quests (new every Monday), with rewards and
 * a bonus for finishing a whole set.
 */
public class QuestManager implements Listener {

    record QuestDef(String id, String name, String description, String type, Set<String> targets, String planet,
                    int amount, int fragments, String crate) {}

    static class QuestSet {
        long period = -1;
        List<String> active = new ArrayList<>();
        Map<String, Integer> progress = new HashMap<>();
        Set<String> done = new HashSet<>();
        boolean bonus;
    }

    static class PlayerData {
        QuestSet daily = new QuestSet();
        QuestSet weekly = new QuestSet();
    }

    private final GalaxyCraft plugin;
    private final File dataFile;
    private final Map<String, QuestDef> dailyDefs = new LinkedHashMap<>();
    private final Map<String, QuestDef> weeklyDefs = new LinkedHashMap<>();
    private final Map<UUID, PlayerData> players = new HashMap<>();
    private final LinkedHashSet<String> placedBlocks = new LinkedHashSet<>();
    private boolean dirty;

    public QuestManager(GalaxyCraft plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "quest-data.yml");
        loadData();
    }

    // ------------------------------------------------------------------ config

    public void load() {
        readDefs("quests.yml", dailyDefs);
        readDefs("weekly-quests.yml", weeklyDefs);
        plugin.getLogger().info("Loaded " + dailyDefs.size() + " daily and " + weeklyDefs.size() + " weekly quests.");
    }

    private void readDefs(String fileName, Map<String, QuestDef> into) {
        into.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), fileName));
        ConfigurationSection root = y.getConfigurationSection("quests");
        if (root == null) return;
        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            if (s == null) continue;
            Set<String> targets = new HashSet<>();
            for (String t : s.getString("target", "any").toLowerCase().split("\\|")) targets.add(t.trim());
            into.put(id, new QuestDef(id, s.getString("name", Text.pretty(id)), s.getString("description", ""),
                    s.getString("type", "KILL").toUpperCase(), targets, s.getString("planet"),
                    Math.max(1, s.getInt("amount", 1)), s.getInt("reward.fragments", 0), s.getString("reward.crate")));
        }
    }

    // ------------------------------------------------------------------ data

    private void loadData() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        for (String key : y.getKeys(false)) {
            try {
                UUID u = UUID.fromString(key);
                PlayerData pd = new PlayerData();
                pd.daily = readSet(y.getConfigurationSection(key + ".daily"));
                pd.weekly = readSet(y.getConfigurationSection(key + ".weekly"));
                players.put(u, pd);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private static QuestSet readSet(ConfigurationSection s) {
        QuestSet qs = new QuestSet();
        if (s == null) return qs;
        qs.period = s.getLong("period", -1);
        qs.active = new ArrayList<>(s.getStringList("active"));
        qs.done = new HashSet<>(s.getStringList("done"));
        qs.bonus = s.getBoolean("bonus");
        ConfigurationSection prog = s.getConfigurationSection("progress");
        if (prog != null) for (String q : prog.getKeys(false)) qs.progress.put(q, prog.getInt(q));
        return qs;
    }

    private static void writeSet(YamlConfiguration y, String path, QuestSet qs) {
        y.set(path + ".period", qs.period);
        y.set(path + ".active", qs.active);
        y.set(path + ".done", new ArrayList<>(qs.done));
        y.set(path + ".bonus", qs.bonus);
        for (Map.Entry<String, Integer> p : qs.progress.entrySet()) y.set(path + ".progress." + p.getKey(), p.getValue());
    }

    public void save() {
        if (!dirty) return;
        YamlConfiguration y = new YamlConfiguration();
        long week = thisWeek();
        for (Map.Entry<UUID, PlayerData> e : players.entrySet()) {
            if (e.getValue().weekly.period < week && e.getValue().daily.period < today() - 1) continue; // stale
            writeSet(y, e.getKey() + ".daily", e.getValue().daily);
            writeSet(y, e.getKey() + ".weekly", e.getValue().weekly);
        }
        try {
            y.save(dataFile);
            dirty = false;
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save quest-data.yml: " + ex.getMessage());
        }
    }

    private static long today() {
        return LocalDate.now(ZoneId.systemDefault()).toEpochDay();
    }

    private static long thisWeek() {
        return LocalDate.now(ZoneId.systemDefault()).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay();
    }

    private int dailyCount(Player p) {
        return Math.max(1, plugin.getConfig().getInt("quests.per-day", 3)) + plugin.upgrades().level(p, "quest_computer");
    }

    private int weeklyCount() {
        return Math.max(1, plugin.getConfig().getInt("quests.weekly-per-week", 3));
    }

    /** Makes sure the set is for the current period and has the right number of quests. */
    private void refresh(QuestSet qs, long period, Map<String, QuestDef> defs, int count) {
        boolean stale = qs.period != period;
        if (!stale) for (String id : qs.active) if (!defs.containsKey(id)) stale = true;
        if (stale) {
            qs.period = period;
            qs.active.clear();
            qs.progress.clear();
            qs.done.clear();
            qs.bonus = false;
            dirty = true;
        }
        if (qs.active.size() < count) {
            List<String> pool = new ArrayList<>(defs.keySet());
            pool.removeAll(qs.active);
            Collections.shuffle(pool);
            while (qs.active.size() < count && !pool.isEmpty()) {
                qs.active.add(pool.remove(0));
                qs.bonus = false; // a new quest was added, so the "all done" bonus can be earned again
                dirty = true;
            }
        }
    }

    private PlayerData data(Player p) {
        PlayerData pd = players.computeIfAbsent(p.getUniqueId(), k -> new PlayerData());
        refresh(pd.daily, today(), dailyDefs, Math.min(dailyCount(p), dailyDefs.size()));
        refresh(pd.weekly, thisWeek(), weeklyDefs, Math.min(weeklyCount(), weeklyDefs.size()));
        return pd;
    }

    // ------------------------------------------------------------------ progress

    /** Called by everything that can count toward a quest. */
    public void progress(Player p, String type, String target, int amount) {
        if (p == null) return;
        PlayerData pd = data(p);
        int amt = amount * Math.max(1, plugin.events().questMultiplier());
        String t = target == null ? "any" : target.toLowerCase();
        progressSet(p, pd.daily, dailyDefs, type, t, amt, false);
        progressSet(p, pd.weekly, weeklyDefs, type, t, amt, true);
    }

    private void progressSet(Player p, QuestSet qs, Map<String, QuestDef> defs, String type, String t, int amt, boolean weekly) {
        for (String id : new ArrayList<>(qs.active)) {
            if (qs.done.contains(id)) continue;
            QuestDef q = defs.get(id);
            if (q == null || !q.type().equals(type)) continue;
            if (!q.targets().contains("any") && !q.targets().contains(t)) continue;
            if (q.planet() != null) {
                Planet here = plugin.planets().byWorld(p.getWorld());
                if (here == null || !here.id().equalsIgnoreCase(q.planet())) continue;
            }
            int before = qs.progress.getOrDefault(id, 0);
            int now = before + amt;
            qs.progress.put(id, now);
            dirty = true;
            if (now >= q.amount()) {
                complete(p, qs, q, weekly);
            } else if (q.amount() >= 5) {
                int step = Math.max(1, q.amount() / 4);
                if (now / step > before / step) Text.msg(p, "&7" + (weekly ? "Weekly" : "Quest") + " &e" + q.name() + "&7: " + now + "/" + q.amount());
            }
        }
    }

    private void complete(Player p, QuestSet qs, QuestDef q, boolean weekly) {
        qs.done.add(q.id());
        dirty = true;
        if (q.fragments() > 0) plugin.items().giveCurrency(p, q.fragments());
        CrateManager.CrateDef crate = plugin.crates().get(q.crate());
        if (crate != null) Gui.give(p, plugin.crates().createCrateItem(crate, 1));
        plugin.stats().addQuest(p);
        p.sendTitle(Text.c(weekly ? "&6&lWEEKLY QUEST COMPLETE" : "&a&lQUEST COMPLETE"), Text.c("&e" + q.name()), 5, 40, 10);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, weekly ? 0.9f : 1.2f);
        Text.msg(p, (weekly ? "&6★ Weekly" : "&a✔ Quest") + " complete: &e" + q.name() + " &7- reward: " + rewardText(q));
        plugin.ranks().check(p);
        if (!weekly) progress(p, "QUEST", "any", 1); // counts toward "complete daily quests" weeklies

        if (!qs.bonus && qs.done.containsAll(qs.active)) {
            qs.bonus = true;
            String prefix = weekly ? "quests.weekly-bonus-" : "quests.bonus-";
            int bonusFrags = plugin.getConfig().getInt(prefix + "fragments", weekly ? 150 : 20);
            plugin.items().giveCurrency(p, bonusFrags);
            CrateManager.CrateDef bonusCrate = plugin.crates().get(plugin.getConfig().getString(prefix + "crate", weekly ? "relic_vault" : "nebula_cache"));
            if (bonusCrate != null) Gui.give(p, plugin.crates().createCrateItem(bonusCrate, 1));
            Text.msg(p, "&6&l★ ALL " + (weekly ? "WEEKLY" : "DAILY") + " QUESTS DONE! &7Bonus: &b" + bonusFrags + " fragments"
                    + (bonusCrate != null ? " &7+ " + bonusCrate.name() : ""));
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 0.8f);
        }
    }

    private String rewardText(QuestDef q) {
        CustomItemDef cur = plugin.items().currency();
        String s = q.fragments() > 0 ? "&b" + q.fragments() + " " + (cur == null ? "fragments" : cur.name() + "s") : "";
        CrateManager.CrateDef c = plugin.crates().get(q.crate());
        if (c != null) s += (s.isEmpty() ? "" : " &7+ ") + c.name();
        return s.isEmpty() ? "&7nothing" : s;
    }

    // ------------------------------------------------------------------ events

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(EntityDeathEvent e) {
        Player killer = e.getEntity().getKiller();
        if (killer == null) return;
        if (e.getEntity() instanceof Player victim) {
            if (!victim.equals(killer)) progress(killer, "PVP", "any", 1);
        } else {
            progress(killer, "KILL", e.getEntity().getType().getKey().getKey(), 1);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        placedBlocks.add(key(e.getBlock()));
        if (placedBlocks.size() > 50000) {
            Iterator<String> it = placedBlocks.iterator();
            for (int i = 0; i < 10000 && it.hasNext(); i++) {
                it.next();
                it.remove();
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (e.getPlayer().getGameMode() == GameMode.CREATIVE) return;
        if (placedBlocks.remove(key(e.getBlock()))) return; // no farming by placing and breaking the same block
        progress(e.getPlayer(), "MINE", e.getBlock().getType().getKey().getKey(), 1);
    }

    private static String key(Block b) {
        return b.getWorld().getName() + ":" + b.getX() + ":" + b.getY() + ":" + b.getZ();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (e.getState() == PlayerFishEvent.State.CAUGHT_FISH) progress(e.getPlayer(), "FISH", "any", 1);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            PlayerData pd = data(p);
            if (!pd.daily.done.containsAll(pd.daily.active) || !pd.weekly.done.containsAll(pd.weekly.active)) {
                Text.msg(p, "&eYou have quests waiting! Type &6/quests &eto see them.");
            }
        }, 140L);
    }

    // ------------------------------------------------------------------ /quests menu

    public void open(Player p) {
        PlayerData pd = data(p);
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 36, Text.c("&2⚑ &aQuests"));
        h.inventory = inv;
        for (int i = 0; i < 36; i++) inv.setItem(i, Gui.filler());

        LocalDateTime t = LocalDateTime.now(ZoneId.systemDefault());
        long mins = t.until(t.toLocalDate().plusDays(1).atStartOfDay(), ChronoUnit.MINUTES);
        long weekMins = t.until(LocalDate.ofEpochDay(thisWeek()).plusDays(7).atStartOfDay(), ChronoUnit.MINUTES);

        CrateManager.CrateDef dBonus = plugin.crates().get(plugin.getConfig().getString("quests.bonus-crate", "nebula_cache"));
        inv.setItem(4, Gui.item(Material.SUNFLOWER, "&e&lDaily Quests",
                "&7New quests in &f" + (mins / 60) + "h " + (mins % 60) + "m",
                "&7Finish all for: &b" + plugin.getConfig().getInt("quests.bonus-fragments", 20) + " fragments"
                        + (dBonus != null ? " &7+ " + dBonus.name() : ""),
                pd.daily.bonus ? "&a✔ Bonus claimed!" : "&8" + pd.daily.done.size() + "/" + pd.daily.active.size() + " done"));
        CrateManager.CrateDef wBonus = plugin.crates().get(plugin.getConfig().getString("quests.weekly-bonus-crate", "relic_vault"));
        inv.setItem(22, Gui.item(Material.NETHER_STAR, "&6&lWeekly Quests",
                "&7New quests in &f" + (weekMins / 1440) + "d " + ((weekMins % 1440) / 60) + "h",
                "&7Finish all for: &b" + plugin.getConfig().getInt("quests.weekly-bonus-fragments", 150) + " fragments"
                        + (wBonus != null ? " &7+ " + wBonus.name() : ""),
                pd.weekly.bonus ? "&a✔ Bonus claimed!" : "&8" + pd.weekly.done.size() + "/" + pd.weekly.active.size() + " done"));

        place(inv, pd.daily, dailyDefs, 9);
        place(inv, pd.weekly, weeklyDefs, 27);
        p.openInventory(inv);
    }

    private void place(Inventory inv, QuestSet qs, Map<String, QuestDef> defs, int rowStart) {
        int n = Math.min(qs.active.size(), 7);
        int[] layout = switch (n) {
            case 1 -> new int[]{4};
            case 2 -> new int[]{3, 5};
            case 3 -> new int[]{2, 4, 6};
            case 4 -> new int[]{1, 3, 5, 7};
            case 5 -> new int[]{0, 2, 4, 6, 8};
            default -> new int[]{1, 2, 3, 4, 5, 6, 7};
        };
        for (int i = 0; i < n; i++) {
            QuestDef q = defs.get(qs.active.get(i));
            if (q == null) continue;
            inv.setItem(rowStart + layout[i], questIcon(qs, q));
        }
    }

    private ItemStack questIcon(QuestSet qs, QuestDef q) {
        int prog = Math.min(q.amount(), qs.progress.getOrDefault(q.id(), 0));
        boolean done = qs.done.contains(q.id());
        List<String> lore = new ArrayList<>();
        lore.add("&7" + q.description());
        if (q.planet() != null) {
            Planet pl = plugin.planets().get(q.planet());
            lore.add("&8Only counts on " + (pl == null ? q.planet() : pl.display()));
        }
        lore.add("");
        lore.add(bar(prog, q.amount()) + " &f" + prog + "/" + q.amount());
        lore.add("");
        lore.add("&7Reward: " + rewardText(q));
        lore.add(done ? "&a&l✔ COMPLETE" : "&eIn progress...");
        ItemStack icon = Gui.item(done ? Material.LIME_DYE : icon(q.type()), (done ? "&a" : "&e") + q.name(), lore);
        if (done) {
            ItemMeta m = icon.getItemMeta();
            if (m != null) {
                m.setEnchantmentGlintOverride(true);
                icon.setItemMeta(m);
            }
        }
        return icon;
    }

    private static String bar(int prog, int max) {
        int filled = (int) Math.round(10.0 * prog / max);
        return "&a" + "■".repeat(filled) + "&8" + "■".repeat(10 - filled);
    }

    private static Material icon(String type) {
        return switch (type) {
            case "KILL" -> Material.IRON_SWORD;
            case "PVP" -> Material.DIAMOND_SWORD;
            case "BOSS" -> Material.WITHER_SKELETON_SKULL;
            case "VISIT" -> Material.COMPASS;
            case "CRATE" -> Material.CHEST;
            case "FORGE" -> Material.ANVIL;
            case "MINE" -> Material.IRON_PICKAXE;
            case "FISH" -> Material.FISHING_ROD;
            case "TRADE" -> Material.EMERALD;
            case "SELL" -> Material.GOLD_INGOT;
            case "QUEST" -> Material.WRITABLE_BOOK;
            default -> Material.PAPER;
        };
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
