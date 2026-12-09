package dev.galaxycraft.combat;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.util.Text;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Safe zones (no PvP) and the combat tag (no warping away for a few seconds after a PvP hit).
 */
public class SafeZoneListener implements Listener {

    private static final Map<UUID, Long> lastPvp = new HashMap<>();
    private final GalaxyCraft plugin;
    private final Map<UUID, Long> warned = new HashMap<>();

    public SafeZoneListener(GalaxyCraft plugin) {
        this.plugin = plugin;
    }

    public boolean isSafe(World w) {
        if (w == null) return false;
        if (plugin.station() != null && plugin.station().isStationWorld(w)) return true;
        List<String> worlds = plugin.getConfig().contains("safe-zones.worlds")
                ? plugin.getConfig().getStringList("safe-zones.worlds")
                : List.of("world");
        return worlds.contains(w.getName());
    }

    private static Player attacker(Entity damager) {
        if (damager instanceof Player p) return p;
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Player p) return p;
        return null;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPvp(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Player a = attacker(e.getDamager());
        if (a == null || a.equals(victim)) return;
        if (isSafe(victim.getWorld())) {
            e.setCancelled(true);
            long now = System.currentTimeMillis();
            Long last = warned.get(a.getUniqueId());
            if (last == null || now - last > 3000) {
                warned.put(a.getUniqueId(), now);
                Text.msg(a, "&cPvP is off in this safe zone. &7Go to another planet to fight!");
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void tagCombat(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Player a = attacker(e.getDamager());
        if (a == null || a.equals(victim)) return;
        long now = System.currentTimeMillis();
        lastPvp.put(victim.getUniqueId(), now);
        lastPvp.put(a.getUniqueId(), now);
    }

    /** Seconds until this player is allowed to warp (0 = free to go). */
    public static int combatSecondsLeft(Player p, int tagSeconds) {
        Long t = lastPvp.get(p.getUniqueId());
        if (t == null) return 0;
        long left = tagSeconds * 1000L - (System.currentTimeMillis() - t);
        return left <= 0 ? 0 : (int) (left / 1000) + 1;
    }

    /** Sends a message and returns true if the player is still in combat. */
    public static boolean blockIfInCombat(GalaxyCraft plugin, Player p) {
        int left = combatSecondsLeft(p, plugin.getConfig().getInt("safe-zones.combat-tag-seconds", 10));
        if (left > 0) {
            Text.msg(p, "&cYou're in combat! &7You can warp in " + left + "s.");
            return true;
        }
        return false;
    }
}
