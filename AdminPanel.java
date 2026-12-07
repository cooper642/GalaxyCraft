package dev.galaxycraft.admin;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.crates.CrateManager;
import dev.galaxycraft.planets.Planet;
import dev.galaxycraft.util.Gui;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * /galaxy admin - a click menu for ops to switch planets, crates, player commands and whole features on or off.
 * Ops (galaxycraft.admin) can still use anything that's switched off, so they can test it.
 */
public class AdminPanel implements Listener {

    /** Player commands that can be switched off, with their menu icon. */
    public static final Map<String, Material> COMMANDS = new LinkedHashMap<>();

    static {
        COMMANDS.put("planet", Material.COMPASS);
        COMMANDS.put("station", Material.BEACON);
        COMMANDS.put("quests", Material.WRITABLE_BOOK);
        COMMANDS.put("daily", Material.CLOCK);
        COMMANDS.put("forge", Material.ANVIL);
        COMMANDS.put("trade", Material.EMERALD);
        COMMANDS.put("ah", Material.GOLD_INGOT);
        COMMANDS.put("bounty", Material.CROSSBOW);
        COMMANDS.put("upgrades", Material.ENDER_EYE);
        COMMANDS.put("enhance", Material.EXPERIENCE_BOTTLE);
        COMMANDS.put("recruit", Material.LECTERN);
        COMMANDS.put("mythics", Material.NETHER_STAR);
        COMMANDS.put("top", Material.GOLDEN_HELMET);
        COMMANDS.put("rank", Material.NAME_TAG);
        COMMANDS.put("home", Material.RED_BED);
        COMMANDS.put("tpa", Material.ENDER_PEARL);
        COMMANDS.put("bank", Material.GOLD_BLOCK);
        COMMANDS.put("sell", Material.HOPPER);
    }

    /** Commands that are switched on/off together with another one (e.g. /sethome goes with /home). */
    public static final Map<String, String> GROUP = Map.of(
            "sethome", "home", "delhome", "home", "homes", "home",
            "tpahere", "tpa", "tpaccept", "tpa", "tpdeny", "tpa", "worth", "sell");

    /** The on/off switch a command belongs to, or null if it can't be switched off. */
    public static String switchFor(String command) {
        String key = GROUP.getOrDefault(command, command);
        return COMMANDS.containsKey(key) ? key : null;
    }

    /** Whole features that can be switched off: key -> (icon, name, description). */
    private static final String[][] FEATURES = {
            {"keep-inventory", "TOTEM_OF_UNDYING", "Keep Inventory",
                    "Players keep their items when they die, on every planet.|In PvP, Mythics still drop (see config.yml 'pvp')."},
            {"bosses", "WITHER_SKELETON_SKULL", "Planet Bosses", "Bosses spawn on their planets every few minutes."},
            {"events", "FIREWORK_ROCKET", "Galaxy Events", "Meteor showers, double quests, boss rush, gravity storms."},
            {"pvp-drops", "IRON_SWORD", "PvP Gear Drops", "Mythics (and sometimes other gear) drop when|a player is defeated by another player."},
            {"mounts", "SADDLE", "Mounts", "Players can summon mounts from mount items."},
    };

    private final GalaxyCraft plugin;
    private final File file;
    private final Set<String> offPlanets = new LinkedHashSet<>();
    private final Set<String> offCrates = new LinkedHashSet<>();
    private final Set<String> offCommands = new LinkedHashSet<>();
    private final Set<String> offFeatures = new LinkedHashSet<>();

