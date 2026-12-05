package dev.galaxycraft.bounties;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.items.CustomItemDef;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** /bounty - put Star Fragments on a player's head. Whoever defeats them collects. */
@SuppressWarnings("deprecation")
public class Bounties implements Listener {

    private final GalaxyCraft plugin;
    private final File file;
    private final Map<UUID, Integer> amounts = new HashMap<>();
    private final Map<UUID, String> names = new HashMap<>();

    public Bounties(GalaxyCraft plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "bounties.yml");
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection s = y.getConfigurationSection("bounties");
        if (s != null) {
            for (String key : s.getKeys(false)) {
                try {
                    UUID u = UUID.fromString(key);
                    amounts.put(u, s.getInt(key + ".amount"));
                    names.put(u, s.getString(key + ".name", "?"));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<UUID, Integer> e : amounts.entrySet()) {
            y.set("bounties." + e.getKey() + ".amount", e.getValue());
            y.set("bounties." + e.getKey() + ".name", names.getOrDefault(e.getKey(), "?"));
        }
        try {
            y.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save bounties.yml: " + ex.getMessage());
        }
    }

    private String cur() {
        CustomItemDef c = plugin.items().currency();
        return c == null ? "Star Fragments" : c.name() + "s";
    }

    public void place(Player p, String targetName, String amountArg) {
        Player target = Bukkit.getPlayerExact(targetName);
        if (target == null) {
            Text.msg(p, "&cThat player isn't online.");
            return;
        }
        if (target.equals(p)) {
            Text.msg(p, "&cYou can't put a bounty on yourself!");
            return;
        }
        int amount;
        try {
            amount = Integer.parseInt(amountArg);
        } catch (NumberFormatException e) {
            Text.msg(p, "&cUsage: /bounty <player> <amount>");
            return;
        }
        int min = plugin.getConfig().getInt("bounty.minimum", 10);
        if (amount < min) {
            Text.msg(p, "&cThe smallest bounty is " + min + " " + cur() + ".");
            return;
        }
        CustomItemDef c = plugin.items().currency();
        if (c == null || !plugin.items().remove(p.getInventory(), c.id(), amount)) {
            Text.msg(p, "&cYou don't have " + amount + " " + cur() + " in your inventory.");
            return;
        }
        int total = amounts.merge(target.getUniqueId(), amount, Integer::sum);
        names.put(target.getUniqueId(), target.getName());
        save();
        Bukkit.broadcastMessage(Text.c(Text.PREFIX + "&6☠ &e" + p.getName() + " &7put &b" + amount + " " + cur()
                + " &7on &c" + target.getName() + "&7's head! &8(Total: " + total + ")"));
        for (Player o : Bukkit.getOnlinePlayers()) o.playSound(o.getLocation(), Sound.ENTITY_PILLAGER_CELEBRATE, 0.6f, 1f);
        Text.msg(target, "&c&lWatch out! &7There's now a &b" + total + " " + cur() + " &7bounty on you.");
    }

    public void list(Player p) {
        List<Map.Entry<UUID, Integer>> list = new ArrayList<>(amounts.entrySet());
        list.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
        Text.msg(p, "&6☠ Wanted players:");
        if (list.isEmpty()) p.sendMessage(Text.c("  &7No bounties right now. &e/bounty <player> <amount>"));
        for (int i = 0; i < Math.min(10, list.size()); i++) {
            UUID u = list.get(i).getKey();
            boolean online = Bukkit.getPlayer(u) != null;
            p.sendMessage(Text.c("  &c" + names.getOrDefault(u, "?") + " &8- &b" + list.get(i).getValue() + " " + cur()
                    + (online ? " &a(online)" : " &8(offline)")));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKill(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        Player killer = victim.getKiller();
        if (killer == null || killer.equals(victim)) return;
        Integer amount = amounts.remove(victim.getUniqueId());
        if (amount == null || amount <= 0) return;
        names.remove(victim.getUniqueId());
        save();
        plugin.items().giveCurrency(killer, amount);
        plugin.stats().addBounty(killer);
        Bukkit.broadcastMessage(Text.c(Text.PREFIX + "&6☠ &e" + killer.getName() + " &7claimed the &b" + amount + " "
                + cur() + " &7bounty on &c" + victim.getName() + "&7!"));
        killer.playSound(killer.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 0.8f);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Integer a = amounts.get(e.getPlayer().getUniqueId());
        if (a != null && a > 0) {
            Player p = e.getPlayer();
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) Text.msg(p, "&c&lYou're wanted! &7There's a &b" + a + " " + cur() + " &7bounty on your head.");
            }, 80L);
        }
    }
}
