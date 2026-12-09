package dev.galaxycraft;

import dev.galaxycraft.admin.AdminPanel;
import dev.galaxycraft.auction.AuctionHouse;
import dev.galaxycraft.bosses.BossManager;
import dev.galaxycraft.bounties.Bounties;
import dev.galaxycraft.combat.CombatListener;
import dev.galaxycraft.combat.SafeZoneListener;
import dev.galaxycraft.commands.ExtraCommands;
import dev.galaxycraft.commands.GalaxyCommand;
import dev.galaxycraft.commands.PlayerCommands;
import dev.galaxycraft.crates.CrateListener;
import dev.galaxycraft.crates.CrateManager;
import dev.galaxycraft.economy.Bank;
import dev.galaxycraft.economy.SellManager;
import dev.galaxycraft.items.ItemRegistry;
import dev.galaxycraft.items.UniqueRegistry;
import dev.galaxycraft.mounts.MountManager;
import dev.galaxycraft.mythics.MythicsMenu;
import dev.galaxycraft.quests.QuestManager;
import dev.galaxycraft.events.PlanetEvents;
import dev.galaxycraft.items.Enhancer;
import dev.galaxycraft.ranks.Ranks;
import dev.galaxycraft.upgrades.ShipUpgrades;
import dev.galaxycraft.planets.PlanetListener;
import dev.galaxycraft.planets.PlanetManager;
import dev.galaxycraft.rewards.DailyRewards;
import dev.galaxycraft.station.SpaceStation;
import dev.galaxycraft.stats.Stats;
import dev.galaxycraft.teleport.Teleports;
import dev.galaxycraft.trade.TradeListener;
import dev.galaxycraft.trade.TradeManager;
import dev.galaxycraft.villagers.Recruiter;
import org.bukkit.NamespacedKey;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

public final class GalaxyCraft extends JavaPlugin {

    private static GalaxyCraft instance;

    private NamespacedKey keyItemId;
    private NamespacedKey keySerial;
    private NamespacedKey keyCrateId;
    private NamespacedKey keyLevel;

    private UniqueRegistry uniques;
    private ItemRegistry items;
    private CrateManager crates;
    private PlanetManager planets;
    private TradeManager trades;
    private MythicsMenu mythics;
    private AuctionHouse auctions;
    private Recruiter recruiter;
    private BossManager bosses;
    private SpaceStation station;
    private Stats stats;
    private DailyRewards daily;
    private Bounties bounties;
    private MountManager mounts;
    private QuestManager quests;
    private ShipUpgrades upgrades;
    private Enhancer enhancer;
    private PlanetEvents events;
    private Ranks ranks;
    private SafeZoneListener safeZones;
    private AdminPanel admin;
    private Teleports teleports;
    private Bank bank;
    private SellManager sell;

    @Override
    public void onEnable() {
        instance = this;
        keyItemId = new NamespacedKey(this, "item_id");
        keySerial = new NamespacedKey(this, "unique_serial");
        keyCrateId = new NamespacedKey(this, "crate_id");
        keyLevel = new NamespacedKey(this, "item_level");

        // Create missing files, and add anything new from this version into existing ones
        // (new planets, bosses, items, crates, quests, settings) without touching your changes.
        for (String f : new String[]{"config.yml", "items.yml", "crates.yml", "bosses.yml", "mounts.yml",
                "quests.yml", "weekly-quests.yml", "sell-prices.yml"}) {
            mergeDefaults(f);
        }
        reloadConfig();

        admin = new AdminPanel(this);
        uniques = new UniqueRegistry(this);
        items = new ItemRegistry(this);
        crates = new CrateManager(this);
        planets = new PlanetManager(this);
        trades = new TradeManager(this);
        mythics = new MythicsMenu(this);
        auctions = new AuctionHouse(this);
        recruiter = new Recruiter(this);
        stats = new Stats(this);
        daily = new DailyRewards(this);
        bounties = new Bounties(this);
        bosses = new BossManager(this);
        station = new SpaceStation(this);
        mounts = new MountManager(this);
        quests = new QuestManager(this);
        upgrades = new ShipUpgrades(this);
        enhancer = new Enhancer(this);
        events = new PlanetEvents(this);
        ranks = new Ranks(this);
        safeZones = new SafeZoneListener(this);
        teleports = new Teleports(this);
        bank = new Bank(this);
        sell = new SellManager(this);
        loadContent();
        station.load();

        PluginManager pm = getServer().getPluginManager();
        pm.registerEvents(new CombatListener(this), this);
        pm.registerEvents(new CrateListener(this), this);
        pm.registerEvents(new PlanetListener(this), this);
        pm.registerEvents(new TradeListener(this), this);
        pm.registerEvents(mythics, this);
        pm.registerEvents(auctions, this);
        pm.registerEvents(recruiter, this);
        pm.registerEvents(safeZones, this);
        pm.registerEvents(admin, this);
        pm.registerEvents(teleports, this);
        pm.registerEvents(bank, this);
        pm.registerEvents(sell, this);
        pm.registerEvents(bosses, this);
        pm.registerEvents(station, this);
        pm.registerEvents(stats, this);
        pm.registerEvents(daily, this);
        pm.registerEvents(bounties, this);
        pm.registerEvents(mounts, this);
        pm.registerEvents(quests, this);
        pm.registerEvents(upgrades, this);
        pm.registerEvents(ranks, this);

        register("galaxy", new GalaxyCommand(this));
        PlayerCommands playerCommands = new PlayerCommands(this);
        register("planet", playerCommands);
        register("trade", playerCommands);
        register("forge", playerCommands);
        ExtraCommands extra = new ExtraCommands(this);
        register("mythics", extra);
        register("ah", extra);
        register("recruit", extra);
        register("station", extra);
        register("daily", extra);
        register("bounty", extra);
        register("top", extra);
        register("quests", extra);
        register("upgrades", extra);
        register("enhance", extra);
        register("rank", extra);
        register("bank", extra);
        register("sell", extra);
        register("worth", extra);
        for (String c : new String[]{"sethome", "home", "delhome", "homes", "tpa", "tpahere", "tpaccept", "tpdeny"}) {
            register(c, teleports);
        }

        // Gear effects, planet gravity and oxygen - once per second.
        getServer().getScheduler().runTaskTimer(this, planets::tick, 20L, 20L);
        // Track who holds each mythic (every 10s) and return expired auctions (every minute).
        getServer().getScheduler().runTaskTimer(this, mythics::scan, 100L, 200L);
        getServer().getScheduler().runTaskTimer(this, auctions::expireTick, 600L, 1200L);
        getServer().getScheduler().runTaskTimer(this, bosses::tick, 40L, 20L);
        getServer().getScheduler().runTaskTimer(this, stats::scan, 200L, 600L);
        getServer().getScheduler().runTaskTimer(this, mounts::tick, 20L, 20L);
        getServer().getScheduler().runTaskTimer(this, quests::save, 600L, 600L);
        getServer().getScheduler().runTaskTimer(this, events::tick, 100L, 20L);
        getServer().getScheduler().runTaskTimer(this, bank::save, 600L, 600L);

        getLogger().info("GalaxyCraft enabled - the galaxy awaits!");
    }

