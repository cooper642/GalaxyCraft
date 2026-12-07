package dev.galaxycraft.items;

public enum Rarity {
    COMMON("&f", "Common"),
    UNCOMMON("&a", "Uncommon"),
    RARE("&9", "Rare"),
    EPIC("&5", "Epic"),
    LEGENDARY("&6", "Legendary"),
    MYTHIC("&d", "Mythic");

    private final String color;
    private final String label;

    Rarity(String color, String label) {
        this.color = color;
        this.label = label;
    }

    public String color() { return color; }
    public String label() { return label; }

    public boolean atLeast(Rarity other) {
        return ordinal() >= other.ordinal();
    }

    public static Rarity parse(String s, Rarity fallback) {
        if (s == null) return fallback;
        try {
            return valueOf(s.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
}
