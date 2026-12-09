package dev.galaxycraft.trade;

import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * A shared 6-row trade window.
 * Left 4 columns = player A's offer, right 4 columns = player B's offer, middle column = buttons.
 */
@SuppressWarnings("deprecation")
public class TradeSession implements InventoryHolder {

    public static final int SIZE = 54;
    public static final int BUTTON_A = 22;
    public static final int BUTTON_B = 31;

    private final TradeManager manager;
    final Player a;
    final Player b;
    final Inventory inventory;
    boolean acceptA;
    boolean acceptB;
    boolean done;

    TradeSession(TradeManager manager, Player a, Player b) {
        this.manager = manager;
        this.a = a;
        this.b = b;
        String title = Text.c("&8" + trim(a.getName()) + " ⇄ " + trim(b.getName()));
        this.inventory = Bukkit.createInventory(this, SIZE, title);
        for (int row = 0; row < 6; row++) inventory.setItem(row * 9 + 4, pane(Material.GRAY_STAINED_GLASS_PANE, " ", null));
        refreshButtons();
    }

    private static String trim(String n) {
        return n.length() > 12 ? n.substring(0, 12) : n;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public static boolean isSideA(int rawSlot) {
        return rawSlot >= 0 && rawSlot < SIZE && rawSlot % 9 < 4;
    }

    public static boolean isSideB(int rawSlot) {
        return rawSlot >= 0 && rawSlot < SIZE && rawSlot % 9 > 4;
    }

    public boolean isA(Player p) {
        return p.getUniqueId().equals(a.getUniqueId());
    }

    public boolean ownsSlot(Player p, int rawSlot) {
        return isA(p) ? isSideA(rawSlot) : isSideB(rawSlot);
    }

    public Player other(Player p) {
        return isA(p) ? b : a;
    }

    void open() {
        a.openInventory(inventory);
        b.openInventory(inventory);
    }

    /** Any change to the offers cancels both acceptances so nobody gets tricked. */
    void changed() {
        if (done) return;
        acceptA = false;
        acceptB = false;
        refreshButtons();
    }

    void toggleAccept(Player p) {
        if (isA(p)) acceptA = !acceptA;
        else acceptB = !acceptB;
        refreshButtons();
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
        if (acceptA && acceptB) complete();
    }

    private void refreshButtons() {
        inventory.setItem(BUTTON_A, button(a, acceptA));
        inventory.setItem(BUTTON_B, button(b, acceptB));
    }

    private ItemStack button(Player who, boolean accepted) {
        return pane(accepted ? Material.LIME_STAINED_GLASS_PANE : Material.RED_STAINED_GLASS_PANE,
                (accepted ? "&a✔ " : "&c✖ ") + who.getName() + (accepted ? " accepted" : " has not accepted"),
                List.of("&7" + who.getName() + " clicks here to accept.",
                        "&7Changing any item resets both.",
                        isAButton(who) ? "&8Your items go on the LEFT side" : "&8Your items go on the RIGHT side"));
    }

    private boolean isAButton(Player who) {
        return who.getUniqueId().equals(a.getUniqueId());
    }

    private static ItemStack pane(Material m, String name, List<String> lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.setDisplayName(Text.c(name));
        if (lore != null) meta.setLore(Text.c(lore));
        it.setItemMeta(meta);
        return it;
    }

    /** Moves an item into the player's side of the window. Returns what didn't fit. */
    ItemStack addToSide(Player p, ItemStack item) {
        boolean sideA = isA(p);
        for (int slot = 0; slot < SIZE && item != null; slot++) {
            if (sideA ? !isSideA(slot) : !isSideB(slot)) continue;
            ItemStack cur = inventory.getItem(slot);
            if (cur == null || cur.getType().isAir()) {
                inventory.setItem(slot, item);
                return null;
            }
            if (cur.isSimilar(item) && cur.getAmount() < cur.getMaxStackSize()) {
                int move = Math.min(item.getAmount(), cur.getMaxStackSize() - cur.getAmount());
                cur.setAmount(cur.getAmount() + move);
                item.setAmount(item.getAmount() - move);
                if (item.getAmount() <= 0) return null;
            }
        }
        return item;
    }

    private List<ItemStack> collect(boolean sideA) {
        List<ItemStack> list = new ArrayList<>();
        for (int slot = 0; slot < SIZE; slot++) {
            if (sideA ? !isSideA(slot) : !isSideB(slot)) continue;
            ItemStack s = inventory.getItem(slot);
            if (s != null && !s.getType().isAir()) list.add(s);
            inventory.setItem(slot, null);
        }
        return list;
    }

    private void complete() {
        if (done) return;
        done = true;
        List<ItemStack> fromA = collect(true);
        List<ItemStack> fromB = collect(false);
        manager.end(this);
        a.closeInventory();
        b.closeInventory();
        give(b, fromA);
        give(a, fromB);
        for (Player p : List.of(a, b)) {
            Text.msg(p, "&aTrade complete!");
            dev.galaxycraft.GalaxyCraft.get().quests().progress(p, "TRADE", "any", 1);
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_YES, 1f, 1f);
        }
    }

    /** Cancels the trade and returns everyone's items. Safe to call more than once. */
    void cancel(String reason) {
        if (done) return;
        done = true;
        List<ItemStack> fromA = collect(true);
        List<ItemStack> fromB = collect(false);
        manager.end(this);
        give(a, fromA);
        give(b, fromB);
        for (Player p : List.of(a, b)) {
            if (!p.isOnline()) continue;
            if (p.getOpenInventory().getTopInventory().getHolder() == this) p.closeInventory();
            Text.msg(p, "&cTrade cancelled" + (reason == null ? "." : ": " + reason));
        }
    }

    private static void give(Player p, List<ItemStack> items) {
        for (ItemStack s : items) {
            for (ItemStack left : p.getInventory().addItem(s).values()) {
                p.getWorld().dropItemNaturally(p.getLocation(), left);
            }
        }
    }
}
