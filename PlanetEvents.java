package dev.galaxycraft.events;

import dev.galaxycraft.GalaxyCraft;
import dev.galaxycraft.crates.CrateManager;
import dev.galaxycraft.planets.Planet;
import dev.galaxycraft.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Random galaxy events every so often:
 *  METEOR_SHOWER - crates rain down near players on one planet
 *  DOUBLE_QUESTS - all quest progress counts double, everywhere
 *  BOSS_RUSH     - a planet boss appears right now
 *  GRAVITY_STORM - super jumps and floaty falls on one planet
 */
public class PlanetEvents {

    public enum Type { METEOR_SHOWER, DOUBLE_QUESTS, BOSS_RUSH, GRAVITY_STORM }

    private final GalaxyCraft plugin;
    private Type current;
    private Planet planet;
    private long startedAt;
    private long endsAt;
    private long nextEvent;
    private BossBar bar;
    private int seconds;

    public PlanetEvents(GalaxyCraft plugin) {
        this.plugin = plugin;
    }

    public int questMultiplier() {
        return current == Type.DOUBLE_QUESTS ? 2 : 1;
    }

    private boolean enabled() {
        return plugin.getConfig().getBoolean("events.enabled", true);
    }

    private long intervalMs() {
        return Math.max(5, plugin.getConfig().getInt("events.every-minutes", 40)) * 60_000L;
    }

    // ------------------------------------------------------------------ every second

    public void tick() {
        long now = System.currentTimeMillis();
        seconds++;
        if (current != null) {
            if (now >= endsAt) {
                end(true);
            } else {
                running(now);
            }
            return;
        }
        if (!enabled() || !plugin.admin().featureOn("events") || Bukkit.getOnlinePlayers().isEmpty()) return;
        if (nextEvent == 0) nextEvent = now + intervalMs();
        if (now >= nextEvent) {
            nextEvent = now + intervalMs();
            Type[] all = Type.values();
            start(all[ThreadLocalRandom.current().nextInt(all.length)], null);
        }
    }

