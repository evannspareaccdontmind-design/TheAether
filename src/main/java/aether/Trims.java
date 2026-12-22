package aether;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;

/** /aether ability trims: restyle your armor. Tier II and up. */
final class Trims implements Listener {
    private static final int[] PIECE_SLOTS = {39, 40, 41, 42};
    private static final String[] PIECES = {"helmet", "chestplate", "leggings", "boots"};

    private static final class Screen implements InventoryHolder {
        Inventory inv;
        @Override public Inventory getInventory() { return inv; }
    }

    private static final class State {
        TrimPattern pattern;
        TrimMaterial material;
        final boolean[] pieces = new boolean[4];
    }

    private final AetherPlugin plugin;
    private final NamespacedKey whisperKey;
    private final Map<UUID, State> states = new HashMap<>();
    private List<TrimPattern> patterns;
    private List<TrimMaterial> materials;

    Trims(AetherPlugin plugin) {
        this.plugin = plugin;
        whisperKey = new NamespacedKey(plugin, "old_trim");
    }

    private void load() {
        if (patterns != null) return;
        patterns = new ArrayList<>();
        materials = new ArrayList<>();
        for (TrimPattern t : RegistryAccess.registryAccess().getRegistry(RegistryKey.TRIM_PATTERN)) patterns.add(t);
        for (TrimMaterial m : RegistryAccess.registryAccess().getRegistry(RegistryKey.TRIM_MATERIAL)) materials.add(m);
    }

    private static String pretty(NamespacedKey key) {
        StringBuilder out = new StringBuilder();
        for (String part : key.getKey().split("_")) {
            if (part.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            out.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return out.toString();
    }

    private static Material patternIcon(TrimPattern t) {
        Material m = Material.matchMaterial(t.getKey().getKey().toUpperCase(Locale.ROOT) + "_ARMOR_TRIM_SMITHING_TEMPLATE");
        return m == null ? Material.PAPER : m;
    }

    private static Material materialIcon(TrimMaterial t) {
        String name = switch (t.getKey().getKey()) {
            case "quartz" -> "QUARTZ";
            case "iron" -> "IRON_INGOT";
            case "netherite" -> "NETHERITE_INGOT";
            case "redstone" -> "REDSTONE";
            case "copper" -> "COPPER_INGOT";
            case "gold" -> "GOLD_INGOT";
            case "emerald" -> "EMERALD";
            case "diamond" -> "DIAMOND";
            case "lapis" -> "LAPIS_LAZULI";
            case "amethyst" -> "AMETHYST_SHARD";
            case "resin" -> "RESIN_BRICK";
            default -> "PAPER";
        };
        Material m = Material.matchMaterial(name);
        return m == null ? Material.PAPER : m;
    }

    private static ItemStack icon(Material m, String name, NamedTextColor color, boolean glow, String... lore) {
        ItemStack item = new ItemStack(m);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
        List<Component> lines = new ArrayList<>();
        for (String line : lore) lines.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        meta.lore(lines);
        if (glow) meta.setEnchantmentGlintOverride(true);
        item.setItemMeta(meta);
        return item;
    }

    void open(Player p) {
        if (plugin.rank(p.getUniqueId()) < 2) {
            AetherPlugin.msg(p, "Armor trims need rank II (Aetherling) or higher.");
            return;
        }
        load();
        states.computeIfAbsent(p.getUniqueId(), k -> new State());
        Screen screen = new Screen();
        screen.inv = Bukkit.createInventory(screen, 54, Component.text("✦ Armor Trims ✦", NamedTextColor.GOLD));
        draw(p, screen);
        p.openInventory(screen.inv);
        p.playSound(p.getLocation(), Sound.BLOCK_SMITHING_TABLE_USE, 1f, 1.2f);
    }

    private void draw(Player p, Screen screen) {
        State st = states.get(p.getUniqueId());
        Inventory inv = screen.inv;
        inv.clear();
        for (int i = 0; i < Math.min(18, patterns.size()); i++) {
            TrimPattern t = patterns.get(i);
            boolean on = t.equals(st.pattern);
            inv.setItem(i, icon(patternIcon(t), pretty(t.getKey()), NamedTextColor.AQUA, on, "Trim pattern", on ? "Selected" : "Click to choose"));
        }
        for (int i = 0; i < Math.min(18, materials.size()); i++) {
            TrimMaterial t = materials.get(i);
            boolean on = t.equals(st.material);
            inv.setItem(18 + i, icon(materialIcon(t), pretty(t.getKey()), NamedTextColor.YELLOW, on, "Trim material", on ? "Selected" : "Click to choose"));
        }
        boolean all = true;
        for (boolean b : st.pieces) all &= b;
        inv.setItem(37, icon(Material.NETHER_STAR, "Select all pieces", NamedTextColor.GOLD, all, all ? "Click to clear" : "Click to select every piece"));
        ItemStack[] worn = {p.getInventory().getHelmet(), p.getInventory().getChestplate(),
                p.getInventory().getLeggings(), p.getInventory().getBoots()};
        for (int i = 0; i < 4; i++) {
            ItemStack w = worn[i];
            if (w == null || w.getType().isAir()) {
                inv.setItem(PIECE_SLOTS[i], icon(Material.BARRIER, "No " + PIECES[i], NamedTextColor.RED, false));
                continue;
            }
            ItemStack show = w.clone();
            ItemMeta meta = show.getItemMeta();
            meta.lore(List.of(Component.text(st.pieces[i] ? "Selected" : "Click to select", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false)));
            meta.setEnchantmentGlintOverride(st.pieces[i] ? Boolean.TRUE : null);
            show.setItemMeta(meta);
            inv.setItem(PIECE_SLOTS[i], show);
        }
        int count = 0;
        for (boolean b : st.pieces) if (b) count++;
        inv.setItem(43, icon(Material.SHEARS, "Remove trim", NamedTextColor.RED, false, "Strip the trim from selected pieces"));
        inv.setItem(45, icon(Material.ARROW, "Back", NamedTextColor.YELLOW, false));
        inv.setItem(49, icon(Material.SMITHING_TABLE, "Apply trim", NamedTextColor.GREEN, count > 0 && st.pattern != null && st.material != null,
                "Pattern: " + (st.pattern == null ? "none" : pretty(st.pattern.getKey())),
                "Material: " + (st.material == null ? "none" : pretty(st.material.getKey())),
                "Pieces selected: " + count));
        inv.setItem(53, icon(Material.BARRIER, "Close", NamedTextColor.RED, false));
        ItemStack filler = icon(Material.BLACK_STAINED_GLASS_PANE, " ", NamedTextColor.WHITE, false);
        for (int i = 36; i < 54; i++) if (inv.getItem(i) == null) inv.setItem(i, filler);
    }

    @EventHandler public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Screen) e.setCancelled(true);
    }

