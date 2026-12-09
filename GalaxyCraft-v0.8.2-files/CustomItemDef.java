package dev.galaxycraft.items;

import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.potion.PotionEffectType;

import java.util.List;
import java.util.Map;

public record CustomItemDef(
        String id,
        String name,
        Material material,
        Rarity rarity,
        double damage,
        double defense,
        List<AbilityRoll> abilities,
        List<PassiveEffect> effects,
        Map<Enchantment, Integer> enchants,
        List<String> description,
        boolean unique,
        boolean oxygen,
        boolean glow,
        boolean unbreakable,
        String mount
) {
    public record AbilityRoll(Ability ability, double chance) {}

    public record PassiveEffect(PotionEffectType type, int amplifier) {}
}