    private void running(long now) {
        double left = (endsAt - now) / (double) (endsAt - startedAt);
        bar.setProgress(Math.max(0, Math.min(1, left)));
        long secs = (endsAt - now) / 1000;
        bar.setTitle(Text.c(title() + " &7- " + (secs / 60) + ":" + String.format("%02d", secs % 60)));
        for (Player p : Bukkit.getOnlinePlayers()) if (!bar.getPlayers().contains(p)) bar.addPlayer(p);

        if (planet == null) return;
        World w = Bukkit.getWorld(planet.worldName());
        if (w == null) return;
        List<Player> here = new ArrayList<>();
        for (Player p : w.getPlayers()) {
            if (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE) here.add(p);
        }
        if (current == Type.METEOR_SHOWER && seconds % 12 == 0) {
            for (int i = 0; i < Math.min(3, here.size()); i++) meteor(w, here.get(ThreadLocalRandom.current().nextInt(here.size())));
        } else if (current == Type.GRAVITY_STORM) {
            for (Player p : here) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 60, 4, true, false, true));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 60, 0, true, false, true));
                if (seconds % 15 == 0) p.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 30, 1, true, true, true));
            }
        }
    }

    private void meteor(World w, Player near) {
        Location l = plugin.planets().landingNear(w, near.getLocation().getBlockX(), near.getLocation().getBlockZ(), 8, 24);
        if (l == null) return;
        w.spawnParticle(Particle.EXPLOSION, l, 4, 0.5, 0.5, 0.5, 0);
        w.spawnParticle(Particle.FLAME, l, 60, 1, 1, 1, 0.1);
        w.playSound(l, Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.7f);
        CrateManager.CrateDef crate = plugin.crates().get(pickMeteorCrate());
        if (crate == null) return;
        Item it = w.dropItem(l.clone().add(0, 0.5, 0), plugin.crates().createCrateItem(crate, 1));
        it.setGlowing(true);
        Text.msg(near, "&6☄ A meteor crashed nearby! &7Look for the glowing crate.");
    }

    private String pickMeteorCrate() {
        List<String> list = plugin.getConfig().contains("events.meteor-crates")
                ? plugin.getConfig().getStringList("events.meteor-crates")
                : List.of("starter_pod:70", "asteroid_cache:25", "nebula_cache:5");
        int total = 0;
        for (String s : list) total += weight(s);
        if (total <= 0) return "starter_pod";
        int r = ThreadLocalRandom.current().nextInt(total);
        for (String s : list) {
            r -= weight(s);
            if (r < 0) return s.split(":")[0];
        }
        return "starter_pod";
    }

    private static int weight(String s) {
        try {
            return Integer.parseInt(s.split(":")[1].trim());
        } catch (Exception e) {
            return 1;
        }
    }

    // ------------------------------------------------------------------ start / end

    /** Starts an event. Returns a message saying what happened. */
    public String start(Type type, String planetId) {
        if (current != null) end(false);
        Planet target = planetId == null ? busiestPlanet(type == Type.BOSS_RUSH) : plugin.planets().get(planetId);

        switch (type) {
            case DOUBLE_QUESTS -> {
                begin(type, null, plugin.getConfig().getInt("events.double-quests-minutes", 30));
                announce("&e&l★ DOUBLE QUESTS! &7All quest progress counts twice for the next "
                        + plugin.getConfig().getInt("events.double-quests-minutes", 30) + " minutes!");
            }
            case BOSS_RUSH -> {
                if (target == null || !plugin.bosses().spawnForPlanet(target.id())) {
                    return "No boss could spawn (nobody on a planet with a boss).";
                }
                announce("&c&l☠ BOSS RUSH! &7A boss has appeared early on " + target.display() + "&7!");
            }
            case METEOR_SHOWER, GRAVITY_STORM -> {
                if (target == null) return "Nobody is on a planet right now.";
                int mins = plugin.getConfig().getInt("events.planet-event-minutes", 4);
                begin(type, target, mins);
                announce(type == Type.METEOR_SHOWER
                        ? "&6&l☄ METEOR SHOWER &7on " + target.display() + "&7! Crates are falling from the sky for " + mins + " minutes!"
                        : "&b&l☁ GRAVITY STORM &7on " + target.display() + "&7! Gravity is going crazy for " + mins + " minutes!");
            }
        }
        return "Started " + type.name().toLowerCase() + (target != null && type != Type.DOUBLE_QUESTS ? " on " + target.id() : "") + ".";
    }

    private void begin(Type type, Planet p, int minutes) {
        current = type;
        planet = p;
        startedAt = System.currentTimeMillis();
        endsAt = startedAt + Math.max(1, minutes) * 60_000L;
        bar = Bukkit.createBossBar(Text.c(title()), type == Type.DOUBLE_QUESTS ? BarColor.GREEN : BarColor.YELLOW, BarStyle.SOLID);
        for (Player pl : Bukkit.getOnlinePlayers()) bar.addPlayer(pl);
        for (Player pl : Bukkit.getOnlinePlayers()) pl.playSound(pl.getLocation(), Sound.BLOCK_BELL_USE, 1f, 1.2f);
    }

    public void end(boolean announce) {
        if (current == null) return;
        if (announce) announce("&7The " + title() + " &7event has ended.");
        current = null;
        planet = null;
        if (bar != null) bar.removeAll();
        bar = null;
    }

    private String title() {
        if (current == null) return "";
        return switch (current) {
            case DOUBLE_QUESTS -> "&a&lDouble Quests";
            case METEOR_SHOWER -> "&6&lMeteor Shower &7on " + (planet == null ? "?" : planet.display());
            case GRAVITY_STORM -> "&b&lGravity Storm &7on " + (planet == null ? "?" : planet.display());
            case BOSS_RUSH -> "&c&lBoss Rush";
        };
    }

    private static void announce(String msg) {
        Bukkit.broadcastMessage(Text.c(Text.PREFIX + msg));
    }

    /** The planet with the most players on it (optionally only planets that have a boss). */
    private Planet busiestPlanet(boolean needsBoss) {
        Planet best = null;
        int bestCount = 0;
        for (Planet p : plugin.planets().all()) {
            World w = Bukkit.getWorld(p.worldName());
            if (w == null) continue;
            if (plugin.safeZones() != null && plugin.safeZones().isSafe(w)) continue;
            if (needsBoss && !plugin.bosses().hasBossFor(p.id())) continue;
            if (!plugin.admin().planetOn(p.id())) continue;
            int n = w.getPlayers().size();
            if (n > bestCount) {
                bestCount = n;
                best = p;
            }
        }
        return best;
    }
}
