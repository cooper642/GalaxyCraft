package dev.galaxycraft.commands;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.crates.CrateManager;
import dev.galaxycraft.items.CustomItemDef;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class GalaxyCommand implements TabExecutor {

    private final GalaxyCraft plugin;

    public GalaxyCommand(GalaxyCraft plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            help(sender);
            return true;
        }
        String sub = args[0].toLowerCase();
        if (!sender.hasPermission("galaxycraft.admin")) {
            Text.msg(sender, "&cYou don't have permission for that.");
            return true;
        }
        switch (sub) {
            case "give" -> give(sender, args);
            case "crate" -> crate(sender, args);
            case "items" -> {
                Text.msg(sender, "&dCustom items:");
                for (CustomItemDef d : plugin.items().all()) {
                    String extra = d.unique()
                            ? (plugin.uniques().isMinted(d.id()) ? " &8[UNIQUE - claimed by " + plugin.uniques().firstOwner(d.id()) + "]" : " &d[UNIQUE - unclaimed]")
                            : "";
                    sender.sendMessage(Text.c("  &7" + d.id() + " &8- " + d.rarity().color() + d.name() + extra));
                }
            }
            case "crates" -> {
                Text.msg(sender, "&dLoot crates:");
                for (CrateManager.CrateDef c : plugin.crates().all()) {
                    sender.sendMessage(Text.c("  &7" + c.id() + " &8- " + c.name() + " &8(" + c.rewards().size() + " rewards)"));
                }
            }
            case "uniques" -> {
                Text.msg(sender, "&dOne-of-a-kind items in the galaxy:");
                if (plugin.uniques().all().isEmpty()) sender.sendMessage(Text.c("  &7None claimed yet."));
                for (Map.Entry<String, String> e : plugin.uniques().all().entrySet()) {
                    sender.sendMessage(Text.c("  &d" + e.getKey() + " &7first claimed by &e" + e.getValue()));
                }
            }
            case "unique" -> {
                if (args.length < 3 || !args[1].equalsIgnoreCase("reset")) {
                    Text.msg(sender, "&cUsage: /galaxy unique reset <item>");
                    return true;
                }
                boolean ok = plugin.uniques().reset(args[2].toLowerCase());
                Text.msg(sender, ok ? "&a" + args[2] + " can be found again. &7(Any old copy still in the world is NOT removed.)"
                        : "&c" + args[2] + " hasn't been claimed.");
            }
            case "boss" -> {
                if (args.length >= 2 && args[1].equalsIgnoreCase("killall")) {
                    Text.msg(sender, "Removed " + plugin.bosses().killAll() + " boss(es).");
                } else if (args.length >= 3 && args[1].equalsIgnoreCase("spawn") && sender instanceof Player p) {
                    Text.msg(sender, plugin.bosses().spawnNear(args[2], p) ? "&aBoss spawned!" : "&cUnknown boss or planet.");
                } else {
                    Text.msg(sender, "&cUsage: /galaxy boss spawn <boss|planet>  |  /galaxy boss killall");
                    sender.sendMessage(Text.c("  &7Bosses: " + String.join(", ", plugin.bosses().ids())));
                }
            }
            case "admin", "panel" -> {
                if (sender instanceof Player p) plugin.admin().openMain(p);
                else Text.msg(sender, "&cOpen this in-game.");
            }
            case "event" -> {
                if (args.length >= 2 && args[1].equalsIgnoreCase("stop")) {
                    plugin.events().end(true);
                    Text.msg(sender, "Event stopped.");
                } else if (args.length >= 3 && args[1].equalsIgnoreCase("start")) {
                    try {
                        dev.galaxycraft.events.PlanetEvents.Type t = dev.galaxycraft.events.PlanetEvents.Type.valueOf(args[2].toUpperCase());
                        Text.msg(sender, plugin.events().start(t, args.length > 3 ? args[3] : null));
                    } catch (IllegalArgumentException ex) {
                        Text.msg(sender, "&cTypes: meteor_shower, double_quests, boss_rush, gravity_storm");
                    }
                } else {
                    Text.msg(sender, "&cUsage: /galaxy event start <type> [planet]  |  /galaxy event stop");
                }
            }
            case "station" -> {
                if (args.length >= 2 && args[1].equalsIgnoreCase("rebuild")) {
                    plugin.station().build();
                    Text.msg(sender, "&aGalaxy Station rebuilt (launch pads match your planets).");
                } else {
                    Text.msg(sender, "&cUsage: /galaxy station rebuild");
                }
            }
            case "reload" -> {
                plugin.reloadAll();
                Text.msg(sender, "&aGalaxyCraft reloaded.");
            }
            default -> help(sender);
        }
        return true;
    }

    private void give(CommandSender sender, String[] args) {
        if (args.length < 3) {
            Text.msg(sender, "&cUsage: /galaxy give <player> <item> [amount]");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        CustomItemDef def = plugin.items().get(args[2]);
        if (target == null) { Text.msg(sender, "&cPlayer not online."); return; }
        if (def == null) { Text.msg(sender, "&cUnknown item. See /galaxy items"); return; }
        int amount = args.length > 3 ? parseInt(args[3], 1) : 1;
        ItemStack stack;
        if (def.unique()) {
            stack = plugin.items().mintUnique(def, target.getName());
            if (stack == null) {
                Text.msg(sender, "&c" + def.name() + " already exists. Use /galaxy unique reset " + def.id() + " first.");
                return;
            }
        } else {
            stack = plugin.items().create(def, amount);
        }
        for (ItemStack left : target.getInventory().addItem(stack).values()) {
            target.getWorld().dropItemNaturally(target.getLocation(), left);
        }
        Text.msg(sender, "Gave " + def.rarity().color() + def.name() + " &7to " + target.getName() + ".");
    }

    private void crate(CommandSender sender, String[] args) {
        if (args.length < 3) {
            Text.msg(sender, "&cUsage: /galaxy crate <player> <crate> [amount]");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        CrateManager.CrateDef c = plugin.crates().get(args[2]);
        if (target == null) { Text.msg(sender, "&cPlayer not online."); return; }
        if (c == null) { Text.msg(sender, "&cUnknown crate. See /galaxy crates"); return; }
        int amount = args.length > 3 ? parseInt(args[3], 1) : 1;
        for (ItemStack left : target.getInventory().addItem(plugin.crates().createCrateItem(c, amount)).values()) {
            target.getWorld().dropItemNaturally(target.getLocation(), left);
        }
        Text.msg(sender, "Gave " + amount + "x " + c.name() + " &7to " + target.getName() + ".");
    }

    /** Player commands for the help list: on/off switch, permission, text. */
    private static final String[][] HELP = {
            {"planet", "galaxycraft.planet", "&e/planet &7- open the star map and warp to planets"},
            {"station", "galaxycraft.station", "&e/station &7- back to the Galaxy Station"},
            {"quests", "galaxycraft.quests", "&e/quests &7- your daily and weekly quests"},
            {"daily", "galaxycraft.daily", "&e/daily &7- claim your daily reward"},
            {"rank", "galaxycraft.rank", "&e/rank &7- your rank and the next promotion"},
            {"forge", "galaxycraft.forge", "&e/forge [crate] &7- turn Star Fragments into loot crates"},
            {"bank", "galaxycraft.bank", "&e/bank &7- keep your Star Fragments safe"},
            {"sell", "galaxycraft.sell", "&e/sell &7[hand|all] - sell items for Star Fragments  \u2022  &e/worth &7- check a price"},
            {"trade", "galaxycraft.trade", "&e/trade <player> &7- trade safely with another player"},
            {"ah", "galaxycraft.auction", "&e/ah &7- Auction House (&e/ah sell <price>&7 to sell)"},
            {"bounty", "galaxycraft.bounty", "&e/bounty [player amount] &7- see or place bounties"},
            {"upgrades", "galaxycraft.upgrades", "&e/upgrades &7- permanent ship upgrades"},
            {"enhance", "galaxycraft.enhance", "&e/enhance &7- upgrade the weapon or armor you're holding"},
            {"recruit", "galaxycraft.recruit", "&e/recruit &7- buy a villager with the job you want"},
            {"mythics", "galaxycraft.mythics", "&e/mythics &7- see every one-of-a-kind relic and who has it"},
            {"home", "galaxycraft.home", "&e/sethome [name] &7/ &e/home [name] &7/ &e/homes &7- your homes"},
            {"tpa", "galaxycraft.tpa", "&e/tpa <player> &7/ &e/tpahere <player> &7- teleport requests"},
            {"top", "galaxycraft.top", "&e/top &7- leaderboards"},
    };

    private void help(CommandSender s) {
        Text.msg(s, "&d&lGalaxyCraft");
        boolean admin = s.hasPermission("galaxycraft.admin");
        int shown = 0;
        for (String[] h : HELP) {
            // Only list commands that are switched on in /galaxy admin and that this player is allowed to use.
            if (!plugin.admin().commandOn(h[0]) || !s.hasPermission(h[1])) continue;
            s.sendMessage(Text.c("  " + h[2]));
            shown++;
        }
        if (plugin.admin().featureOn("mounts")) s.sendMessage(Text.c("  &7Mounts: right-click a mount item to ride it"));
        if (shown == 0) s.sendMessage(Text.c("  &7No player commands are switched on right now."));
        if (admin) {
            int off = 0;
            for (String[] h : HELP) if (!plugin.admin().commandOn(h[0])) off++;
            if (off > 0) s.sendMessage(Text.c("  &8(" + off + " command" + (off == 1 ? " is" : "s are") + " switched off and hidden from players - see /galaxy admin)"));
            s.sendMessage(Text.c("  &c/galaxy admin &7- switch planets, crates, commands & features on/off"));
            s.sendMessage(Text.c("  &c/galaxy give <player> <item> [amount]"));
            s.sendMessage(Text.c("  &c/galaxy crate <player> <crate> [amount]"));
            s.sendMessage(Text.c("  &c/galaxy items | crates | uniques"));
            s.sendMessage(Text.c("  &c/galaxy unique reset <item>"));
            s.sendMessage(Text.c("  &c/galaxy boss spawn <boss|planet> | killall"));
            s.sendMessage(Text.c("  &c/galaxy station rebuild"));
            s.sendMessage(Text.c("  &c/galaxy event start <type> [planet] | stop"));
            s.sendMessage(Text.c("  &c/galaxy reload"));
        }
    }

    private static int parseInt(String s, int def) {
        try {
            return Math.max(1, Integer.parseInt(s));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (!sender.hasPermission("galaxycraft.admin")) return out;
        if (args.length == 1) {
            out.addAll(List.of("help", "admin", "give", "crate", "items", "crates", "uniques", "unique", "boss", "station", "event", "reload"));
        } else if (args.length == 2 && args[0].equalsIgnoreCase("event")) {
            out.addAll(List.of("start", "stop"));
        } else if (args.length == 3 && args[0].equalsIgnoreCase("event")) {
            out.addAll(List.of("meteor_shower", "double_quests", "boss_rush", "gravity_storm"));
        } else if (args.length == 2 && args[0].equalsIgnoreCase("boss")) {
            out.addAll(List.of("spawn", "killall"));
        } else if (args.length == 3 && args[0].equalsIgnoreCase("boss")) {
            out.addAll(plugin.bosses().ids());
        } else if (args.length == 2 && args[0].equalsIgnoreCase("station")) {
            out.add("rebuild");
        } else if (args.length == 2 && (args[0].equalsIgnoreCase("give") || args[0].equalsIgnoreCase("crate"))) {
            return null; // player names
        } else if (args.length == 2 && args[0].equalsIgnoreCase("unique")) {
            out.add("reset");
        } else if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            for (CustomItemDef d : plugin.items().all()) out.add(d.id());
        } else if (args.length == 3 && args[0].equalsIgnoreCase("crate")) {
            for (CrateManager.CrateDef c : plugin.crates().all()) out.add(c.id());
        } else if (args.length == 3 && args[0].equalsIgnoreCase("unique")) {
            out.addAll(plugin.uniques().all().keySet());
        }
        String last = args[args.length - 1].toLowerCase();
        out.removeIf(s -> !s.toLowerCase().startsWith(last));
        return out;
    }
}
