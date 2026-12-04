package dev.galaxycraft.trade;

import dev.galaxycraft.GalaxyCraft;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

public class TradeListener implements Listener {

    private final GalaxyCraft plugin;

    public TradeListener(GalaxyCraft plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof TradeSession s)) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (s.done) {
            e.setCancelled(true);
            return;
        }
        int raw = e.getRawSlot();
        InventoryAction action = e.getAction();

        // Double-click "collect all" could pull items out of the other side - never allow it.
        if (action == InventoryAction.COLLECT_TO_CURSOR) {
            e.setCancelled(true);
            return;
        }

        // Clicks in the player's own inventory (bottom half)
        if (raw >= TradeSession.SIZE) {
            if (e.isShiftClick()) {
                e.setCancelled(true);
                ItemStack item = e.getCurrentItem();
                if (item == null || item.getType().isAir() || e.getClickedInventory() == null) return;
                ItemStack left = s.addToSide(p, item.clone());
                e.getClickedInventory().setItem(e.getSlot(), left);
                s.changed();
            }
            return;
        }

        // Accept buttons
        if (raw == TradeSession.BUTTON_A || raw == TradeSession.BUTTON_B) {
            e.setCancelled(true);
            boolean mine = (raw == TradeSession.BUTTON_A) == s.isA(p);
            if (mine) s.toggleAccept(p);
            return;
        }

        // Only your own side of the window can be touched
        if (!s.ownsSlot(p, raw)) {
            e.setCancelled(true);
            return;
        }
        // Reset acceptances right now (so nobody can accept in the same tick as a swap),
        // and again next tick once the click has been applied.
        s.changed();
        Bukkit.getScheduler().runTask(plugin, s::changed);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrag(InventoryDragEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof TradeSession s)) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;
        boolean touchesTop = false;
        for (int raw : e.getRawSlots()) {
            if (raw < TradeSession.SIZE) {
                touchesTop = true;
                if (!s.ownsSlot(p, raw) || s.done) {
                    e.setCancelled(true);
                    return;
                }
            }
        }
        if (touchesTop) {
            s.changed();
            Bukkit.getScheduler().runTask(plugin, s::changed);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder() instanceof TradeSession s && !s.done) {
            String who = e.getPlayer().getName();
            // Run next tick: closing the other player's window inside a close event is unsafe.
            Bukkit.getScheduler().runTask(plugin, () -> s.cancel(who + " closed the trade window"));
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        TradeSession s = plugin.trades().sessionOf(e.getPlayer());
        if (s != null) s.cancel(e.getPlayer().getName() + " left the game");
        plugin.trades().forget(e.getPlayer());
    }
}
