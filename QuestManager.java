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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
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

/** Daily quests: each player gets a few random quests per day, with rewards and a bonus for finishing all. */
public class QuestManager implements Listener {

    record QuestDef(String id, String name, String description, String type, Set<String> targets, String planet,
                    int amount, int fragments, String crate) {}

    static class PlayerQuests {
        long day;
        List<String> active = new ArrayList<>();
        Map<String, Integer> progress = new HashMap<>();
        Set<String> done = new HashSet<>();
        boolean bonus;
    }

    private final GalaxyCraft plugin;
    private final File dataFile;
    private final Map<String, QuestDef> defs = new LinkedHashMap<>();
    private final Map<UUID, PlayerQuests> players = new HashMap<>();
    private final LinkedHashSet<String> placedBlocks = new LinkedHashSet<>();
    private boolean dirty;

    public QuestManager(GalaxyCraft plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "quest-data.yml");
        loadData();
    }

    // ------------------------------------------------------------------ config + data

    public void load() {
        defs.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), "quests.yml"));
        ConfigurationSection root = y.getConfigurationSection("quests");
        if (root == null) return;
        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            if (s == null) continue;
            Set<String> targets = new HashSet<>();
            for (String t : s.getString("target", "any").toLowerCase().split("\\|")) targets.add(t.trim());
            defs.put(id, new QuestDef(id, s.getString("name", Text.pretty(id)), s.getString("description", ""),
                    s.getString("type", "KILL").toUpperCase(), targets, s.getString("planet"),
                    Math.max(1, s.getInt("amount", 1)), s.getInt("reward.fragments", 0), s.getString("reward.crate")));
        }
        plugin.getLogger().info("Loaded " + defs.size() + " quests.");
    }

    private void loadData() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        for (String key : y.getKeys(false)) {
            try {
                UUID u = UUID.fromString(key);
                PlayerQuests pq = new PlayerQuests();
                pq.day = y.getLong(key + ".day");
                pq.active = new ArrayList<>(y.getStringList(key + ".active"));
                pq.done = new HashSet<>(y.getStringList(key + ".done"));
                pq.bonus = y.getBoolean(key + ".bonus");
                ConfigurationSection prog = y.getConfigurationSection(key + ".progress");
                if (prog != null) for (String q : prog.getKeys(false)) pq.progress.put(q, prog.getInt(q));
                players.put(u, pq);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    public void save() {
        if (!dirty) return;
        YamlConfiguration y = new YamlConfiguration();
        long today = today();
        for (Map.Entry<UUID, PlayerQuests> e : players.entrySet()) {
            PlayerQuests pq = e.getValue();
            if (pq.day < today - 1) continue; // old data isn't needed any more
            String k = e.getKey().toString();
            y.set(k + ".day", pq.day);
            y.set(k + ".active", pq.active);
            y.set(k + ".done", new ArrayList<>(pq.done));
            y.set(k + ".bonus", pq.bonus);
            for (Map.Entry<String, Integer> p : pq.progress.entrySet()) y.set(k + ".progress." + p.getKey(), p.getValue());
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

    /** The player's quests for today, picking new ones if the day has changed. */
    private PlayerQuests quests(Player p) {
        PlayerQuests pq = players.get(p.getUniqueId());
        long today = today();
        boolean stale = pq == null || pq.day != today;
        if (!stale) {
            for (String id : pq.active) if (!defs.containsKey(id)) stale = true; // quest removed from quests.yml
        }
        if (stale) {
            pq = new PlayerQuests();
            pq.day = today;
            List<String> pool = new ArrayList<>(defs.keySet());
            Collections.shuffle(pool);
            int n = Math.min(pool.size(), Math.max(1, plugin.getConfig().getInt("quests.per-day", 3)));
            pq.active.addAll(pool.subList(0, n));
            players.put(p.getUniqueId(), pq);
            dirty = true;
        }
        return pq;
    }

    // ------------------------------------------------------------------ progress

    /** Called by everything that can count toward a quest. */
    public void progress(Player p, String type, String target, int amount) {
        if (p == null || defs.isEmpty()) return;
        PlayerQuests pq = quests(p);
        String t = target == null ? "any" : target.toLowerCase();
        for (String id : pq.active) {
            if (pq.done.contains(id)) continue;
            QuestDef q = defs.get(id);
            if (q == null || !q.type().equals(type)) continue;
            if (!q.targets().contains("any") && !q.targets().contains(t)) continue;
            if (q.planet() != null) {
                Planet here = plugin.planets().byWorld(p.getWorld());
                if (here == null || !here.id().equalsIgnoreCase(q.planet())) continue;
            }
            int now = pq.progress.merge(id, amount, Integer::sum);
            dirty = true;
            if (now >= q.amount()) complete(p, pq, q);
            else if (q.amount() >= 5 && now % Math.max(1, q.amount() / 4) == 0) {
                Text.msg(p, "&7Quest &e" + q.name() + "&7: " + now + "/" + q.amount());
            }
        }
    }

    private void complete(Player p, PlayerQuests pq, QuestDef q) {
        pq.done.add(q.id());
        dirty = true;
        if (q.fragments() > 0) plugin.items().giveCurrency(p, q.fragments());
        CrateManager.CrateDef crate = plugin.crates().get(q.crate());
        if (crate != null) Gui.give(p, plugin.crates().createCrateItem(crate, 1));
        plugin.stats().addQuest(p);
        p.sendTitle(Text.c("&a&lQUEST COMPLETE"), Text.c("&e" + q.name()), 5, 40, 10);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1.2f);
        Text.msg(p, "&a✔ Quest complete: &e" + q.name() + " &7- reward: " + rewardText(q));

        if (!pq.bonus && pq.done.containsAll(pq.active)) {
            pq.bonus = true;
            int bonusFrags = plugin.getConfig().getInt("quests.bonus-fragments", 20);
            plugin.items().giveCurrency(p, bonusFrags);
            CrateManager.CrateDef bonusCrate = plugin.crates().get(plugin.getConfig().getString("quests.bonus-crate", "nebula_cache"));
            if (bonusCrate != null) Gui.give(p, plugin.crates().createCrateItem(bonusCrate, 1));
            Text.msg(p, "&6&l★ ALL DAILY QUESTS DONE! &7Bonus: &b" + bonusFrags + " fragments"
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
        PlayerQuests pq = players.get(p.getUniqueId());
        if (pq == null || pq.day != today() || !pq.done.containsAll(pq.active)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) Text.msg(p, "&eYou have daily quests waiting! Type &6/quests &eto see them.");
            }, 140L);
        }
    }

    // ------------------------------------------------------------------ /quests menu

    public void open(Player p) {
        PlayerQuests pq = quests(p);
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 27, Text.c("&2⚑ &aDaily Quests"));
        h.inventory = inv;
        for (int i = 0; i < 27; i++) inv.setItem(i, Gui.filler());

        int[] slots = pq.active.size() <= 3 ? new int[]{11, 13, 15} : new int[]{10, 11, 12, 13, 14, 15, 16};
        for (int i = 0; i < pq.active.size() && i < slots.length; i++) {
            QuestDef q = defs.get(pq.active.get(i));
            if (q == null) continue;
            int prog = Math.min(q.amount(), pq.progress.getOrDefault(q.id(), 0));
            boolean done = pq.done.contains(q.id());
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
            inv.setItem(slots[i], icon);
        }

        LocalDateTime t = LocalDateTime.now(ZoneId.systemDefault());
        long mins = t.until(t.toLocalDate().plusDays(1).atStartOfDay(), ChronoUnit.MINUTES);
        CrateManager.CrateDef bonus = plugin.crates().get(plugin.getConfig().getString("quests.bonus-crate", "nebula_cache"));
        inv.setItem(22, Gui.item(Material.CLOCK, "&6New quests in " + (mins / 60) + "h " + (mins % 60) + "m",
                "&7Finish all of today's quests for a bonus:",
                "&b" + plugin.getConfig().getInt("quests.bonus-fragments", 20) + " fragments"
                        + (bonus != null ? " &7+ " + bonus.name() : ""),
                pq.bonus ? "&a✔ Bonus claimed!" : "&8" + pq.done.size() + "/" + pq.active.size() + " done"));
        p.openInventory(inv);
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
