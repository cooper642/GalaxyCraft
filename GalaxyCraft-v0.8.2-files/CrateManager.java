package dev.galaxycraft.crates;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.items.CustomItemDef;
import dev.galaxycraft.items.Rarity;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

@SuppressWarnings("deprecation")
public class CrateManager {

    public record Reward(String itemId, int amount, int weight) {}

    public record CrateDef(String id, String name, Material material, int forgeCost,
                           List<String> description, List<Reward> rewards) {}

    private static final int REEL_START = 9;
    private static final int REEL_END = 17;
    private static final int WIN_SLOT = 13;
    private static final int STEPS = 30;

    private final GalaxyCraft plugin;
    private final Map<String, CrateDef> crates = new LinkedHashMap<>();

    public CrateManager(GalaxyCraft plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ loading

    public void load() {
        crates.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(new File(plugin.getDataFolder(), "crates.yml"));
        ConfigurationSection root = y.getConfigurationSection("crates");
        if (root == null) return;
        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            if (s == null) continue;
            Material mat = Material.matchMaterial(s.getString("material", "CHEST"));
            if (mat == null) mat = Material.CHEST;
            List<Reward> rewards = new ArrayList<>();
            for (Map<?, ?> m : s.getMapList("rewards")) {
                Object item = m.get("item");
                if (item == null) continue;
                String itemId = item.toString().toLowerCase();
                if (plugin.items().get(itemId) == null) {
                    plugin.getLogger().warning("Crate '" + id + "' references unknown item '" + itemId + "'");
                    continue;
                }
                rewards.add(new Reward(itemId, toInt(m.get("amount"), 1), Math.max(1, toInt(m.get("weight"), 1))));
            }
            crates.put(id.toLowerCase(), new CrateDef(id.toLowerCase(), s.getString("name", Text.pretty(id)), mat,
                    s.getInt("forge-cost", 0), s.getStringList("description"), rewards));
        }
        plugin.getLogger().info("Loaded " + crates.size() + " loot crates.");
    }

    private static int toInt(Object o, int def) {
        if (o instanceof Number n) return n.intValue();
        try {
            return o == null ? def : Integer.parseInt(o.toString());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public CrateDef get(String id) {
        return id == null ? null : crates.get(id.toLowerCase());
    }

    public Collection<CrateDef> all() {
        return crates.values();
    }

    // ------------------------------------------------------------------ crate items

    public ItemStack createCrateItem(CrateDef c, int amount) {
        ItemStack it = new ItemStack(c.material(), Math.max(1, Math.min(64, amount)));
        ItemMeta m = it.getItemMeta();
        m.setDisplayName(Text.c(c.name()));
        List<String> lore = new ArrayList<>();
        lore.add("&8Loot Crate");
        lore.add("");
        for (String d : c.description()) lore.add("&7" + d);
        lore.add("");
        lore.add("&eRight-click to open!");
        m.setLore(Text.c(lore));
        m.setEnchantmentGlintOverride(true);
        m.getPersistentDataContainer().set(plugin.keyCrateId(), PersistentDataType.STRING, c.id());
        it.setItemMeta(m);
        return it;
    }

    public CrateDef getCrate(ItemStack stack) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) return null;
        return get(stack.getItemMeta().getPersistentDataContainer().get(plugin.keyCrateId(), PersistentDataType.STRING));
    }

    // ------------------------------------------------------------------ opening

    /** Rewards a player could still win (one-of-a-kind items that already exist are removed). */
    private List<Reward> pool(CrateDef c) {
        List<Reward> list = new ArrayList<>();
        for (Reward r : c.rewards()) {
            CustomItemDef d = plugin.items().get(r.itemId());
            if (d == null) continue;
            if (d.unique() && plugin.uniques().isMinted(d.id())) continue;
            CustomItemDef cur = plugin.items().currency();
            if (cur != null && cur.id().equals(d.id()) && plugin.items().fragmentsOnlyFromQuests()) continue;
            list.add(r);
        }
        return list;
    }

    private Reward roll(List<Reward> pool) {
        int total = 0;
        for (Reward r : pool) total += r.weight();
        int pick = ThreadLocalRandom.current().nextInt(total);
        for (Reward r : pool) {
            pick -= r.weight();
            if (pick < 0) return r;
        }
        return pool.get(pool.size() - 1);
    }