    public AdminPanel(GalaxyCraft plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "toggles.yml");
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        offPlanets.addAll(y.getStringList("disabled-planets"));
        offCrates.addAll(y.getStringList("disabled-crates"));
        offCommands.addAll(y.getStringList("disabled-commands"));
        offFeatures.addAll(y.getStringList("disabled-features"));
    }

    private void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Switched on/off with /galaxy admin. Everything not listed here is ON."));
        y.set("disabled-planets", new ArrayList<>(offPlanets));
        y.set("disabled-crates", new ArrayList<>(offCrates));
        y.set("disabled-commands", new ArrayList<>(offCommands));
        y.set("disabled-features", new ArrayList<>(offFeatures));
        try {
            y.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save toggles.yml: " + ex.getMessage());
        }
    }

    // ------------------------------------------------------------------ checks used by the rest of the plugin

    public boolean planetOn(String id) { return id == null || !offPlanets.contains(id.toLowerCase()); }
    public boolean crateOn(String id) { return id == null || !offCrates.contains(id.toLowerCase()); }
    public boolean commandOn(String name) { return !offCommands.contains(name.toLowerCase()); }
    public boolean featureOn(String key) { return !offFeatures.contains(key); }

    /** Wraps a command so it refuses to run while switched off (ops can still use it). */
    public TabExecutor guard(String name, TabExecutor inner) {
        return new TabExecutor() {
            @Override
            public boolean onCommand(CommandSender s, Command c, String label, String[] args) {
                if (!commandOn(name) && !s.hasPermission("galaxycraft.admin")) {
                    Text.msg(s, "&c/" + name + " is turned off on this server right now.");
                    return true;
                }
                if (!commandOn(name)) Text.msg(s, "&8(/" + name + " is switched off for players; you can use it because you're an admin.)");
                return inner.onCommand(s, c, label, args);
            }

            @Override
            public List<String> onTabComplete(CommandSender s, Command c, String alias, String[] args) {
                return inner.onTabComplete(s, c, alias, args);
            }
        };
    }

    // ------------------------------------------------------------------ keep inventory (works on every world/planet)

    @EventHandler(priority = EventPriority.LOW)
    public void onDeath(PlayerDeathEvent e) {
        if (!featureOn("keep-inventory")) return;
        e.setKeepInventory(true);
        e.getDrops().clear();
        e.setKeepLevel(true);
        e.setDroppedExp(0);
    }

    // ------------------------------------------------------------------ menus

    public void openMain(Player p) {
        Holder h = new Holder("main");
        Inventory inv = Bukkit.createInventory(h, 27, Text.c("&4⚙ &cGalaxy Admin Panel"));
        h.inventory = inv;
        for (int i = 0; i < 27; i++) inv.setItem(i, Gui.filler());
        inv.setItem(10, Gui.item(Material.GRASS_BLOCK, "&aPlanets",
                "&7Close or open planets.", "&8" + offPlanets.size() + " switched off", "&eClick to open"));
        inv.setItem(12, Gui.item(Material.CHEST, "&6Crates",
                "&7Stop crates from being opened or forged.", "&8" + offCrates.size() + " switched off", "&eClick to open"));
        inv.setItem(14, Gui.item(Material.COMMAND_BLOCK, "&bPlayer Commands",
                "&7Turn player commands on or off.", "&8" + offCommands.size() + " switched off", "&eClick to open"));
        inv.setItem(16, Gui.item(Material.REDSTONE_TORCH, "&dFeatures",
                "&7Keep Inventory, bosses, events, PvP drops, mounts.", "&8" + offFeatures.size() + " switched off", "&eClick to open"));
        inv.setItem(22, Gui.item(Material.PAPER, "&7How it works",
                "&7Green = ON, red = OFF. Click to switch.", "&7Changes work instantly and are saved.",
                "&7Admins can still use things that are off,", "&7so you can test them."));
        p.openInventory(inv);
    }

    private void openList(Player p, String kind) {
        Holder h = new Holder(kind);
        List<String[]> entries = new ArrayList<>(); // id, icon, name, extra lore
        switch (kind) {
            case "planets" -> {
                for (Planet pl : plugin.planets().all()) entries.add(new String[]{pl.id(), pl.icon().name(), pl.display(), "&8world: " + pl.worldName()});
            }
            case "crates" -> {
                for (CrateManager.CrateDef c : plugin.crates().all()) entries.add(new String[]{c.id(), c.material().name(), c.name(), "&8forge cost: " + c.forgeCost()});
            }
            case "commands" -> {
                for (Map.Entry<String, Material> e : COMMANDS.entrySet()) {
                    String extra = e.getKey().equals("home") ? "Also /sethome, /homes, /delhome"
                            : e.getKey().equals("tpa") ? "Also /tpahere, /tpaccept, /tpdeny"
                            : e.getKey().equals("sell") ? "Also /worth" : "";
                    entries.add(new String[]{e.getKey(), e.getValue().name(), "&f/" + e.getKey(), extra});
                }
            }
            case "features" -> {
                for (String[] f : FEATURES) entries.add(new String[]{f[0], f[1], "&f" + f[2], f[3]});
            }
            default -> {
                return;
            }
        }
        int size = Math.min(54, Math.max(18, ((entries.size() + 9 + 8) / 9) * 9));
        Inventory inv = Bukkit.createInventory(h, size, Text.c("&4⚙ &c" + Text.pretty(kind)));
        h.inventory = inv;
        for (int i = 0; i < size; i++) inv.setItem(i, Gui.filler());
        int slot = 0;
        for (String[] en : entries) {
            if (slot >= size - 9) break;
            boolean on = isOn(kind, en[0]);
            Material icon = Material.matchMaterial(en[1]);
            List<String> lore = new ArrayList<>();
            if (!en[3].isEmpty()) for (String line : en[3].split("\\|")) lore.add("&7" + line);
            lore.add("");
            lore.add(on ? "&a&l● ON" : "&c&l● OFF");
            lore.add("&eClick to turn " + (on ? "OFF" : "ON"));
            ItemStack it = Gui.item(icon == null ? Material.PAPER : icon, (on ? "&a" : "&c") + Text.c(en[2]).replaceAll("§.", ""), lore);
            ItemMeta m = it.getItemMeta();
            if (m != null) {
                m.setEnchantmentGlintOverride(on);
                it.setItemMeta(m);
            }
            inv.setItem(slot, it);
            h.slots.put(slot, en[0]);
            slot++;
        }
        inv.setItem(size - 5, Gui.item(Material.ARROW, "&e◀ Back"));
        p.openInventory(inv);
    }

    private boolean isOn(String kind, String id) {
        return switch (kind) {
            case "planets" -> planetOn(id);
            case "crates" -> crateOn(id);
            case "commands" -> commandOn(id);
            case "features" -> featureOn(id);
            default -> true;
        };
    }

    private void toggle(Player p, String kind, String id) {
        Set<String> set = switch (kind) {
            case "planets" -> offPlanets;
            case "crates" -> offCrates;
            case "commands" -> offCommands;
            default -> offFeatures;
        };
        String key = kind.equals("features") ? id : id.toLowerCase();
        boolean nowOn = set.remove(key);
        if (!nowOn) set.add(key);
        save();
        if (kind.equals("features") && key.equals("events") && !nowOn) plugin.events().end(true);
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 1f, nowOn ? 1.4f : 0.8f);
        Text.msg(p, Text.pretty(kind.substring(0, kind.length() - 1)) + " &f" + id + " &7is now " + (nowOn ? "&aON" : "&cOFF") + "&7.");
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || !p.hasPermission("galaxycraft.admin")) return;
        int raw = e.getRawSlot();
        int size = e.getView().getTopInventory().getSize();
        if (raw < 0 || raw >= size) return;
        if (h.kind.equals("main")) {
            String target = switch (raw) {
                case 10 -> "planets";
                case 12 -> "crates";
                case 14 -> "commands";
                case 16 -> "features";
                default -> null;
            };
            if (target != null) Bukkit.getScheduler().runTask(plugin, () -> openList(p, target));
            return;
        }
        if (raw == size - 5) {
            Bukkit.getScheduler().runTask(plugin, () -> openMain(p));
            return;
        }
        String id = h.slots.get(raw);
        if (id == null) return;
        toggle(p, h.kind, id);
        Bukkit.getScheduler().runTask(plugin, () -> openList(p, h.kind));
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    static class Holder implements InventoryHolder {
        final String kind;
        final Map<Integer, String> slots = new HashMap<>();
        Inventory inventory;

        Holder(String kind) {
            this.kind = kind;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
