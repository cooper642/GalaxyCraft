package dev.galaxycraft.economy;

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

import java.io.File;
import java.io.IOException;
import java.text.DecimalFormat;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The Galaxy Bank: safe storage for Star Fragments.
 * Banked fragments can't be dropped or lost. When something costs Star Fragments, the plugin takes them
 * from your inventory first and then from the bank. Money from /sell goes straight into the bank.
 */
public class Bank implements Listener {

    private static final DecimalFormat TWO = new DecimalFormat("#,##0.##");

    private final GalaxyCraft plugin;
    private final File file;
    private final Map<UUID, Integer> fragments = new HashMap<>();
    private final Map<UUID, Double> change = new HashMap<>();   // part-fragments from selling, saved toward the next one
    private final Map<UUID, Long> soldDay = new HashMap<>();
    private final Map<UUID, Double> soldToday = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private boolean dirty;

    public Bank(GalaxyCraft plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "bank.yml");
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        for (String key : y.getKeys(false)) {
            try {
                UUID u = UUID.fromString(key);
                fragments.put(u, y.getInt(key + ".fragments"));
                change.put(u, y.getDouble(key + ".change"));
                soldDay.put(u, y.getLong(key + ".sold-day", -1));
                soldToday.put(u, y.getDouble(key + ".sold-today"));
                names.put(u, y.getString(key + ".name", "?"));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    public void save() {
        if (!dirty) return;
        YamlConfiguration y = new YamlConfiguration();
        Set<UUID> all = new HashSet<>(fragments.keySet());
        all.addAll(change.keySet());
        all.addAll(soldToday.keySet());
        for (UUID u : all) {
            y.set(u + ".name", names.getOrDefault(u, "?"));
            y.set(u + ".fragments", fragments.getOrDefault(u, 0));
            y.set(u + ".change", Math.round(change.getOrDefault(u, 0.0) * 1000) / 1000.0);
            y.set(u + ".sold-day", soldDay.getOrDefault(u, -1L));
            y.set(u + ".sold-today", Math.round(soldToday.getOrDefault(u, 0.0) * 1000) / 1000.0);
        }
        try {
            y.save(file);
            dirty = false;
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save bank.yml: " + ex.getMessage());
        }
    }

    public static String num(double d) {
        return TWO.format(d);
    }

    private void touch(Player p) {
        names.put(p.getUniqueId(), p.getName());
        dirty = true;
    }

    private CustomItemDef cur() { return plugin.items().currency(); }

    private String curName() {
        CustomItemDef c = cur();
        return c == null ? "Star Fragments" : c.name() + "s";
    }

    // ------------------------------------------------------------------ balances

    public int banked(UUID u) { return fragments.getOrDefault(u, 0); }

    /** Star Fragments the player can spend: inventory + bank. */
    public int fragments(Player p) {
        CustomItemDef c = cur();
        int inv = c == null ? 0 : plugin.items().count(p.getInventory(), c.id());
        return inv + banked(p.getUniqueId());
    }

    /** Takes Star Fragments from the inventory first, then the bank. Returns false (and takes nothing) if there aren't enough. */
    public boolean pay(Player p, int amount) {
        if (amount <= 0) return true;
        CustomItemDef c = cur();
        if (c == null || fragments(p) < amount) return false;
        int inv = plugin.items().count(p.getInventory(), c.id());
        int fromInv = Math.min(inv, amount);
        if (fromInv > 0) plugin.items().remove(p.getInventory(), c.id(), fromInv);
        int rest = amount - fromInv;
        if (rest > 0) {
            fragments.put(p.getUniqueId(), banked(p.getUniqueId()) - rest);
            touch(p);
            save();
        }
        return true;
    }

    // ------------------------------------------------------------------ selling support

    private static long today() {
        return LocalDate.now(ZoneId.systemDefault()).toEpochDay();
    }

    /** How many fragments this player has earned from /sell today. */
    public double soldToday(Player p) {
        if (soldDay.getOrDefault(p.getUniqueId(), -1L) != today()) return 0;
        return soldToday.getOrDefault(p.getUniqueId(), 0.0);
    }

    /** Fragments saved toward the next whole one. */
    public double change(Player p) {
        return change.getOrDefault(p.getUniqueId(), 0.0);
    }

    /**
     * Pays a (possibly fractional) amount of fragments from selling into the bank.
     * Whole fragments go into the balance; the leftover part is saved toward the next one.
     * Returns how many whole fragments were added.
     */
    public int addFromSale(Player p, double amount) {
        UUID u = p.getUniqueId();
        if (soldDay.getOrDefault(u, -1L) != today()) {
            soldDay.put(u, today());
            soldToday.put(u, 0.0);
        }
        soldToday.put(u, soldToday.getOrDefault(u, 0.0) + amount);
        double total = change(p) + amount;
        int whole = (int) Math.floor(total + 1e-9);
        change.put(u, Math.max(0, total - whole));
        fragments.put(u, banked(u) + whole);
        touch(p);
        save();
        return whole;
    }

    // ------------------------------------------------------------------ deposit / withdraw

    public void deposit(Player p, int amount) {
        CustomItemDef c = cur();
        if (c == null) return;
        int inv = plugin.items().count(p.getInventory(), c.id());
        int n = amount <= 0 ? inv : Math.min(amount, inv);
        if (n <= 0) {
            Text.msg(p, "&cYou don't have any " + curName() + " in your inventory.");
            return;
        }
        plugin.items().remove(p.getInventory(), c.id(), n);
        fragments.put(p.getUniqueId(), banked(p.getUniqueId()) + n);
        touch(p);
        save();
        Text.msg(p, "&aDeposited &b" + n + " " + curName() + "&a. Bank: &b" + banked(p.getUniqueId()));
        p.playSound(p.getLocation(), Sound.BLOCK_CHAIN_PLACE, 1f, 1.3f);
    }

    public void withdraw(Player p, int amount) {
        CustomItemDef c = cur();
        if (c == null) return;
        int have = banked(p.getUniqueId());
        int n = amount <= 0 ? have : Math.min(amount, have);
        if (n <= 0) {
            Text.msg(p, "&cYour bank has no " + curName() + ".");
            return;
        }
        fragments.put(p.getUniqueId(), have - n);
        int left = 0;
        int todo = n;
        int max = c.material().getMaxStackSize();
        while (todo > 0) {
            int stack = Math.min(max, todo);
            for (ItemStack leftover : p.getInventory().addItem(plugin.items().create(c, stack)).values()) left += leftover.getAmount();
            todo -= stack;
        }
        if (left > 0) fragments.put(p.getUniqueId(), banked(p.getUniqueId()) + left); // didn't fit: stays in the bank
        touch(p);
        save();
        Text.msg(p, "&aWithdrew &b" + (n - left) + " " + curName() + "&a."
                + (left > 0 ? " &7(" + left + " stayed in the bank - your inventory is full)" : ""));
        p.playSound(p.getLocation(), Sound.BLOCK_CHAIN_BREAK, 1f, 1.3f);
    }

    // ------------------------------------------------------------------ /bank menu

    public void open(Player p) {
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 27, Text.c("&6⌂ &eGalaxy Bank"));
        h.inventory = inv;
        for (int i = 0; i < 27; i++) inv.setItem(i, Gui.filler());
        CustomItemDef c = cur();
        int inInv = c == null ? 0 : plugin.items().count(p.getInventory(), c.id());
        int inBank = banked(p.getUniqueId());
        Material fragIcon = c == null ? Material.PRISMARINE_CRYSTALS : c.material();
        int limit = plugin.sell().dailyLimit();

        inv.setItem(4, Gui.item(fragIcon, "&b" + curName() + " in bank: &f" + inBank,
                "&7In your inventory: &f" + inInv,
                "&7Total you can spend: &f" + (inInv + inBank),
                "",
                "&7When you buy something, fragments come",
                "&7from your inventory first, then the bank.",
                "&8Banked fragments can't be dropped or lost."));
        inv.setItem(10, Gui.item(Material.LIME_CONCRETE, "&aDeposit ALL", "&7Put all " + inInv + " in the bank"));
        inv.setItem(11, Gui.item(Material.LIME_STAINED_GLASS, "&aDeposit 64"));
        inv.setItem(15, Gui.item(Material.ORANGE_STAINED_GLASS, "&6Withdraw 64"));
        inv.setItem(16, Gui.item(Material.ORANGE_CONCRETE, "&6Withdraw ALL", "&7As many as fit in your inventory"));
        inv.setItem(13, Gui.item(Material.HOPPER, "&eSell items",
                "&7Turn any items into " + curName() + ".",
                "&7Money goes straight into the bank.",
                "&7Earned from selling today: &f" + num(soldToday(p)) + (limit > 0 ? "/" + limit : ""),
                "&7Saved toward the next fragment: &f" + num(change(p)),
                "&eClick to open /sell"));
        p.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Holder)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        int raw = e.getRawSlot();
        Runnable action = switch (raw) {
            case 10 -> () -> deposit(p, 0);
            case 11 -> () -> deposit(p, 64);
            case 15 -> () -> withdraw(p, 64);
            case 16 -> () -> withdraw(p, 0);
            case 13 -> () -> plugin.sell().openSellMenu(p);
            default -> null;
        };
        if (action == null) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline()) return;
            action.run();
            if (raw != 13) open(p);
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    /** /bank [deposit|withdraw|balance] [amount|all] */
    public void command(Player p, String[] args) {
        if (args.length == 0) {
            open(p);
            return;
        }
        String sub = args[0].toLowerCase();
        int amount = 0;
        if (args.length > 1 && !args[1].equalsIgnoreCase("all")) {
            try {
                amount = Math.max(1, Integer.parseInt(args[1]));
            } catch (NumberFormatException ex) {
                Text.msg(p, "&cUsage: /bank deposit|withdraw <amount|all>");
                return;
            }
        }
        switch (sub) {
            case "deposit", "d" -> deposit(p, amount);
            case "withdraw", "w" -> withdraw(p, amount);
            case "balance", "bal" -> Text.msg(p, "&b" + banked(p.getUniqueId()) + " " + curName() + " &7in the bank, &b"
                    + (fragments(p) - banked(p.getUniqueId())) + " &7in your inventory.");
            default -> Text.msg(p, "&e/bank &7menu  •  &e/bank deposit <amount|all>  •  &e/bank withdraw <amount|all>");
        }
    }

    static class Holder implements InventoryHolder {
        Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
