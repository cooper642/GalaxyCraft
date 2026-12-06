package dev.galaxycraft.auction;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.items.CustomItemDef;
import dev.galaxycraft.items.Rarity;
import dev.galaxycraft.util.Gui;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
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
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Auction House: players list items for a price in Star Fragments, others browse and buy.
 * Money and items owed to offline players wait in their Collection Box (/ah collect).
 */
@SuppressWarnings("deprecation")
public class AuctionHouse implements Listener {

    public record Listing(UUID id, UUID seller, String sellerName, ItemStack item, int price, long expires) {}

    private static final int PER_PAGE = 45;

    private final GalaxyCraft plugin;
    private final File file;
    private final LinkedHashMap<UUID, Listing> listings = new LinkedHashMap<>();
    private final Map<UUID, Integer> owedFragments = new HashMap<>();
    private final Map<UUID, List<ItemStack>> owedItems = new HashMap<>();

    public AuctionHouse(GalaxyCraft plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "auctions.yml");
        load();
    }

    // ------------------------------------------------------------------ settings

    private int maxListings(Player p) {
        return plugin.getConfig().getInt("auction.max-listings", 5) + 2 * plugin.upgrades().level(p, "cargo_hold");
    }
    private long durationMs() { return plugin.getConfig().getLong("auction.duration-hours", 48) * 3_600_000L; }
    private double taxPercent() { return plugin.getConfig().getDouble("auction.tax-percent", 5.0); }
    private int maxPrice() { return plugin.getConfig().getInt("auction.max-price", 100000); }

    private String currencyName() {
        CustomItemDef c = plugin.items().currency();
        return c == null ? "Star Fragments" : c.name() + "s";
    }

    // ------------------------------------------------------------------ storage

    private void load() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection ls = y.getConfigurationSection("listings");
        if (ls != null) {
            for (String key : ls.getKeys(false)) {
                try {
                    ConfigurationSection s = ls.getConfigurationSection(key);
                    if (s == null) continue;
                    ItemStack item = s.getItemStack("item");
                    if (item == null) continue;
                    UUID id = UUID.fromString(key);
                    listings.put(id, new Listing(id, UUID.fromString(s.getString("seller")), s.getString("seller-name", "?"),
                            item, s.getInt("price"), s.getLong("expires")));
                } catch (Exception ex) {
                    plugin.getLogger().warning("Skipping broken auction listing " + key + ": " + ex.getMessage());
                }
            }
        }
        ConfigurationSection col = y.getConfigurationSection("collection");
        if (col != null) {
            for (String key : col.getKeys(false)) {
                try {
                    UUID u = UUID.fromString(key);
                    int frags = col.getInt(key + ".fragments", 0);
                    if (frags > 0) owedFragments.put(u, frags);
                    List<ItemStack> items = new ArrayList<>();
                    List<?> raw = col.getList(key + ".items");
                    if (raw != null) for (Object o : raw) if (o instanceof ItemStack s) items.add(s);
                    if (!items.isEmpty()) owedItems.put(u, items);
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Listing l : listings.values()) {
            String p = "listings." + l.id() + ".";
            y.set(p + "seller", l.seller().toString());
            y.set(p + "seller-name", l.sellerName());
            y.set(p + "item", l.item());
            y.set(p + "price", l.price());
            y.set(p + "expires", l.expires());
        }
        for (Map.Entry<UUID, Integer> e : owedFragments.entrySet()) {
            y.set("collection." + e.getKey() + ".fragments", e.getValue());
        }
        for (Map.Entry<UUID, List<ItemStack>> e : owedItems.entrySet()) {
            y.set("collection." + e.getKey() + ".items", e.getValue());
        }
        try {
            y.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save auctions.yml: " + ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ actions

    public void sell(Player p, String priceArg) {
        int price;
        try {
            price = Integer.parseInt(priceArg);
        } catch (NumberFormatException e) {
            Text.msg(p, "&cUsage: /ah sell <price>  &7(hold the item you want to sell)");
            return;
        }
        if (price < 1 || price > maxPrice()) {
            Text.msg(p, "&cPrice must be between 1 and " + maxPrice() + ".");
            return;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand == null || hand.getType().isAir()) {
            Text.msg(p, "&cHold the item you want to sell in your main hand.");
            return;
        }
        int mine = listingsOf(p.getUniqueId()).size();
        if (mine >= maxListings(p)) {
            Text.msg(p, "&cYou already have " + mine + " items listed (max " + maxListings(p) + "). Cancel one in /ah first.");
            return;
        }
        ItemStack item = hand.clone();
        p.getInventory().setItemInMainHand(null);
        UUID id = UUID.randomUUID();
        listings.put(id, new Listing(id, p.getUniqueId(), p.getName(), item, price, System.currentTimeMillis() + durationMs()));
        save();
        Text.msg(p, "&aListed " + name(item) + (item.getAmount() > 1 ? " &7x" + item.getAmount() : "")
                + " &afor &b" + price + " " + currencyName() + "&a. &7(Ends in " + Gui.time(durationMs()) + ")");
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.4f);
        plugin.quests().progress(p, "SELL", "any", 1);

        CustomItemDef d = plugin.items().getDef(item);
        if (d != null && (d.unique() || d.rarity().atLeast(Rarity.LEGENDARY))) {
            Bukkit.broadcastMessage(Text.c(Text.PREFIX + "&e" + p.getName() + " &7just put " + name(item)
                    + " &7on the Auction House for &b" + price + " " + currencyName() + "&7! &e/ah"));
        }
    }

    private void buy(Player p, UUID id) {
        Listing l = listings.get(id);
        if (l == null) {
            Text.msg(p, "&cToo slow! That item is already gone.");
            return;
        }
        if (l.seller().equals(p.getUniqueId())) {
            cancel(p, id);
            return;
        }
        CustomItemDef cur = plugin.items().currency();
        if (cur == null) {
            Text.msg(p, "&cThe Auction House is closed (currency item missing).");
            return;
        }
        int have = plugin.items().count(p.getInventory(), cur.id());
        if (have < l.price()) {
            Text.msg(p, "&cYou need &b" + l.price() + " " + currencyName() + "&c (you have " + have + ").");
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
            return;
        }
        if (!plugin.items().remove(p.getInventory(), cur.id(), l.price())) return;
        listings.remove(id);
        Gui.give(p, l.item());

        int payout = l.price() - (int) Math.floor(l.price() * taxPercent() / 100.0);
        Player seller = Bukkit.getPlayer(l.seller());
        if (seller != null) {
            plugin.items().giveCurrency(seller, payout);
            Text.msg(seller, "&a" + p.getName() + " bought your " + name(l.item()) + "&a! You got &b" + payout + " " + currencyName() + "&a.");
            seller.playSound(seller.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
        } else {
            owedFragments.merge(l.seller(), payout, Integer::sum);
        }
        save();
        Text.msg(p, "&aYou bought " + name(l.item()) + " &afor &b" + l.price() + " " + currencyName() + "&a!");
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_YES, 1f, 1f);
        if (plugin.items().isUnique(l.item())) {
            plugin.uniques().setHolder(plugin.items().getId(l.item()), p.getName());
            Bukkit.broadcastMessage(Text.c(Text.PREFIX + "&d" + p.getName() + " &7bought the ONE OF A KIND " + name(l.item())
                    + " &7from &d" + l.sellerName() + "&7!"));
        }
    }

    private void cancel(Player p, UUID id) {
        Listing l = listings.get(id);
        if (l == null || !l.seller().equals(p.getUniqueId())) return;
        listings.remove(id);
        save();
        Gui.give(p, l.item());
        Text.msg(p, "Took " + name(l.item()) + " &7off the Auction House.");
    }

    public void collect(Player p) {
        int frags = owedFragments.getOrDefault(p.getUniqueId(), 0);
        List<ItemStack> items = owedItems.getOrDefault(p.getUniqueId(), List.of());
        if (frags <= 0 && items.isEmpty()) {
            Text.msg(p, "Your Collection Box is empty.");
            return;
        }
        owedFragments.remove(p.getUniqueId());
        owedItems.remove(p.getUniqueId());
        save();
        if (frags > 0) plugin.items().giveCurrency(p, frags);
        for (ItemStack s : items) Gui.give(p, s);
        Text.msg(p, "&aCollected " + (frags > 0 ? "&b" + frags + " " + currencyName() + "&a" : "")
                + (frags > 0 && !items.isEmpty() ? " and " : "") + (items.isEmpty() ? "" : items.size() + " item(s)") + "&a.");
        p.playSound(p.getLocation(), Sound.ENTITY_ITEM_PICKUP, 1f, 1f);
    }

    /** Returns expired listings to their sellers. Runs every minute. */
    public void expireTick() {
        long now = System.currentTimeMillis();
        boolean changed = false;
        for (Listing l : new ArrayList<>(listings.values())) {
            if (now < l.expires()) continue;
            listings.remove(l.id());
            changed = true;
            Player seller = Bukkit.getPlayer(l.seller());
            if (seller != null) {
                Gui.give(seller, l.item());
                Text.msg(seller, "&eYour " + name(l.item()) + " &edidn't sell, so it was returned to you.");
            } else {
                owedItems.computeIfAbsent(l.seller(), k -> new ArrayList<>()).add(l.item());
            }
        }
        if (changed) save();
    }

    private List<Listing> listingsOf(UUID seller) {
        List<Listing> out = new ArrayList<>();
        for (Listing l : listings.values()) if (l.seller().equals(seller)) out.add(l);
        return out;
    }

    private static String name(ItemStack s) {
        ItemMeta m = s.getItemMeta();
        if (m != null && m.hasDisplayName()) return m.getDisplayName();
        return Text.c("&f" + Text.pretty(s.getType().name()));
    }

    // ------------------------------------------------------------------ menus

    public void open(Player p, int page, boolean mineOnly) {
        List<Listing> list = new ArrayList<>(mineOnly ? listingsOf(p.getUniqueId()) : listings.values());
        java.util.Collections.reverse(list); // newest first
        int pages = Math.max(1, (list.size() + PER_PAGE - 1) / PER_PAGE);
        page = Math.max(0, Math.min(page, pages - 1));

        BrowseGui gui = new BrowseGui(page, mineOnly);
        Inventory inv = Bukkit.createInventory(gui, 54, Text.c((mineOnly ? "&8My Listings" : "&8Auction House")
                + " &7(" + (page + 1) + "/" + pages + ")"));
        gui.inventory = inv;
        long now = System.currentTimeMillis();

        int start = page * PER_PAGE;
        for (int i = 0; i < PER_PAGE && start + i < list.size(); i++) {
            Listing l = list.get(start + i);
            boolean own = l.seller().equals(p.getUniqueId());
            List<String> extra = new ArrayList<>();
            extra.add("");
            extra.add("&7Price: &b" + l.price() + " " + currencyName());
            extra.add("&7Seller: &e" + l.sellerName());
            extra.add("&7Ends in: &f" + Gui.time(l.expires() - now));
            extra.add(own ? "&cClick to take it back" : "&aClick to buy");
            inv.setItem(i, Gui.appendLore(l.item(), extra));
            gui.slots.put(i, l.id());
        }

        for (int s = 45; s < 54; s++) inv.setItem(s, Gui.filler());
        if (page > 0) inv.setItem(45, Gui.item(Material.ARROW, "&e◀ Previous page"));
        if (page < pages - 1) inv.setItem(53, Gui.item(Material.ARROW, "&eNext page ▶"));
        inv.setItem(47, mineOnly
                ? Gui.item(Material.CHEST, "&aAll listings", "&7Browse everything for sale")
                : Gui.item(Material.NAME_TAG, "&aMy listings (" + listingsOf(p.getUniqueId()).size() + "/" + maxListings(p) + ")",
                "&7See or take back your items"));

        CustomItemDef cur = plugin.items().currency();
        int have = cur == null ? 0 : plugin.items().count(p.getInventory(), cur.id());
        inv.setItem(49, Gui.item(cur == null ? Material.PRISMARINE_CRYSTALS : cur.material(), "&bYou have " + have + " " + currencyName(),
                "&7To sell: hold an item and type", "&e/ah sell <price>",
                "&7Sales tax: " + Text.num(taxPercent()) + "%  •  Listings last " + Gui.time(durationMs())));

        int owedF = owedFragments.getOrDefault(p.getUniqueId(), 0);
        int owedI = owedItems.getOrDefault(p.getUniqueId(), List.of()).size();
        inv.setItem(51, Gui.item(Material.ENDER_CHEST, "&dCollection Box",
                "&7Waiting for you:", "&b" + owedF + " " + currencyName(), "&f" + owedI + " returned item(s)",
                owedF + owedI > 0 ? "&aClick to collect" : "&8Empty"));
        p.openInventory(inv);
    }

    private void openConfirm(Player p, Listing l) {
        ConfirmGui gui = new ConfirmGui(l.id());
        Inventory inv = Bukkit.createInventory(gui, 27, Text.c("&8Buy for " + l.price() + " " + currencyName() + "?"));
        gui.inventory = inv;
        for (int i = 0; i < 27; i++) inv.setItem(i, Gui.filler());
        inv.setItem(11, Gui.item(Material.LIME_CONCRETE, "&a&lBUY", "&7Pay &b" + l.price() + " " + currencyName()));
        inv.setItem(13, Gui.appendLore(l.item(), List.of("", "&7Seller: &e" + l.sellerName())));
        inv.setItem(15, Gui.item(Material.RED_CONCRETE, "&c&lCANCEL", "&7Go back"));
        p.openInventory(inv);
    }

    private void later(Runnable r) {
        Bukkit.getScheduler().runTask(plugin, r);
    }

    // ------------------------------------------------------------------ events

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        InventoryHolder h = e.getView().getTopInventory().getHolder();
        if (!(h instanceof BrowseGui) && !(h instanceof ConfirmGui)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        int raw = e.getRawSlot();
        if (raw < 0 || raw >= e.getView().getTopInventory().getSize()) return;

        if (h instanceof BrowseGui g) {
            if (raw < PER_PAGE) {
                UUID id = g.slots.get(raw);
                if (id == null) return;
                Listing l = listings.get(id);
                if (l == null) {
                    Text.msg(p, "&cThat item is no longer for sale.");
                    later(() -> open(p, g.page, g.mineOnly));
                } else if (l.seller().equals(p.getUniqueId())) {
                    cancel(p, id);
                    later(() -> open(p, g.page, g.mineOnly));
                } else {
                    later(() -> openConfirm(p, l));
                }
            } else if (raw == 45) {
                later(() -> open(p, g.page - 1, g.mineOnly));
            } else if (raw == 53) {
                later(() -> open(p, g.page + 1, g.mineOnly));
            } else if (raw == 47) {
                later(() -> open(p, 0, !g.mineOnly));
            } else if (raw == 51) {
                collect(p);
                later(() -> open(p, g.page, g.mineOnly));
            }
        } else if (h instanceof ConfirmGui c) {
            if (raw == 11) {
                buy(p, c.listing);
                later(() -> open(p, 0, false));
            } else if (raw == 15) {
                later(() -> open(p, 0, false));
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        InventoryHolder h = e.getView().getTopInventory().getHolder();
        if (h instanceof BrowseGui || h instanceof ConfirmGui) e.setCancelled(true);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        UUID u = e.getPlayer().getUniqueId();
        if (owedFragments.getOrDefault(u, 0) > 0 || !owedItems.getOrDefault(u, List.of()).isEmpty()) {
            Player p = e.getPlayer();
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) Text.msg(p, "&dYou have things waiting in your Auction Collection Box! &e/ah collect");
            }, 60L);
        }
    }

    static class BrowseGui implements InventoryHolder {
        final int page;
        final boolean mineOnly;
        final Map<Integer, UUID> slots = new HashMap<>();
        Inventory inventory;

        BrowseGui(int page, boolean mineOnly) {
            this.page = page;
            this.mineOnly = mineOnly;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    static class ConfirmGui implements InventoryHolder {
        final UUID listing;
        Inventory inventory;

        ConfirmGui(UUID listing) {
            this.listing = listing;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
