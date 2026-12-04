package dev.galaxycraft.trade;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.util.Text;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.ComponentBuilder;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@SuppressWarnings("deprecation")
public class TradeManager {

    private final GalaxyCraft plugin;
    /** target -> (requester -> time requested) */
    private final Map<UUID, Map<UUID, Long>> requests = new HashMap<>();
    private final Map<UUID, TradeSession> active = new HashMap<>();

    public TradeManager(GalaxyCraft plugin) {
        this.plugin = plugin;
    }

    public TradeSession sessionOf(Player p) {
        return active.get(p.getUniqueId());
    }

    public void request(Player from, Player to) {
        if (from.equals(to)) {
            Text.msg(from, "&cYou can't trade with yourself.");
            return;
        }
        if (sessionOf(from) != null || sessionOf(to) != null) {
            Text.msg(from, "&cOne of you is already trading.");
            return;
        }
        if (!closeEnough(from, to)) {
            Text.msg(from, "&c" + to.getName() + " is too far away to trade.");
            return;
        }
        // If they already asked us, just start the trade.
        if (hasRequest(from, to)) {
            accept(from, to);
            return;
        }
        requests.computeIfAbsent(to.getUniqueId(), k -> new HashMap<>()).put(from.getUniqueId(), System.currentTimeMillis());
        Text.msg(from, "Trade request sent to &e" + to.getName() + "&7.");

        TextComponent msg = new TextComponent(Text.c(Text.PREFIX + "&e" + from.getName() + " &7wants to trade. "));
        TextComponent yes = new TextComponent(Text.c("&a&l[ACCEPT]"));
        yes.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/trade accept " + from.getName()));
        TextComponent space = new TextComponent(" ");
        TextComponent no = new TextComponent(Text.c("&c&l[DENY]"));
        no.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/trade deny " + from.getName()));
        to.spigot().sendMessage(new ComponentBuilder().append(msg).append(yes).append(space).append(no).create());
        to.playSound(to.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.5f);
    }

    /** Did {@code requester} send {@code target} a request that hasn't expired? */
    private boolean hasRequest(Player target, Player requester) {
        Map<UUID, Long> m = requests.get(target.getUniqueId());
        if (m == null) return false;
        Long t = m.get(requester.getUniqueId());
        long timeout = plugin.getConfig().getLong("trade.request-timeout-seconds", 60) * 1000L;
        return t != null && System.currentTimeMillis() - t <= timeout;
    }

    public void accept(Player target, Player requester) {
        if (!hasRequest(target, requester)) {
            Text.msg(target, "&cNo trade request from " + requester.getName() + " (it may have expired).");
            return;
        }
        requests.get(target.getUniqueId()).remove(requester.getUniqueId());
        if (sessionOf(target) != null || sessionOf(requester) != null) {
            Text.msg(target, "&cOne of you is already trading.");
            return;
        }
        if (!closeEnough(target, requester)) {
            Text.msg(target, "&cYou're too far apart to trade.");
            return;
        }
        TradeSession s = new TradeSession(this, requester, target);
        active.put(requester.getUniqueId(), s);
        active.put(target.getUniqueId(), s);
        s.open();
    }

    public void deny(Player target, Player requester) {
        Map<UUID, Long> m = requests.get(target.getUniqueId());
        if (m != null && m.remove(requester.getUniqueId()) != null) {
            Text.msg(target, "Trade request denied.");
            Text.msg(requester, "&c" + target.getName() + " denied your trade request.");
        } else {
            Text.msg(target, "&cNo trade request from " + requester.getName() + ".");
        }
    }

    private boolean closeEnough(Player a, Player b) {
        double max = plugin.getConfig().getDouble("trade.max-distance", 25);
        if (max < 0) return true;
        return a.getWorld().equals(b.getWorld()) && a.getLocation().distance(b.getLocation()) <= max;
    }

    void end(TradeSession s) {
        active.remove(s.a.getUniqueId());
        active.remove(s.b.getUniqueId());
    }

    public void cancelAll() {
        for (TradeSession s : new java.util.ArrayList<>(active.values())) s.cancel("server reloading");
    }

    public void forget(Player p) {
        requests.remove(p.getUniqueId());
        for (Map<UUID, Long> m : requests.values()) m.remove(p.getUniqueId());
    }
}
