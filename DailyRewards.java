package dev.galaxycraft.rewards;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.crates.CrateManager;
import dev.galaxycraft.items.CustomItemDef;
import dev.galaxycraft.util.Gui;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/** /daily - one reward per day; coming back on consecutive days builds a streak. */
public class DailyRewards implements Listener {

    private final GalaxyCraft plugin;
    private final File file;
    private final YamlConfiguration data;

    public DailyRewards(GalaxyCraft plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "daily.yml");
        this.data = YamlConfiguration.loadConfiguration(file);
    }

    private static long today() {
        return LocalDate.now(ZoneId.systemDefault()).toEpochDay();
    }

    private boolean canClaim(Player p) {
        return data.getLong(p.getUniqueId() + ".last", -1) < today();
    }

    public void claim(Player p) {
        String k = p.getUniqueId().toString();
        long last = data.getLong(k + ".last", -1);
        long now = today();
        if (last >= now) {
            LocalDateTime t = LocalDateTime.now(ZoneId.systemDefault());
            long mins = t.until(t.toLocalDate().plusDays(1).atStartOfDay(), ChronoUnit.MINUTES);
            Text.msg(p, "&cYou already claimed today's reward. &7Come back in " + (mins / 60) + "h " + (mins % 60) + "m!");
            return;
        }
        int streak = last == now - 1 ? data.getInt(k + ".streak", 0) + 1 : 1;
        data.set(k + ".last", now);
        data.set(k + ".streak", streak);
        try {
            data.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save daily.yml: " + ex.getMessage());
        }
        plugin.stats().streak(p, streak);

        CustomItemDef cur = plugin.items().currency();
        String curName = cur == null ? "Star Fragments" : cur.name() + "s";
        String main;
        if (plugin.items().fragmentsOnlyFromQuests()) {
            // Fragments only come from quests, so the daily reward is a crate instead.
            CrateManager.CrateDef daily = plugin.crates().get(plugin.getConfig().getString("daily.crate", "starter_pod"));
            if (daily != null) Gui.give(p, plugin.crates().createCrateItem(daily, 1));
            main = daily == null ? "&7nothing" : daily.name();
        } else {
            int base = plugin.getConfig().getInt("daily.fragments", 5);
            int perDay = plugin.getConfig().getInt("daily.bonus-per-streak-day", 2);
            int cap = plugin.getConfig().getInt("daily.max-fragments", 25);
            int frags = Math.min(cap, base + perDay * (streak - 1));
            plugin.items().giveCurrency(p, frags);
            main = "&b+" + frags + " " + curName;
        }

        String extra = "";
        int every = plugin.getConfig().getInt("daily.crate-every-days", 7);
        if (every > 0 && streak % every == 0) {
            CrateManager.CrateDef crate = plugin.crates().get(plugin.getConfig().getString("daily.streak-crate", "nebula_cache"));
            if (crate != null) {
                Gui.give(p, plugin.crates().createCrateItem(crate, 1));
                extra = " &7+ " + crate.name();
            }
        }
        Text.msg(p, "&a&lDaily reward! " + main + extra);
        Text.msg(p, "&7Streak: &e" + streak + " day" + (streak == 1 ? "" : "s")
                + (every > 0 ? " &8(crate every " + every + " days in a row)" : ""));
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.5f);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (!canClaim(p)) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && canClaim(p)) Text.msg(p, "&eYour daily reward is ready! Type &6/daily &eto claim it.");
        }, 100L);
    }
}