    @Override
    public void onDisable() {
        if (trades != null) trades.cancelAll();
        if (planets != null) planets.saveData();
        if (auctions != null) auctions.save();
        if (bosses != null) bosses.shutdown();
        if (stats != null) stats.save();
        if (mounts != null) mounts.removeAll();
        if (quests != null) quests.save();
        if (events != null) events.end(false);
        if (bank != null) bank.save();
        if (uniques != null) uniques.save();
    }

    private void loadContent() {
        items.load();
        crates.load();
        planets.load();
        bosses.load();
        mounts.load();
        quests.load();
        ranks.load();
        sell.load();
    }

    public void reloadAll() {
        reloadConfig();
        loadContent();
    }

    private void saveIfMissing(String name) {
        if (!new File(getDataFolder(), name).exists()) saveResource(name, false);
    }

    /** Creates the file if missing; otherwise adds any settings from this version that the file doesn't have yet. */
    private void mergeDefaults(String name) {
        File f = new File(getDataFolder(), name);
        if (!f.exists()) {
            saveResource(name, false);
            return;
        }
        try (InputStream in = getResource(name)) {
            if (in == null) return;
            YamlConfiguration defaults = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
            YamlConfiguration current = YamlConfiguration.loadConfiguration(f);
            boolean changed = false;
            for (String key : defaults.getKeys(true)) {
                if (defaults.isConfigurationSection(key) || current.contains(key, true)) continue;
                current.set(key, defaults.get(key));
                changed = true;
            }
            if (changed) {
                current.save(f);
                getLogger().info("Added new settings to " + name);
            }
        } catch (Exception ex) {
            getLogger().warning("Could not update " + name + ": " + ex.getMessage());
        }
    }

    private void register(String name, TabExecutor exec) {
        PluginCommand cmd = getCommand(name);
        if (cmd == null) {
            getLogger().warning("Command /" + name + " missing from plugin.yml");
            return;
        }
        String sw = AdminPanel.switchFor(name);
        TabExecutor e = sw != null ? admin.guard(sw, exec) : exec;
        cmd.setExecutor(e);
        cmd.setTabCompleter(e);
    }

    public static GalaxyCraft get() { return instance; }

    public NamespacedKey keyItemId() { return keyItemId; }
    public NamespacedKey keySerial() { return keySerial; }
    public NamespacedKey keyCrateId() { return keyCrateId; }
    public NamespacedKey keyLevel() { return keyLevel; }

    public UniqueRegistry uniques() { return uniques; }
    public ItemRegistry items() { return items; }
    public CrateManager crates() { return crates; }
    public PlanetManager planets() { return planets; }
    public TradeManager trades() { return trades; }
    public MythicsMenu mythics() { return mythics; }
    public AuctionHouse auctions() { return auctions; }
    public Recruiter recruiter() { return recruiter; }
    public BossManager bosses() { return bosses; }
    public SpaceStation station() { return station; }
    public Stats stats() { return stats; }
    public DailyRewards daily() { return daily; }
    public Bounties bounties() { return bounties; }
    public MountManager mounts() { return mounts; }
    public QuestManager quests() { return quests; }
    public ShipUpgrades upgrades() { return upgrades; }
    public Enhancer enhancer() { return enhancer; }
    public PlanetEvents events() { return events; }
    public Ranks ranks() { return ranks; }
    public SafeZoneListener safeZones() { return safeZones; }
    public AdminPanel admin() { return admin; }
    public Bank bank() { return bank; }
    public SellManager sell() { return sell; }
}
