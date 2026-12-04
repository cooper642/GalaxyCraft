package dev.galaxycraft.items;

import dev.galaxycraft.GalaxyCraft;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Remembers which one-of-a-kind items have been created, so each can only ever exist once.
 */
public class UniqueRegistry {

    private final GalaxyCraft plugin;
    private final File file;
    private final Map<String, String> minted = new LinkedHashMap<>(); // item id -> first owner

    public UniqueRegistry(GalaxyCraft plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "uniques.yml");
        load();
    }

    private void load() {
        minted.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        if (y.isConfigurationSection("minted")) {
            for (String id : y.getConfigurationSection("minted").getKeys(false)) {
                minted.put(id, y.getString("minted." + id, "?"));
            }
        }
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<String, String> e : minted.entrySet()) {
            y.set("minted." + e.getKey(), e.getValue());
        }
        try {
            y.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save uniques.yml: " + ex.getMessage());
        }
    }

    public boolean isMinted(String id) {
        return minted.containsKey(id);
    }

    public String firstOwner(String id) {
        return minted.get(id);
    }

    public void mint(String id, String owner) {
        minted.put(id, owner);
        save();
    }

    public boolean reset(String id) {
        boolean had = minted.remove(id) != null;
        if (had) save();
        return had;
    }

    public Map<String, String> all() {
        return Collections.unmodifiableMap(minted);
    }
}
