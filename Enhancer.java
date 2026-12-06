package dev.galaxycraft.items;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.util.Text;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/**
 * /enhance - upgrade the custom weapon or armor you're holding (+1 up to +5).
 * Normal items: costs a second copy of the same item + Star Fragments.
 * One-of-a-kind items (there's never a second copy): costs more Star Fragments instead.
 *
 * Each level: weapons +1 damage and +2% ability chance, armor +0.5 defense.
 */
@SuppressWarnings("deprecation")
public class Enhancer {

    private static final String MARKER = "⬆ Enhanced";

    private final GalaxyCraft plugin;

    public Enhancer(GalaxyCraft plugin) {
        this.plugin = plugin;
    }

    private int maxLevel() { return plugin.getConfig().getInt("enhance.max-level", 5); }

    private int cost(CustomItemDef d, int currentLevel) {
        int per = d.unique() ? plugin.getConfig().getInt("enhance.mythic-cost-per-level", 100)
                : plugin.getConfig().getInt("enhance.cost-per-level", 15);
        return per * (currentLevel + 1);
    }

    private String cur() {
        CustomItemDef c = plugin.items().currency();
        return c == null ? "Star Fragments" : c.name() + "s";
    }

    public void handle(Player p, boolean confirm) {
        PlayerInventory inv = p.getInventory();
        ItemStack held = inv.getItemInMainHand();
        CustomItemDef d = plugin.items().getDef(held);
        if (d == null || d.mount() != null || (d.damage() <= 0 && d.defense() <= 0)) {
            Text.msg(p, "&cHold a custom weapon or piece of armor to enhance it.");
            return;
        }
        int lvl = plugin.items().level(held);
        if (lvl >= maxLevel()) {
            Text.msg(p, "&aThis item is already at the max level (+" + maxLevel() + ")!");
            return;
        }
        int cost = cost(d, lvl);
        int dupSlot = d.unique() ? -1 : findDuplicate(inv, d.id());

        if (!confirm) {
            Text.msg(p, "&eEnhance " + held.getItemMeta().getDisplayName() + " &eto &6+" + (lvl + 1) + "&e?");
            p.sendMessage(Text.c("  &7Cost: &b" + cost + " " + cur()
                    + (d.unique() ? "" : " &7+ &fanother " + d.name() + (dupSlot >= 0 ? " &a✔" : " &c✖ (you don't have one)"))));
            p.sendMessage(Text.c("  &7Bonus per level: " + (d.damage() > 0 ? "&c+1 damage, +2% ability chance" : "&b+0.5 defense")));
            p.sendMessage(Text.c("  &7Type &e/enhance confirm &7to do it."));
            return;
        }

        if (!d.unique() && dupSlot < 0) {
            Text.msg(p, "&cYou need a second " + d.name() + " in your inventory to enhance this one.");
            return;
        }
        CustomItemDef c = plugin.items().currency();
        if (c == null || plugin.items().count(inv, c.id()) < cost) {
            Text.msg(p, "&cYou need &b" + cost + " " + cur() + "&c.");
            return;
        }
        plugin.items().remove(inv, c.id(), cost);
        if (dupSlot >= 0) inv.setItem(dupSlot, null);

        int newLevel = lvl + 1;
        ItemStack up = inv.getItemInMainHand(); // re-read: removing fragments rebuilds the inventory contents
        apply(up, d, newLevel);
        inv.setItemInMainHand(up);
        p.playSound(p.getLocation(), Sound.BLOCK_ANVIL_USE, 1f, 1.3f);
        p.playSound(p.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1f, 1f);
        p.getWorld().spawnParticle(Particle.ENCHANT, p.getLocation().add(0, 1.5, 0), 80, 0.5, 0.8, 0.5, 1);
        Text.msg(p, "&a&lSUCCESS! &7Your " + up.getItemMeta().getDisplayName() + " &7is now &6+" + newLevel + "&7.");
    }

    /** Finds another copy of the same item (not the one in your hand), preferring the lowest level. */
    private int findDuplicate(PlayerInventory inv, String id) {
        int heldSlot = inv.getHeldItemSlot();
        int best = -1;
        int bestLevel = Integer.MAX_VALUE;
        for (int i = 0; i < 36; i++) {
            if (i == heldSlot) continue;
            ItemStack s = inv.getItem(i);
            if (!id.equals(plugin.items().getId(s))) continue;
            int l = plugin.items().level(s);
            if (l < bestLevel) {
                bestLevel = l;
                best = i;
            }
        }
        return best;
    }

    private void apply(ItemStack item, CustomItemDef d, int level) {
        ItemMeta m = item.getItemMeta();
        if (m == null) return;
        m.getPersistentDataContainer().set(plugin.keyLevel(), PersistentDataType.INTEGER, level);
        m.setDisplayName(Text.c(d.rarity().color() + (d.unique() ? "&l" : "") + d.name() + " &6+" + level));
        List<String> lore = m.getLore() == null ? new ArrayList<>() : new ArrayList<>(m.getLore());
        lore.removeIf(line -> line.contains(MARKER));
        String bonus = d.damage() > 0
                ? "&c+" + level + " damage&7, &e+" + (2 * level) + "% ability chance"
                : "&b+" + Text.num(0.5 * level) + " defense";
        lore.add(Math.min(1, lore.size()), Text.c("&6" + MARKER + " +" + level + " &8(" + bonus + "&8)"));
        m.setLore(lore);
        item.setItemMeta(m);
    }
}
