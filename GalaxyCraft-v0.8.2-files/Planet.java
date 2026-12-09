package dev.galaxycraft.planets;

import dev.galaxycraft.items.CustomItemDef;
import org.bukkit.Material;
import org.bukkit.World;

import java.util.List;

public record Planet(
        String id,
        String display,
        Material icon,
        String worldName,
        World.Environment environment,
        long seed,
        int radius,
        boolean breathable,
        List<CustomItemDef.PassiveEffect> effects,
        List<String> description,
        String discoveryCrate,
        String mobCrate,
        double mobCrateChance,
        int fragmentsMin,
        int fragmentsMax,
        String biome
) {}
