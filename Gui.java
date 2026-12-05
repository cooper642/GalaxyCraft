package dev.galaxycraft.util;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Small helpers for menu items. */
@SuppressWarnings("deprecation")
public final class Gui {

    private Gui() {}

    public static ItemStack item(Material m, String name, String... lore) {
        return item(m, name, Arrays.asList(lore));
    }

    public static ItemStack item(Material m, String name, List<String> lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(Text.c(name));
            if (lore != null && !lore.isEmpty()) meta.setLore(Text.c(new ArrayList<>(lore)));
            it.setItemMeta(meta);
        }
        return it;
    }

    public static ItemStack filler() {
        return item(Material.BLACK_STAINED_GLASS_PANE, " ");
    }

    /** Adds lines (with & colours) to the end of an item's lore. */
    public static ItemStack appendLore(ItemStack base, List<String> extra) {
        ItemStack it = base.clone();
        ItemMeta meta = it.getItemMeta();
        if (meta == null) return it;
        List<String> lore = meta.hasLore() && meta.getLore() != null ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
        lore.addAll(Text.c(new ArrayList<>(extra)));
        meta.setLore(lore);
        it.setItemMeta(meta);
        return it;
    }

    /** Gives an item, dropping whatever doesn't fit at the player's feet. */
    public static void give(Player p, ItemStack item) {
        if (item == null || item.getType().isAir()) return;
        for (ItemStack left : p.getInventory().addItem(item).values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
    }

    public static String time(long ms) {
        if (ms <= 0) return "expired";
        long mins = ms / 60000;
        long h = mins / 60;
        long m = mins % 60;
        return h > 0 ? h + "h " + m + "m" : Math.max(1, m) + "m";
    }
}
