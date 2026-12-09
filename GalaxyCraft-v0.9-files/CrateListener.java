package dev.galaxycraft.crates;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.util.Text;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

public class CrateListener implements Listener {

    private final GalaxyCraft plugin;

    public CrateListener(GalaxyCraft plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        ItemStack hand = p.getInventory().getItemInMainHand();
        CrateManager.CrateDef crate = plugin.crates().getCrate(hand);
        if (crate == null) return;
        e.setCancelled(true);
        if (!plugin.admin().crateOn(crate.id()) && !p.hasPermission("galaxycraft.admin")) {
            Text.msg(p, "&cThis crate can't be opened right now. &7(Keep it, it'll work when it's switched back on.)");
            return;
        }
        if (p.getOpenInventory().getTopInventory().getHolder() instanceof CrateManager.CrateGui) return;

        ItemStack one = hand.clone();
        one.setAmount(1);
        hand.setAmount(hand.getAmount() - 1);
        p.getInventory().setItemInMainHand(hand.getAmount() <= 0 ? null : hand);
        if (!plugin.crates().open(p, crate)) {
            p.getInventory().addItem(one); // refund
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (plugin.crates().getCrate(e.getItemInHand()) != null) e.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof CrateManager.CrateGui) e.setCancelled(true);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof CrateManager.CrateGui) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder() instanceof CrateManager.CrateGui gui && e.getPlayer() instanceof Player p) {
            plugin.crates().finish(p, gui); // closing early skips the animation but still gives the prize
        }
    }
}
