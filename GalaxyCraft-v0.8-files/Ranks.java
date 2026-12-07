package dev.galaxycraft.ranks;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.crates.CrateManager;
import dev.galaxycraft.util.Gui;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Sound;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Ranks earned by completing quests: Cadet -> ... -> Galactic Legend. Shows in chat and the tab list. */
@SuppressWarnings("deprecation")
public class Ranks implements Listener {

    public record Rank(String name, String prefix, int quests, int fragments, String crate) {}

    private final GalaxyCraft plugin;
    private final File file;
    private final YamlConfiguration data;
    private final List<Rank> ranks = new ArrayList<>();

    public Ranks(GalaxyCraft plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "ranks.yml");
        this.data = YamlConfiguration.loadConfiguration(file);
    }

    public void load() {
        ranks.clear();
        for (Map<?, ?> m : plugin.getConfig().getMapList("ranks")) {
            Object name = m.get("name");
            if (name == null) continue;
            ranks.add(new Rank(name.toString(), str(m.get("prefix"), "&7[" + name + "]"), num(m.get("quests")),
                    num(m.get("fragments")), str(m.get("crate"), null)));
        }
        if (ranks.isEmpty()) ranks.add(new Rank("Cadet", "&7[Cadet]", 0, 0, null));
        ranks.sort((a, b) -> Integer.compare(a.quests(), b.quests()));
        for (Player p : Bukkit.getOnlinePlayers()) applyDisplay(p);
    }

    private static String str(Object o, String def) {
        return o == null ? def : o.toString();
    }

    private static int num(Object o) {
        if (o instanceof Number n) return n.intValue();
        try {
            return o == null ? 0 : Integer.parseInt(o.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private int indexFor(int quests) {
        int idx = 0;
        for (int i = 0; i < ranks.size(); i++) if (quests >= ranks.get(i).quests()) idx = i;
        return idx;
    }

    public Rank rankOf(Player p) {
        return ranks.get(indexFor(plugin.stats().quests(p)));
    }

    /** Called after a quest is completed: promotes the player (with rewards) if they reached a new rank. */
    public void check(Player p) {
        int idx = indexFor(plugin.stats().quests(p));
        String key = p.getUniqueId().toString();
        int rewarded = data.getInt(key, 0);
        if (idx <= rewarded) return;
        for (int i = rewarded + 1; i <= idx; i++) {
            Rank r = ranks.get(i);
            if (r.fragments() > 0) plugin.items().giveCurrency(p, r.fragments());
            CrateManager.CrateDef c = plugin.crates().get(r.crate());
            if (c != null) Gui.give(p, plugin.crates().createCrateItem(c, 1));
        }
        data.set(key, idx);
        try {
            data.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save ranks.yml: " + ex.getMessage());
        }
        Rank r = ranks.get(idx);
        Bukkit.broadcastMessage(Text.c(Text.PREFIX + "&e" + p.getName() + " &7was promoted to " + r.prefix() + "&7!"));
        p.sendTitle(Text.c("&6&lPROMOTED!"), Text.c(r.prefix()), 10, 60, 20);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 0.8f);
        applyDisplay(p);
    }

    private void applyDisplay(Player p) {
        p.setPlayerListName(Text.c(rankOf(p).prefix() + " &f" + p.getName()));
    }

    public void show(Player p) {
        int q = plugin.stats().quests(p);
        int idx = indexFor(q);
        Text.msg(p, "&7Your rank: " + ranks.get(idx).prefix() + " &7(" + q + " quests completed)");
        if (idx + 1 < ranks.size()) {
            Rank next = ranks.get(idx + 1);
            p.sendMessage(Text.c("  &7Next: " + next.prefix() + " &7at " + next.quests() + " quests &8(" + (next.quests() - q) + " to go)"));
        } else {
            p.sendMessage(Text.c("  &d&lYou've reached the highest rank!"));
        }
        p.sendMessage(Text.c("  &8All ranks:"));
        for (int i = 0; i < ranks.size(); i++) {
            Rank r = ranks.get(i);
            String reward = (r.fragments() > 0 ? r.fragments() + " fragments" : "")
                    + (plugin.crates().get(r.crate()) != null ? (r.fragments() > 0 ? " + " : "") + plugin.crates().get(r.crate()).name() : "");
            p.sendMessage(Text.c("  " + (i <= idx ? "&a✔ " : "&8• ") + r.prefix() + " &7" + r.quests() + " quests"
                    + (reward.isEmpty() ? "" : " &8- &7" + reward)));
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        applyDisplay(e.getPlayer());
        check(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent e) {
        String prefix = Text.c(rankOf(e.getPlayer()).prefix()).replace("%", "%%");
        e.setFormat(prefix + " " + ChatColor.WHITE + "%1$s" + ChatColor.GRAY + ": " + ChatColor.WHITE + "%2$s");
    }
}
