package dev.galaxycraft.mythics;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.items.CustomItemDef;
import dev.galaxycraft.util.Gui;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/** /mythics - shows every one-of-a-kind item, whether it has been found, and who has it. */
public class MythicsMenu implements Listener {

    private final GalaxyCraft plugin;

    public MythicsMenu(GalaxyCraft plugin) {
        this.plugin = plugin;
    }

    public void open(Player p) {
        List<CustomItemDef> uniques = new ArrayList<>();
        for (CustomItemDef d : plugin.items().all()) if (d.unique()) uniques.add(d);
        int claimed = 0;
        for (CustomItemDef d : uniques) if (plugin.uniques().isMinted(d.id())) claimed++;

        int size = Math.min(54, Math.max(9, ((uniques.size() + 8) / 9) * 9));
        Holder holder = new Holder();
        Inventory inv = Bukkit.createInventory(holder, size,
                Text.c("&5✦ &dMythic Relics &8(" + claimed + "/" + uniques.size() + " found)"));
        holder.inventory = inv;

        int slot = 0;
        for (CustomItemDef d : uniques) {
            if (slot >= size) break;
            ItemStack icon = plugin.items().create(d, 1);
            List<String> extra = new ArrayList<>();
            extra.add("");
            if (plugin.uniques().isMinted(d.id())) {
                extra.add("&a&l✔ CLAIMED");
                extra.add("&7First found by &e" + plugin.uniques().firstOwner(d.id()));
                extra.add("&7Last seen with &c" + plugin.uniques().holder(d.id()));
                extra.add("&8Defeat them in PvP or offer a trade!");
            } else {
                extra.add("&e&l? UNCLAIMED");
                extra.add("&7Nobody has found this yet.");
                extra.add("&7Hunt for it in loot crates!");
            }
            icon = Gui.appendLore(icon, extra);
            if (!plugin.uniques().isMinted(d.id())) {
                ItemMeta m = icon.getItemMeta();
                if (m != null) {
                    m.setEnchantmentGlintOverride(false);
                    icon.setItemMeta(m);
                }
            }
            inv.setItem(slot++, icon);
        }
        p.openInventory(inv);
    }

    /** Looks through online players' inventories and ender chests to see who is holding each relic. */
    public void scan() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            check(p, p.getInventory().getContents());
            check(p, p.getEnderChest().getContents());
            check(p, new ItemStack[]{p.getItemOnCursor()});
        }
    }

    private void check(Player p, ItemStack[] contents) {
        for (ItemStack s : contents) {
            CustomItemDef d = plugin.items().getDef(s);
            if (d != null && d.unique()) plugin.uniques().setHolder(d.id(), p.getName());
        }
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
