package dev.galaxycraft.commands;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.util.Text;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** Handles /mythics, /ah, /recruit, /station, /daily, /bounty and /top. */
public class ExtraCommands implements TabExecutor {

    private final GalaxyCraft plugin;

    public ExtraCommands(GalaxyCraft plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            Text.msg(sender, "&cOnly players can use this.");
            return true;
        }
        switch (cmd.getName().toLowerCase()) {
            case "mythics" -> plugin.mythics().open(p);
            case "recruit" -> plugin.recruiter().open(p);
            case "station" -> plugin.station().send(p);
            case "daily" -> plugin.daily().claim(p);
            case "top" -> plugin.stats().open(p);
            case "quests" -> plugin.quests().open(p);
            case "upgrades" -> plugin.upgrades().open(p);
            case "rank" -> plugin.ranks().show(p);
            case "bank" -> plugin.bank().command(p, args);
            case "sell" -> plugin.sell().command(p, args);
            case "worth" -> plugin.sell().worth(p);
            case "enhance" -> plugin.enhancer().handle(p, args.length > 0 && args[0].equalsIgnoreCase("confirm"));
            case "bounty" -> {
                if (args.length >= 2) plugin.bounties().place(p, args[0], args[1]);
                else {
                    plugin.bounties().list(p);
                    p.sendMessage(Text.c("  &7Place one: &e/bounty <player> <amount>"));
                }
            }
            case "ah" -> {
                if (args.length == 0) {
                    plugin.auctions().open(p, 0, false);
                } else if (args[0].equalsIgnoreCase("sell")) {
                    if (args.length < 2) Text.msg(p, "&cUsage: /ah sell <price>  &7(hold the item you want to sell)");
                    else plugin.auctions().sell(p, args[1]);
                } else if (args[0].equalsIgnoreCase("collect")) {
                    plugin.auctions().collect(p);
                } else if (args[0].equalsIgnoreCase("mine")) {
                    plugin.auctions().open(p, 0, true);
                } else {
                    Text.msg(p, "&e/ah &7browse  •  &e/ah sell <price> &7sell held item  •  &e/ah mine  •  &e/ah collect");
                }
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (cmd.getName().equalsIgnoreCase("bounty") && args.length == 1) {
            for (Player p : org.bukkit.Bukkit.getOnlinePlayers()) {
                if (!p.equals(sender) && p.getName().toLowerCase().startsWith(args[0].toLowerCase())) out.add(p.getName());
            }
        }
        if (cmd.getName().equalsIgnoreCase("enhance") && args.length == 1 && "confirm".startsWith(args[0].toLowerCase())) {
            out.add("confirm");
        }
        if (cmd.getName().equalsIgnoreCase("bank") && args.length == 1) {
            for (String s : List.of("deposit", "withdraw", "balance")) if (s.startsWith(args[0].toLowerCase())) out.add(s);
        }
        if (cmd.getName().equalsIgnoreCase("sell") && args.length == 1) {
            for (String s : List.of("hand", "all")) if (s.startsWith(args[0].toLowerCase())) out.add(s);
        }
        if (cmd.getName().equalsIgnoreCase("ah") && args.length == 1) {
            for (String s : List.of("sell", "mine", "collect")) if (s.startsWith(args[0].toLowerCase())) out.add(s);
        }
        return out;
    }
}