    @EventHandler public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Screen screen)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        int slot = e.getSlot();
        plugin.getServer().getScheduler().runTask(plugin, () -> click(p, screen, slot));
    }

    private void click(Player p, Screen screen, int slot) {
        State st = states.get(p.getUniqueId());
        if (st == null || patterns == null || plugin.rank(p.getUniqueId()) < 2) return;
        if (slot < 18 && slot < patterns.size()) st.pattern = patterns.get(slot);
        else if (slot >= 18 && slot < 36 && slot - 18 < materials.size()) st.material = materials.get(slot - 18);
        else if (slot == 37) {
            boolean all = true;
            for (boolean b : st.pieces) all &= b;
            Arrays.fill(st.pieces, !all);
        }
        else if (slot >= 39 && slot <= 42) st.pieces[slot - 39] = !st.pieces[slot - 39];
        else if (slot == 43) change(p, st, true);
        else if (slot == 49) change(p, st, false);
        else if (slot == 45) { plugin.ui.openMain(p); return; }
        else if (slot == 53) { p.closeInventory(); return; }
        else return;
        if (p.getOpenInventory().getTopInventory().getHolder() == screen) draw(p, screen);
    }

    private void change(Player p, State st, boolean remove) {
        if (!remove && (st.pattern == null || st.material == null)) {
            AetherPlugin.msg(p, "Choose a pattern and a material first.");
            return;
        }
        PlayerInventory inv = p.getInventory();
        ItemStack[] armor = inv.getArmorContents(); // boots, leggings, chestplate, helmet
        int changed = 0;
        for (int i = 0; i < 4; i++) {
            if (!st.pieces[i]) continue;
            ItemStack item = armor[3 - i];
            if (item == null || !(item.getItemMeta() instanceof ArmorMeta meta)) continue;
            meta.setTrim(remove ? null : new ArmorTrim(st.material, st.pattern));
            meta.getPersistentDataContainer().remove(whisperKey);
            item.setItemMeta(meta);
            changed++;
        }
        if (changed == 0) {
            AetherPlugin.msg(p, "Select at least one worn armor piece.");
            return;
        }
        inv.setArmorContents(armor);
        p.getWorld().spawnParticle(Particle.END_ROD, p.getLocation().add(0, 1, 0), 50, 0.4, 0.8, 0.4, 0.05);
        p.getWorld().spawnParticle(Particle.ENCHANT, p.getLocation().add(0, 1.5, 0), 60, 0.5, 0.7, 0.5, 0.5);
        p.playSound(p.getLocation(), Sound.BLOCK_SMITHING_TABLE_USE, 1f, 1.1f);
        p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.6f);
        AetherPlugin.msg(p, (remove ? "Removed trims from " : "Applied the trim to ") + changed + " piece(s).");
    }

    @EventHandler public void onQuit(PlayerQuitEvent e) { states.remove(e.getPlayer().getUniqueId()); }
}
