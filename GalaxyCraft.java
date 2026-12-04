package dev.galaxycraft;

import dev.galaxycraft.combat.CombatListener;
import dev.galaxycraft.commands.GalaxyCommand;
import dev.galaxycraft.commands.PlayerCommands;
import dev.galaxycraft.crates.CrateListener;
import dev.galaxycraft.crates.CrateManager;
import dev.galaxycraft.items.ItemRegistry;
import dev.galaxycraft.items.UniqueRegistry;
import dev.galaxycraft.planets.PlanetListener;
import dev.galaxycraft.planets.PlanetManager;
import dev.galaxycraft.trade.TradeListener;
import dev.galaxycraft.trade.TradeManager;
import org.bukkit.NamespacedKey;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;

public final class GalaxyCraft extends JavaPlugin {

    private static GalaxyCraft instance;

    private NamespacedKey keyItemId;
    private NamespacedKey keySerial;
    private NamespacedKey keyCrateId;

    private UniqueRegistry uniques;
    private ItemRegistry items;
    private CrateManager crates;
    private PlanetManager planets;
    private TradeManager trades;

    @Override
    public void onEnable() {
        instance = this;
        keyItemId = new NamespacedKey(this, "item_id");
        keySerial = new NamespacedKey(this, "unique_serial");
        keyCrateId = new NamespacedKey(this, "crate_id");

        saveDefaultConfig();
        saveIfMissing("items.yml");
        saveIfMissing("crates.yml");

        uniques = new UniqueRegistry(this);
        items = new ItemRegistry(this);
        crates = new CrateManager(this);
        planets = new PlanetManager(this);
        trades = new TradeManager(this);
        loadContent();

        PluginManager pm = getServer().getPluginManager();
        pm.registerEvents(new CombatListener(this), this);
        pm.registerEvents(new CrateListener(this), this);
        pm.registerEvents(new PlanetListener(this), this);
        pm.registerEvents(new TradeListener(this), this);

        register("galaxy", new GalaxyCommand(this));
        PlayerCommands playerCommands = new PlayerCommands(this);
        register("planet", playerCommands);
        register("trade", playerCommands);
        register("forge", playerCommands);

        // Gear effects, planet gravity and oxygen - once per second.
        getServer().getScheduler().runTaskTimer(this, planets::tick, 20L, 20L);

        getLogger().info("GalaxyCraft enabled - the galaxy awaits!");
    }

    @Override
    public void onDisable() {
        if (trades != null) trades.cancelAll();
        if (planets != null) planets.saveData();
        if (uniques != null) uniques.save();
    }

    private void loadContent() {
        items.load();
        crates.load();
        planets.load();
    }

    public void reloadAll() {
        reloadConfig();
        loadContent();
    }

    private void saveIfMissing(String name) {
        if (!new File(getDataFolder(), name).exists()) saveResource(name, false);
    }

    private void register(String name, TabExecutor exec) {
        PluginCommand cmd = getCommand(name);
        if (cmd == null) {
            getLogger().warning("Command /" + name + " missing from plugin.yml");
            return;
        }
        cmd.setExecutor(exec);
        cmd.setTabCompleter(exec);
    }

    public static GalaxyCraft get() { return instance; }

    public NamespacedKey keyItemId() { return keyItemId; }
    public NamespacedKey keySerial() { return keySerial; }
    public NamespacedKey keyCrateId() { return keyCrateId; }

    public UniqueRegistry uniques() { return uniques; }
    public ItemRegistry items() { return items; }
    public CrateManager crates() { return crates; }
    public PlanetManager planets() { return planets; }
    public TradeManager trades() { return trades; }
}
