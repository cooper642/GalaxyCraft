package dev.galaxycraft.util;

import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.List;

public final class Text {

    public static final String PREFIX = "&8[&5✦ &dGalaxy&8] &7";

    private Text() {}

    public static String c(String s) {
        return ChatColor.translateAlternateColorCodes('&', s == null ? "" : s);
    }

    public static List<String> c(List<String> lines) {
        List<String> out = new ArrayList<>();
        for (String l : lines) out.add(c(l));
        return out;
    }

    public static void msg(CommandSender to, String message) {
        to.sendMessage(c(PREFIX + message));
    }

    /** "night_vision" -> "Night Vision" */
    public static String pretty(String key) {
        String[] parts = key.toLowerCase().replace('-', '_').split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return sb.toString();
    }

    public static String roman(int n) {
        String[] r = {"I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return (n >= 1 && n <= r.length) ? r[n - 1] : String.valueOf(n);
    }

    public static String num(double d) {
        return d == Math.floor(d) ? String.valueOf((long) d) : String.format("%.1f", d);
    }
}