    /** Opens a crate for a player. Returns false if the crate had nothing left to give. */
    public boolean open(Player p, CrateDef c) {
        List<Reward> pool = pool(c);
        if (pool.isEmpty()) {
            Text.msg(p, "&cThis crate has nothing left to give.");
            return false;
        }

        // Decide (and if needed, claim) the reward now so nobody else can win the same unique item.
        ItemStack prize = null;
        CustomItemDef prizeDef = null;
        for (int attempt = 0; attempt < 10 && prize == null; attempt++) {
            Reward r = roll(pool);
            prizeDef = plugin.items().get(r.itemId());
            prize = prizeDef.unique()
                    ? plugin.items().mintUnique(prizeDef, p.getName())
                    : plugin.items().create(prizeDef, r.amount());
            if (prize == null) pool.remove(r);
            if (pool.isEmpty()) break;
        }
        if (prize == null) {
            Text.msg(p, "&cThis crate has nothing left to give.");
            return false;
        }

        CrateGui gui = new CrateGui(c, prize, prizeDef);
        Inventory inv = Bukkit.createInventory(gui, 27, Text.c(c.name()));
        gui.inventory = inv;
        ItemStack border = pane(Material.BLACK_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 27; i++) inv.setItem(i, border);
        inv.setItem(4, pane(Material.LIME_STAINED_GLASS_PANE, "&a▼"));
        inv.setItem(22, pane(Material.LIME_STAINED_GLASS_PANE, "&a▲"));
        for (int i = REEL_START; i <= REEL_END; i++) inv.setItem(i, randomPreview(pool));

        p.openInventory(inv);
        spin(p, gui, pool, 0);
        plugin.quests().progress(p, "CRATE", c.id(), 1);
        return true;
    }

    private void spin(Player p, CrateGui gui, List<Reward> pool, int step) {
        if (gui.finished) return;
        Inventory inv = gui.inventory;
        for (int i = REEL_START; i < REEL_END; i++) inv.setItem(i, inv.getItem(i + 1));
        // The prize is inserted so that it lands exactly on the winning slot on the last step.
        inv.setItem(REEL_END, step == STEPS - 1 - (REEL_END - WIN_SLOT) ? gui.prize.clone() : randomPreview(pool));
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.4f, 1.0f + step / (float) STEPS);

        if (step >= STEPS - 1) {
            finish(p, gui);
            return;
        }
        long delay = 1 + step / 6;
        Bukkit.getScheduler().runTaskLater(plugin, () -> spin(p, gui, pool, step + 1), delay);
    }

    /** Gives the prize. Safe to call more than once. */
    public void finish(Player p, CrateGui gui) {
        if (gui.finished) return;
        gui.finished = true;
        for (ItemStack left : p.getInventory().addItem(gui.prize).values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
        CustomItemDef d = gui.prizeDef;
        Text.msg(p, "You found " + gui.prize.getItemMeta().getDisplayName()
                + (gui.prize.getAmount() > 1 ? Text.c(" &7x" + gui.prize.getAmount()) : "") + Text.c("&7!"));
        p.playSound(p.getLocation(), d.unique() ? Sound.UI_TOAST_CHALLENGE_COMPLETE : Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);

        Rarity min = Rarity.parse(plugin.getConfig().getString("crates.broadcast-min-rarity"), Rarity.EPIC);
        if (d.unique()) {
            Bukkit.broadcastMessage(Text.c(Text.PREFIX + "&d&l" + p.getName() + " &dhas discovered the ONE OF A KIND "
                    + gui.prize.getItemMeta().getDisplayName() + "&d!"));
            for (Player o : Bukkit.getOnlinePlayers()) o.playSound(o.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.5f, 1.2f);
        } else if (d.rarity().atLeast(min)) {
            Bukkit.broadcastMessage(Text.c(Text.PREFIX + "&e" + p.getName() + " &7pulled "
                    + gui.prize.getItemMeta().getDisplayName() + " &7from " + gui.crate.name() + "&7!"));
        }
    }

    private ItemStack randomPreview(List<Reward> pool) {
        Reward r = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        return plugin.items().create(plugin.items().get(r.itemId()), r.amount());
    }

    static ItemStack pane(Material m, String name) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.setDisplayName(Text.c(name));
        it.setItemMeta(meta);
        return it;
    }

    /** Marks the crate-opening inventory so clicks can be blocked. */
    public static class CrateGui implements InventoryHolder {
        final CrateDef crate;
        final ItemStack prize;
        final CustomItemDef prizeDef;
        Inventory inventory;
        boolean finished;

        CrateGui(CrateDef crate, ItemStack prize, CustomItemDef prizeDef) {
            this.crate = crate;
            this.prize = prize;
            this.prizeDef = prizeDef;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
