package dev.galaxycraft.items;

import dev.galaxycraft.GalaxyCraft;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

/** On-hit abilities that custom weapons can roll. */
public enum Ability {
    LIGHTNING("&e⚡ Ion Storm", "calls down lightning, +4 damage"),
    FIRE("&c✹ Solar Flare", "sets the target ablaze"),
    FREEZE("&b❄ Cryo Burst", "freezes and slows the target"),
    LIFESTEAL("&4❤ Siphon", "heals you for 30% of the hit"),
    VOID_PULL("&5☯ Void Pull", "drags the target to you and withers it"),
    SHOCKWAVE("&6✸ Shockwave", "blasts nearby enemies away"),
    CRIT("&f✦ Critical Strike", "deals 75% extra damage"),
    BLIND("&8☁ Nebula Cloud", "blinds the target");

    private final String display;
    private final String description;

    Ability(String display, String description) {
        this.display = display;
        this.description = description;
    }

    public String display() { return display; }
    public String description() { return description; }

    public static Ability parse(String s) {
        try {
            return valueOf(s.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Applies the ability and returns the (possibly changed) damage. */
    @SuppressWarnings("deprecation")
    public double apply(Player attacker, LivingEntity target, double damage) {
        World w = target.getWorld();
        Location at = target.getLocation().add(0, 1, 0);
        switch (this) {
            case LIGHTNING -> {
                w.strikeLightningEffect(target.getLocation());
                w.spawnParticle(Particle.ELECTRIC_SPARK, at, 40, 0.4, 0.8, 0.4, 0.2);
                return damage + 4;
            }
            case FIRE -> {
                target.setFireTicks(Math.max(target.getFireTicks(), 100));
                w.spawnParticle(Particle.FLAME, at, 25, 0.4, 0.6, 0.4, 0.02);
                return damage;
            }
            case FREEZE -> {
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 2));
                target.setFreezeTicks(Math.max(target.getFreezeTicks(), 160));
                w.spawnParticle(Particle.SNOWFLAKE, at, 30, 0.4, 0.6, 0.4, 0.02);
                w.playSound(at, Sound.BLOCK_GLASS_BREAK, 0.8f, 1.4f);
                return damage;
            }
            case LIFESTEAL -> {
                double max = attacker.getMaxHealth();
                attacker.setHealth(Math.min(max, attacker.getHealth() + damage * 0.3));
                w.spawnParticle(Particle.HEART, attacker.getLocation().add(0, 2, 0), 3, 0.3, 0.2, 0.3, 0);
                return damage;
            }
            case VOID_PULL -> {
                Vector v = attacker.getLocation().toVector().subtract(target.getLocation().toVector());
                if (v.lengthSquared() > 0.01) v.normalize().multiply(0.9).setY(0.35);
                final Vector pull = v;
                Bukkit.getScheduler().runTask(GalaxyCraft.get(), () -> {
                    if (target.isValid()) target.setVelocity(pull);
                });
                target.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 60, 1));
                w.spawnParticle(Particle.PORTAL, at, 60, 0.5, 0.8, 0.5, 0.5);
                w.playSound(at, Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 0.6f);
                return damage;
            }
            case SHOCKWAVE -> {
                for (Entity e : w.getNearbyEntities(target.getLocation(), 4, 2, 4)) {
                    if (!(e instanceof LivingEntity le) || e.equals(attacker)) continue;
                    Vector push = le.getLocation().toVector().subtract(attacker.getLocation().toVector());
                    if (push.lengthSquared() < 0.01) continue;
                    final Vector fpush = push.normalize().multiply(1.2).setY(0.5);
                    Bukkit.getScheduler().runTask(GalaxyCraft.get(), () -> {
                        if (le.isValid()) le.setVelocity(fpush);
                    });
                }
                w.spawnParticle(Particle.EXPLOSION, at, 3, 0.5, 0.3, 0.5, 0);
                w.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.6f, 1.2f);
                return damage;
            }
            case CRIT -> {
                w.spawnParticle(Particle.CRIT, at, 30, 0.4, 0.6, 0.4, 0.3);
                w.playSound(at, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 1f);
                return damage * 1.75;
            }
            case BLIND -> {
                target.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 50, 0));
                w.spawnParticle(Particle.SQUID_INK, at, 20, 0.4, 0.6, 0.4, 0.05);
                return damage;
            }
        }
        return damage;
    }
}
