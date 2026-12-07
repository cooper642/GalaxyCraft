package dev.galaxycraft.commands;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.crates.CrateManager;
import dev.galaxycraft.items.CustomItemDef;
import dev.galaxycraft.planets.Planet;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Handles /planet, /trade and /forge. */
public class PlayerCommands implements TabExecutor {

    private final GalaxyCraft plugin;

    public PlayerCommands(GalaxyCraft plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            Text.msg(sender, "&cOnly players can use this.");
            return true;
        }
        switch (cmd.getName().toLowerCase()) {
            case "planet" -> planet(p, args);
            case "trade" -> trade(p, args);
            case "forge" -> forge(p, args);
        }
        return true;
    }

    // ------------------------------------------------------------------ /planet

    private void planet(Player p, String[] args) {
        if (args.length == 0) {
            plugin.planets().openStarMap(p);
            return;
        }
        if (args[0].equalsIgnoreCase("list")) {
            Text.msg(p, "&dKnown planets:");
            for (Planet pl : plugin.planets().all()) {
                p.sendMessage(Text.c("  &7" + pl.id() + " &8- " + pl.display()
                        + (plugin.planets().hasDiscovered(p, pl) ? " &a✔" : " &e?")));
            }
            return;
        }
        String id = args[0].equalsIgnoreCase("travel") && args.length > 1 ? args[1] : args[0];
        Planet planet = plugin.planets().get(id);
        if (planet == null) {
            Text.msg(p, "&cUnknown planet. Try /planet list");
            return;
        }
        plugin.planets().travel(p, planet);
    }

    // ------------------------------------------------------------------ /trade

    private void trade(Player p, String[] args) {
        if (args.length == 0) {
            Text.msg(p, "&cUsage: /trade <player>");
            return;
        }
        if ((args[0].equalsIgnoreCase("accept") || args[0].equalsIgnoreCase("deny")) && args.length > 1) {
            Player other = Bukkit.getPlayerExact(args[1]);
            if (other == null) {
                Text.msg(p, "&cThat player isn't online.");
                return;
            }
            if (args[0].equalsIgnoreCase("accept")) plugin.trades().accept(p, other);
            else plugin.trades().deny(p, other);
            return;
        }
        Player other = Bukkit.getPlayerExact(args[0]);
        if (other == null) {
            Text.msg(p, "&cThat player isn't online.");
            return;
        }
        plugin.trades().request(p, other);
    }

    // ------------------------------------------------------------------ /forge

    private void forge(Player p, String[] args) {
        CustomItemDef currency = plugin.items().get(plugin.getConfig().getString("currency-item", "star_fragment"));
        if (currency == null) {
            Text.msg(p, "&cThe forge is offline (currency item missing from items.yml).");
            return;
        }
        int have = plugin.items().count(p.getInventory(), currency.id());
        if (args.length == 0) {
            Text.msg(p, "&dStar Forge &7- you have &b" + have + " " + currency.name() + "s");
            for (CrateManager.CrateDef c : plugin.crates().all()) {
                if (c.forgeCost() <= 0 || !plugin.admin().crateOn(c.id())) continue;
                p.sendMessage(Text.c("  &e/forge " + c.id() + " &8- " + c.name() + " &7for &b" + c.forgeCost()
                        + (have >= c.forgeCost() ? " &a✔" : "")));
            }
            return;
        }
        CrateManager.CrateDef c = plugin.crates().get(args[0]);
        if (c == null || c.forgeCost() <= 0 || (!plugin.admin().crateOn(c.id()) && !p.hasPermission("galaxycraft.admin"))) {
            Text.msg(p, "&cThat crate can't be forged. Type /forge to see the list.");
            return;
        }
        if (!plugin.items().remove(p.getInventory(), currency.id(), c.forgeCost())) {
            Text.msg(p, "&cYou need &b" + c.forgeCost() + " " + currency.name() + "s &c(you have " + have + ").");
            return;
        }
        ItemStack crate = plugin.crates().createCrateItem(c, 1);
        for (ItemStack left : p.getInventory().addItem(crate).values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
        p.playSound(p.getLocation(), Sound.BLOCK_ANVIL_USE, 0.8f, 1.2f);
        Text.msg(p, "&aForged a " + c.name() + "&a! Right-click it to open.");
        plugin.quests().progress(p, "FORGE", c.id(), 1);
    }

    // ------------------------------------------------------------------ tab complete

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        switch (cmd.getName().toLowerCase()) {
            case "planet" -> {
                if (args.length == 1) {
                    out.add("list");
                    out.add("travel");
                    for (Planet p : plugin.planets().all()) out.add(p.id());
                } else if (args.length == 2 && args[0].equalsIgnoreCase("travel")) {
                    for (Planet p : plugin.planets().all()) out.add(p.id());
                }
            }
            case "trade" -> {
                if (args.length == 1) {
                    out.add("accept");
                    out.add("deny");
                    for (Player p : Bukkit.getOnlinePlayers()) if (!p.equals(sender)) out.add(p.getName());
                } else if (args.length == 2) {
                    for (Player p : Bukkit.getOnlinePlayers()) if (!p.equals(sender)) out.add(p.getName());
                }
            }
            case "forge" -> {
                if (args.length == 1) {
                    for (CrateManager.CrateDef c : plugin.crates().all()) if (c.forgeCost() > 0) out.add(c.id());
                }
            }
        }
        String last = args.length == 0 ? "" : args[args.length - 1].toLowerCase();
        out.removeIf(s -> !s.toLowerCase().startsWith(last));
        return out;
    }
}
