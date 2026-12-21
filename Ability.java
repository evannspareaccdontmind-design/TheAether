package aether;

import org.bukkit.Material;

public enum Ability {
    WRATH("Divine Wrath", Material.TRIDENT),
    WINGS("Wings of the Aether", Material.FEATHER),
    RESTORATION("Celestial Restoration", Material.GOLDEN_APPLE),
    PROTECTION("Divine Protection", Material.SHIELD),
    NOVA("Aether Nova", Material.BLAZE_POWDER),
    RIFT("Heavenly Rift", Material.ENDER_PEARL),
    GATEWAY("Heavenly Gateway", Material.ENDER_EYE),
    OVERLOAD("Divine Overload", Material.DRAGON_BREATH),
    DOMINION("Eternal Dominion", Material.NETHER_STAR);

    final String title;
    final Material icon;

    Ability(String title, Material icon) { this.title = title; this.icon = icon; }
}
