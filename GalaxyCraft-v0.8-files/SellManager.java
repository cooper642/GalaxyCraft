package dev.galaxycraft.economy;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.crates.CrateManager;
import dev.galaxycraft.items.CustomItemDef;
import dev.galaxycraft.util.Gui;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * /sell - sell items to the server for Star Fragments (paid into your /bank).
 *   /sell        opens a chest: put items in, press SELL
 *   /sell hand   sells what you're holding
 *   /sell all    sells every plain item in your inventory (never custom gear, crates, tools, weapons or armor)
 *   /worth       shows what the item in your hand sells for
 * Prices are in sell-prices.yml. There's a daily limit so farms can't flood the economy.
 */
public class SellManager implements Listener {

    private static final int SELL_SLOTS = 45;
    private static final int INFO = 45;
    private static final int SELL_BUTTON = 49;
    private static final int CANCEL = 53;

    private final GalaxyCraft plugin;
    private YamlConfiguration cfg = new YamlConfiguration();
    private final Map<String, Double> prices = new HashMap<>();
    private final List<String[]> patterns = new ArrayList<>(); // {regex, price}

    public SellManager(GalaxyCraft plugin) {
        this.plugin = plugin;
    }

    public void load() {
        cfg = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), "sell-prices.yml"));
        prices.clear();
        patterns.clear();
        ConfigurationSection s = cfg.getConfigurationSection("prices");
        if (s != null) {
            for (String k : s.getKeys(false)) {
                String key = k.toUpperCase();
                if (key.contains("*")) patterns.add(new String[]{key.replace("*", ".*"), String.valueOf(s.getDouble(k))});
                else prices.put(key, s.getDouble(k));
            }
        }
    }

    /** Most fragments one player can earn from selling per day (0 = no limit). */
    public int dailyLimit() {
        return plugin.getConfig().getInt("sell.daily-limit", 150);
    }

    private String cur() {
        CustomItemDef c = plugin.items().currency();
        return c == null ? "Star Fragments" : c.name() + "s";
    }

    /** Star Fragments for ONE of this item, or -1 if it can't be sold. */
    public double price(ItemStack s) {
        if (s == null || s.getType().isAir()) return -1;
        String id = plugin.items().getId(s);
        if (id != null) {
            CustomItemDef d = plugin.items().get(id);
            CustomItemDef c = plugin.items().currency();
            if (d == null || d.unique() || (c != null && c.id().equals(d.id()))) return -1;
            double base = cfg.getDouble("custom-rarity-prices." + d.rarity().name(), 1);
            return base * (1 + 0.5 * plugin.items().level(s));
        }
        CrateManager.CrateDef crate = plugin.crates().getCrate(s);
        if (crate != null) {
            int cost = crate.forgeCost() > 0 ? crate.forgeCost() : 16;
            return cost * cfg.getDouble("crate-value", 0.2);
        }
        Material m = s.getType();
        String name = m.name();
        if (name.endsWith("SHULKER_BOX") || name.endsWith("BUNDLE")) return -1; // could hold other items
        if (prices.containsKey(name)) {
            double v = prices.get(name);
            return v > 0 ? v : -1;
        }
        for (String[] pat : patterns) {
            if (name.matches(pat[0])) {
                double v = Double.parseDouble(pat[1]);
                return v > 0 ? v : -1;
            }
        }
        if (m.getMaxDurability() > 0) {
            ConfigurationSection tiers = cfg.getConfigurationSection("gear-tiers");
            if (tiers != null) {
                for (String tier : tiers.getKeys(false)) {
                    if (!name.startsWith(tier.toUpperCase() + "_")) continue;
                    double full = tiers.getDouble(tier);
                    double frac = 1;
                    ItemMeta meta = s.getItemMeta();
                    if (meta instanceof Damageable dm) frac = 1 - (double) dm.getDamage() / m.getMaxDurability();
                    return full * Math.max(0.1, frac);
                }
            }
        }
        double def = cfg.getDouble("default-price", 0.005);
        return def > 0 ? def : -1;
    }

    // ------------------------------------------------------------------ selling

    /**
     * Sells the given slots of an inventory, stopping at the daily limit (a stack can be part-sold).
     * Returns the fragments earned (can include a fraction).
     */
    private double sellSlots(Player p, Inventory inv, List<Integer> slots, int[] countOut) {
        int limit = dailyLimit();
        double room = limit > 0 ? Math.max(0, limit - plugin.bank().soldToday(p)) : Double.MAX_VALUE;
        double earned = 0;
        int count = 0;
        for (int slot : slots) {
            ItemStack s = inv.getItem(slot);
            double each = price(s);
            if (each <= 0) continue;
            int n = s.getAmount();
            if (each * n > room - earned) n = (int) Math.floor((room - earned) / each);
            if (n <= 0) break;
            earned += each * n;
            count += n;
            if (n >= s.getAmount()) inv.setItem(slot, null);
            else {
                s.setAmount(s.getAmount() - n);
                inv.setItem(slot, s);
            }
        }
        countOut[0] = count;
        return earned;
    }

    private void finish(Player p, double earned, int count, boolean hitLimit) {
        if (count == 0) {
            if (hitLimit) Text.msg(p, "&cYou've reached today's selling limit (" + dailyLimit() + " " + cur() + "). &7Come back tomorrow, or do /quests!");
            else Text.msg(p, "&cNothing here can be sold.");
            return;
        }
        int whole = plugin.bank().addFromSale(p, earned);
        Text.msg(p, "&aSold " + count + " item" + (count == 1 ? "" : "s") + " for &b" + Bank.num(earned) + " " + cur()
                + "&a. &7(+" + whole + " in your bank" + (plugin.bank().change(p) > 0 ? ", " + Bank.num(plugin.bank().change(p)) + " saved toward the next one" : "") + ")");
        if (hitLimit) Text.msg(p, "&eYou've reached today's selling limit. &7Anything still in the chest wasn't sold.");
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.4f);
    }

    private boolean atLimit(Player p) {
        return dailyLimit() > 0 && plugin.bank().soldToday(p) >= dailyLimit() - 1e-9;
    }

    public void command(Player p, String[] args) {
        if (args.length == 0) {
            openSellMenu(p);
            return;
        }
        if (args[0].equalsIgnoreCase("hand")) {
            int slot = p.getInventory().getHeldItemSlot();
            if (price(p.getInventory().getItem(slot)) <= 0) {
                Text.msg(p, "&cThat item can't be sold.");
                return;
            }
            int[] c = new int[1];
            double earned = sellSlots(p, p.getInventory(), List.of(slot), c);
            finish(p, earned, c[0], atLimit(p));
        } else if (args[0].equalsIgnoreCase("all")) {
            List<Integer> slots = new ArrayList<>();
            for (int i = 0; i < 36; i++) {
                ItemStack s = p.getInventory().getItem(i);
                if (s == null || s.getType().isAir()) continue;
                // Only plain items: never custom gear, crates, tools, weapons or armor.
                if (plugin.items().getId(s) != null || plugin.crates().getCrate(s) != null || s.getType().getMaxDurability() > 0) continue;
                slots.add(i);
            }
            if (slots.isEmpty()) {
                Text.msg(p, "&cNothing to sell. &7(/sell all skips custom gear, crates, tools and armor; use /sell for those.)");
                return;
            }
            int[] c = new int[1];
            double earned = sellSlots(p, p.getInventory(), slots, c);
            finish(p, earned, c[0], atLimit(p));
        } else {
            Text.msg(p, "&e/sell &7menu  •  &e/sell hand  •  &e/sell all &7(plain items only)  •  &e/worth");
        }
    }

    /** /worth - what the held item sells for. */
    public void worth(Player p) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        double each = price(hand);
        if (each <= 0) {
            Text.msg(p, hand == null || hand.getType().isAir() ? "&cHold an item to check its price." : "&cThat item can't be sold.");
            return;
        }
        Text.msg(p, "&7One sells for &b" + Bank.num(each) + " " + cur() + (hand.getAmount() > 1
                ? "&7, this stack of " + hand.getAmount() + " for &b" + Bank.num(each * hand.getAmount()) : "") + "&7.");
        if (dailyLimit() > 0) p.sendMessage(Text.c("  &8Sold today: " + Bank.num(plugin.bank().soldToday(p)) + "/" + dailyLimit()));
    }

    // ------------------------------------------------------------------ sell menu

    public void openSellMenu(Player p) {
        SellGui g = new SellGui();
        Inventory inv = Bukkit.createInventory(g, 54, Text.c("&8Sell items for " + cur()));
        g.inventory = inv;
        for (int i = SELL_SLOTS; i < 54; i++) inv.setItem(i, Gui.filler());
        inv.setItem(SELL_BUTTON, Gui.item(Material.LIME_CONCRETE, "&a&lSELL", "&7Sell everything in the chest above",
                "&7Fragments go into your &e/bank"));
        inv.setItem(CANCEL, Gui.item(Material.BARRIER, "&cClose", "&7Gives back anything not sold"));
        updateInfo(p, inv);
        p.openInventory(inv);
    }

    private void updateInfo(Player p, Inventory inv) {
        double total = 0;
        int unsellable = 0;
        for (int i = 0; i < SELL_SLOTS; i++) {
            ItemStack s = inv.getItem(i);
            if (s == null || s.getType().isAir()) continue;
            double each = price(s);
            if (each > 0) total += each * s.getAmount();
            else unsellable++;
        }
        List<String> lore = new ArrayList<>();
        lore.add("&7Put items in the chest, then press SELL.");
        int limit = dailyLimit();
        if (limit > 0) lore.add("&7Sold today: &f" + Bank.num(plugin.bank().soldToday(p)) + "/" + limit);
        lore.add(unsellable > 0 ? "&c" + unsellable + " item(s) can't be sold and will be given back"
                : "&8Mythics, Star Fragments and shulker boxes can't be sold.");
        inv.setItem(INFO, Gui.item(Material.PRISMARINE_CRYSTALS, "&bWorth: &f" + Bank.num(total) + " " + cur(), lore));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof SellGui g)) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;
        int raw = e.getRawSlot();
        if (e.getAction() == InventoryAction.COLLECT_TO_CURSOR || (raw >= SELL_SLOTS && raw < 54)) {
            e.setCancelled(true);
            if (raw == SELL_BUTTON) {
                List<Integer> slots = new ArrayList<>();
                for (int i = 0; i < SELL_SLOTS; i++) slots.add(i);
                int[] c = new int[1];
                double earned = sellSlots(p, g.inventory, slots, c);
                finish(p, earned, c[0], atLimit(p));
                updateInfo(p, g.inventory);
            } else if (raw == CANCEL) {
                Bukkit.getScheduler().runTask(plugin, () -> p.closeInventory());
            }
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> updateInfo(p, g.inventory));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrag(InventoryDragEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof SellGui g)) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;
        for (int raw : e.getRawSlots()) {
            if (raw >= SELL_SLOTS && raw < 54) {
                e.setCancelled(true);
                return;
            }
        }
        Bukkit.getScheduler().runTask(plugin, () -> updateInfo(p, g.inventory));
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof SellGui g) || !(e.getPlayer() instanceof Player p)) return;
        for (int i = 0; i < SELL_SLOTS; i++) {
            ItemStack s = g.inventory.getItem(i);
            if (s == null || s.getType().isAir()) continue;
            g.inventory.setItem(i, null);
            Gui.give(p, s);
        }
    }

    static class SellGui implements InventoryHolder {
        Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
