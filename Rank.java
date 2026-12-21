package com.aether.plugin.rank;

import java.util.*;

public enum Rank {
    SERVANT("Servant of the Aether", 1), AETHERLING("Aetherling", 2), AETHERBORN("Aetherborn", 3),
    SENTINEL("Aether Sentinel", 4), ASCENDANT("Aether Ascendant", 5), ARCHON("Aether Archon", 6),
    THEOS("Aether Theos", 7), EON("Aether Eon", 8), HOLDER("Holder of the Aether", 9);
    private final String display; private final int level;
    Rank(String display, int level) { this.display = display; this.level = level; }
    public String display() { return display; } public int level() { return level; }
    public static Optional<Rank> parse(String value) {
        if (value == null) return Optional.empty();
        return Arrays.stream(values()).filter(r -> r.name().equalsIgnoreCase(value) || r.display.equalsIgnoreCase(value)).findFirst();
    }
}
