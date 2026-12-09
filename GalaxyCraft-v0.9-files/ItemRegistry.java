package dev.galaxycraft.items;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.util.Text;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Loads items.yml and turns item definitions into real ItemStacks. */
@SuppressWarnings("deprecation")
public class ItemRegistry {

    private final GalaxyCraft plugin;
    private final Map<String, CustomItemDef> defs = new LinkedHashMap<>();

    public ItemRegistry(GalaxyCraft plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ loading

    public void load() {
        defs.clear();
        File f = new File(plugin.getDataFolder(), "items.yml");
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        ConfigurationSection root = y.getConfigurationSection("items");
        if (root == null) {
            plugin.getLogger().warning("items.yml has no 'items:' section.");
            return;
        }
        for (String id : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(id);
            if (s == null) continue;
            CustomItemDef def = parse(id, s);
            if (def != null) defs.put(id.toLowerCase(), def);
        }
        plugin.getLogger().info("Loaded " + defs.size() + " custom items.");
    }

    private CustomItemDef parse(String id, ConfigurationSection s) {
        Material mat = Material.matchMaterial(s.getString("material", "STONE"));
        if (mat == null || !mat.isItem()) {
            plugin.getLogger().warning("Item '" + id + "' has an invalid material, skipping.");
            return null;
        }
        Rarity rarity = Rarity.parse(s.getString("rarity"), Rarity.COMMON);

        List<CustomItemDef.AbilityRoll> abilities = new ArrayList<>();
        for (String raw : s.getStringList("abilities")) {
            String[] p = raw.split(":");
            Ability a = Ability.parse(p[0]);
            if (a == null) {
                plugin.getLogger().warning("Item '" + id + "': unknown ability " + p[0]);
                continue;
            }
            double chance = p.length > 1 ? parseDouble(p[1], 0.1) : 0.1;
            abilities.add(new CustomItemDef.AbilityRoll(a, chance));
        }

        List<CustomItemDef.PassiveEffect> effects = parseEffects(s.getStringList("effects"), "item " + id);

        Map<Enchantment, Integer> enchants = new LinkedHashMap<>();
        for (String raw : s.getStringList("enchants")) {
            String[] p = raw.split(":");
            Enchantment e = lookupEnchant(p[0]);
            if (e == null) {
                plugin.getLogger().warning("Item '" + id + "': unknown enchantment " + p[0]);
                continue;
            }
            enchants.put(e, p.length > 1 ? (int) parseDouble(p[1], 1) : 1);
        }

        return new CustomItemDef(
                id.toLowerCase(),
                s.getString("name", Text.pretty(id)),
                mat,
                rarity,
                s.getDouble("damage", 0),
                s.getDouble("defense", 0),
                abilities,
                effects,
                enchants,
                s.getStringList("description"),
                s.getBoolean("unique", false),
                s.getBoolean("oxygen", false),
                s.getBoolean("glow", false),
                s.getBoolean("unbreakable", false),
                s.getString("mount")
        );
    }

    public List<CustomItemDef.PassiveEffect> parseEffects(List<String> raw, String where) {
        List<CustomItemDef.PassiveEffect> list = new ArrayList<>();
        for (String r : raw) {
            String[] p = r.split(":");
            PotionEffectType type = lookupEffect(p[0]);
            if (type == null) {
                plugin.getLogger().warning(where + ": unknown potion effect " + p[0]);
                continue;
            }
            list.add(new CustomItemDef.PassiveEffect(type, p.length > 1 ? (int) parseDouble(p[1], 0) : 0));
        }
        return list;
    }

    private static PotionEffectType lookupEffect(String name) {
        try {
            return Registry.EFFECT.get(NamespacedKey.minecraft(name.trim().toLowerCase()));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Enchantment lookupEnchant(String name) {
        try {
            return Registry.ENCHANTMENT.get(NamespacedKey.minecraft(name.trim().toLowerCase()));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static double parseDouble(String s, double def) {
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    // ------------------------------------------------------------------ lookup

    public CustomItemDef get(String id) {
        return id == null ? null : defs.get(id.toLowerCase());
    }

    public Collection<CustomItemDef> all() {
        return defs.values();
    }

    public String getId(ItemStack stack) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) return null;
        return stack.getItemMeta().getPersistentDataContainer().get(plugin.keyItemId(), PersistentDataType.STRING);
    }

    public CustomItemDef getDef(ItemStack stack) {
        return get(getId(stack));
    }

    public boolean isUnique(ItemStack stack) {
        CustomItemDef d = getDef(stack);
        return d != null && d.unique();
    }

    // ------------------------------------------------------------------ building

    /** Builds an item. For one-of-a-kind items use {@link #mintUnique} instead (this makes a preview copy). */
    public ItemStack create(CustomItemDef def, int amount) {
        ItemStack it = new ItemStack(def.material(), Math.max(1, Math.min(amount, def.material().getMaxStackSize())));
        ItemMeta m = it.getItemMeta();
        if (m == null) return it;

        m.setDisplayName(Text.c(def.rarity().color() + (def.unique() ? "&l" : "") + def.name()));

        List<String> lore = new ArrayList<>();
        lore.add(def.rarity().color() + "&l" + def.rarity().label().toUpperCase());
        boolean stats = def.damage() > 0 || def.defense() > 0 || def.oxygen();
        if (stats) lore.add("");
        if (def.damage() > 0) lore.add("&7Damage Bonus: &c+" + Text.num(def.damage()));
        if (def.defense() > 0) lore.add("&7Defense: &b+" + Text.num(def.defense()));
        if (def.oxygen()) lore.add("&b◎ Oxygen Sealed &7(breathe in space)");
        if (!def.abilities().isEmpty()) {
            lore.add("");
            for (CustomItemDef.AbilityRoll r : def.abilities()) {
                lore.add(r.ability().display() + " &8(" + Math.round(r.chance() * 100) + "% on hit)");
                lore.add("  &7" + r.ability().description());
            }
        }
        if (!def.effects().isEmpty()) {
            lore.add("");
            for (CustomItemDef.PassiveEffect e : def.effects()) {
                lore.add("&d✧ " + Text.pretty(e.type().getKey().getKey()) + " " + Text.roman(e.amplifier() + 1)
                        + " &8(while equipped)");
            }
        }
        if (!def.description().isEmpty()) {
            lore.add("");
            for (String d : def.description()) lore.add("&7&o" + d);
        }
        if (def.mount() != null) {
            lore.add("");
            lore.add("&a☘ MOUNT &7- right-click to ride");
            lore.add("&7Right-click again (or hop off) to send it away.");
        }
        if (def.unique()) {
            lore.add("");
            lore.add("&d&l✦ ONE OF A KIND ✦");
            lore.add("&5Only one exists in the whole galaxy.");
        }
        m.setLore(Text.c(lore));

        for (Map.Entry<Enchantment, Integer> e : def.enchants().entrySet()) {
            m.addEnchant(e.getKey(), e.getValue(), true);
        }
        if (def.glow()) m.setEnchantmentGlintOverride(true);
        if (def.unbreakable()) {
            m.setUnbreakable(true);
            m.addItemFlags(ItemFlag.HIDE_UNBREAKABLE);
        }

        PersistentDataContainer pdc = m.getPersistentDataContainer();
        pdc.set(plugin.keyItemId(), PersistentDataType.STRING, def.id());
        it.setItemMeta(m);
        return it;
    }

    /**
     * Creates the single real copy of a one-of-a-kind item and records it.
     * Returns null if it already exists somewhere in the galaxy.
     */
    public ItemStack mintUnique(CustomItemDef def, String ownerName) {
        if (!def.unique()) return create(def, 1);
        if (plugin.uniques().isMinted(def.id())) return null;
        ItemStack it = create(def, 1);
        ItemMeta m = it.getItemMeta();
        m.getPersistentDataContainer().set(plugin.keySerial(), PersistentDataType.STRING, UUID.randomUUID().toString());
        List<String> lore = m.getLore() == null ? new ArrayList<>() : new ArrayList<>(m.getLore());
        lore.add(Text.c("&8First claimed by " + ownerName));
        m.setLore(lore);
        it.setItemMeta(m);
        plugin.uniques().mint(def.id(), ownerName);
        return it;
    }

    /** The currency item (Star Fragments by default). Can be null if it was removed from items.yml. */
    public CustomItemDef currency() {
        return get(plugin.getConfig().getString("currency-item", "star_fragment"));
    }

    /** Upgrade level from /enhance (0 = not upgraded). */
    public int level(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) return 0;
        Integer l = stack.getItemMeta().getPersistentDataContainer().get(plugin.keyLevel(), PersistentDataType.INTEGER);
        return l == null ? 0 : l;
    }

    /** When true, Star Fragments can only be earned from quests (no mob, boss, crate or daily drops). */
    public boolean fragmentsOnlyFromQuests() {
        return plugin.getConfig().getBoolean("economy.fragments-only-from-quests", true);
    }

    /** Gives currency in full stacks; anything that doesn't fit drops at the player's feet. */
    public void giveCurrency(org.bukkit.entity.Player p, int amount) {
        CustomItemDef c = currency();
        if (c == null) return;
        int max = c.material().getMaxStackSize();
        while (amount > 0) {
            int n = Math.min(max, amount);
            dev.galaxycraft.util.Gui.give(p, create(c, n));
            amount -= n;
        }
    }

    /** Counts how many of a custom item a player is carrying. */
    public int count(org.bukkit.inventory.PlayerInventory inv, String id) {
        int total = 0;
        for (ItemStack s : inv.getStorageContents()) {
            if (id.equals(getId(s))) total += s.getAmount();
        }
        return total;
    }

    /** Removes up to {@code amount} of a custom item. Returns true if the full amount was removed. */
    public boolean remove(org.bukkit.inventory.PlayerInventory inv, String id, int amount) {
        if (count(inv, id) < amount) return false;
        ItemStack[] contents = inv.getStorageContents();
        for (int i = 0; i < contents.length && amount > 0; i++) {
            ItemStack s = contents[i];
            if (!id.equals(getId(s))) continue;
            int take = Math.min(amount, s.getAmount());
            s.setAmount(s.getAmount() - take);
            amount -= take;
            contents[i] = s.getAmount() <= 0 ? null : s;
        }
        inv.setStorageContents(contents);
        return true;
    }
}
