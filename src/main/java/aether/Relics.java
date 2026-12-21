package aether;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/** The Aether item, the rival weapon, bound players, curse and heartbeat. */
final class Relics implements Listener {
    private static final List<String> BUFFS = List.of("strength", "speed", "resistance", "regeneration", "haste", "fire_resistance");

    private final AetherPlugin plugin;
    private final NamespacedKey aether, weapon;
    private final File file;
    private final YamlConfiguration data;
    private int ticks;

    private static final class Menu implements InventoryHolder {
        final UUID servant; // null = the list of players
        final Map<Integer, UUID> players = new HashMap<>();
        Inventory inv;
        Menu(UUID servant) { this.servant = servant; }
        @Override public Inventory getInventory() { return inv; }
    }

    Relics(AetherPlugin plugin) {
        this.plugin = plugin;
        aether = new NamespacedKey(plugin, "aether");
        weapon = new NamespacedKey(plugin, "skyrender");
        file = new File(plugin.getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(file);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    private void save() {
        try { data.save(file); }
        catch (IOException e) { plugin.getLogger().warning("Could not save data.yml: " + e.getMessage()); }
    }

    // ---------- items ----------
    private static boolean is(ItemStack item, NamespacedKey key) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    private static boolean carries(Player p, NamespacedKey key) {
        for (ItemStack item : p.getInventory().getContents()) if (is(item, key)) return true;
        return is(p.getItemOnCursor(), key);
    }

    boolean hasAether(Player p) { return carries(p, aether); }

    boolean cursed(Player p) { return data.getLong("curse." + p.getUniqueId()) > System.currentTimeMillis(); }

    void give(CommandSender sender, Player p, boolean isWeapon) {
        if (!isWeapon && (!plugin.listed("holder", p.getUniqueId()) || cursed(p))) {
            AetherPlugin.msg(sender, "They must be on the holder whitelist and not cursed.");
            return;
        }
        ItemStack item = new ItemStack(isWeapon ? Material.NETHERITE_SWORD : Material.NETHER_STAR);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(isWeapon ? "✦ Skyrender, Bane of the Aether ✦" : "✦ The Aether ✦",
                isWeapon ? NamedTextColor.RED : NamedTextColor.GOLD));
        meta.lore(List.of(Component.text(isWeapon ? "Right-click the bearer to destroy their Aether." : "The heavens answer its bearer.",
                NamedTextColor.GRAY)));
        meta.getPersistentDataContainer().set(isWeapon ? weapon : aether, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        if (!p.getInventory().addItem(item).isEmpty()) AetherPlugin.msg(sender, "Their inventory is full.");
    }

    // ---------- effects, worthiness, heartbeat ----------
    private static void buff(Player p, String name, int level) {
        PotionEffectType type = Registry.EFFECT.get(NamespacedKey.minecraft(name));
        if (type != null && level > 0) p.addPotionEffect(new PotionEffect(type, 60, level - 1, true, false));
    }

    private int level(UUID servant, String name) {
        return data.getInt("servants." + servant + "." + name, plugin.getConfig().getInt("servant-effects." + name));
    }

    private void tick() {
        ticks++;
        List<Player> wielders = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!carries(p, weapon) || !worthy(p)) continue;
            wielders.add(p);
            for (String b : BUFFS) buff(p, b, plugin.getConfig().getInt("weapon.effects." + b));
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            if (plugin.listed("second", id)) for (String b : BUFFS) buff(p, b, level(id, b));
            if (!plugin.listed("holder", id) || !hasAether(p)) continue;
            for (String b : BUFFS) buff(p, b, plugin.getConfig().getInt("bearer-effects." + b));
            double range = plugin.getConfig().getDouble("heartbeat-range");
            boolean near = wielders.stream().anyMatch(w -> w != p && w.getWorld() == p.getWorld()
                    && w.getLocation().distanceSquared(p.getLocation()) <= range * range);
            if (!near) continue;
            p.playSound(p.getLocation(), Sound.ENTITY_WARDEN_HEARTBEAT, 1f, 1f);
            if (ticks % 15 == 0) AetherPlugin.msg(p, "The Aether trembles. Skyrender is near.");
        }
    }

    private boolean worthy(Player p) {
        UUID id = p.getUniqueId();
        if (data.getBoolean("worthy." + id) || plugin.listed("weapon", id)) return true;
        if (data.getLong("retry." + id) <= System.currentTimeMillis()
                && ThreadLocalRandom.current().nextInt(100) < plugin.getConfig().getInt("weapon.chance")) {
            data.set("worthy." + id, true);
            save();
            AetherPlugin.msg(p, "Skyrender accepts you.");
            return true;
        }
        if (data.getLong("retry." + id) <= System.currentTimeMillis()) {
            data.set("retry." + id, System.currentTimeMillis() + plugin.getConfig().getLong("weapon.retry-seconds") * 1000);
            save();
            AetherPlugin.msg(p, "Skyrender judges you and finds you weak.");
        }
        for (int i = 0; i < p.getInventory().getSize(); i++) {
            ItemStack item = p.getInventory().getItem(i);
            if (!is(item, weapon)) continue;
            p.getInventory().setItem(i, null);
            p.getWorld().dropItem(p.getLocation(), item).setPickupDelay(60);
        }
        return false;
    }

    @EventHandler(ignoreCancelled = true) public void onPickup(EntityPickupItemEvent e) {
        ItemStack item = e.getItem().getItemStack();
        if (is(item, aether) && !(e.getEntity() instanceof Player p && plugin.listed("holder", p.getUniqueId()) && !cursed(p)))
            e.setCancelled(true);
        if (is(item, weapon) && !(e.getEntity() instanceof Player)) e.setCancelled(true);
    }

    @EventHandler public void onStrike(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (e.getHand() != EquipmentSlot.HAND || (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK)) return;
        if (!is(e.getItem(), weapon) || !worthy(p)) return;
        if (!(p.getTargetEntity(plugin.getConfig().getInt("weapon.range")) instanceof Player target) || !hasAether(target)) return;
        for (int i = 0; i < target.getInventory().getSize(); i++)
            if (is(target.getInventory().getItem(i), aether)) target.getInventory().setItem(i, null);
        if (is(target.getItemOnCursor(), aether)) target.setItemOnCursor(null);
        data.set("curse." + target.getUniqueId(),
                System.currentTimeMillis() + plugin.getConfig().getLong("curse.minutes") * 60000);
        save();
        plugin.end(target);
        target.addPotionEffect(new PotionEffect(PotionEffectType.WITHER,
                plugin.getConfig().getInt("curse.wither-seconds") * 20, 0));
        target.getWorld().strikeLightningEffect(target.getLocation());
        Bukkit.broadcast(Component.text(p.getName() + " has destroyed the Aether of " + target.getName() + "!", NamedTextColor.RED));
    }

    // ---------- the Aether cannot be dropped, stored or lost on death ----------
    @EventHandler public void onDrop(PlayerDropItemEvent e) {
        if (is(e.getItemDrop().getItemStack(), aether)) e.setCancelled(true);
    }

    @EventHandler public void onDeath(PlayerDeathEvent e) {
        if (e.getKeepInventory()) return;
        for (ItemStack item : new ArrayList<>(e.getDrops())) {
            if (!is(item, aether)) continue;
            e.getDrops().remove(item);
            e.getItemsToKeep().add(item);
        }
    }

    @EventHandler public void onUseOnEntity(PlayerInteractEntityEvent e) {
        if (is(e.getPlayer().getInventory().getItem(e.getHand()), aether)) e.setCancelled(true);
    }

    @EventHandler public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu || is(e.getOldCursor(), aether)
                && e.getView().getTopInventory().getType() != InventoryType.CRAFTING) e.setCancelled(true);
    }

    @EventHandler public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getInventory().getHolder() instanceof Menu menu) {
            e.setCancelled(true);
            if (e.getClickedInventory() != e.getInventory() || !plugin.listed("holder", p.getUniqueId()) || !hasAether(p)) return;
            int slot = e.getSlot();
            boolean lower = e.isRightClick();
            plugin.getServer().getScheduler().runTask(plugin, () -> click(p, menu, slot, lower));
            return;
        }
        if (e.getView().getTopInventory().getType() == InventoryType.CRAFTING) return;
        ItemStack swapped = e.getHotbarButton() >= 0 ? p.getInventory().getItem(e.getHotbarButton()) : null;
        if (e.getClick() == ClickType.SWAP_OFFHAND) swapped = p.getInventory().getItemInOffHand();
        if (is(e.getCurrentItem(), aether) || is(e.getCursor(), aether) || is(swapped, aether)) e.setCancelled(true);
    }

    // ---------- binding the second rank ----------
    void openServants(Player p) {
        Menu menu = new Menu(null);
        menu.inv = Bukkit.createInventory(menu, 54, Component.text("Bind the second rank"));
        int slot = 0;
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o == p || !p.canSee(o) || plugin.listed("holder", o.getUniqueId()) || slot >= 54) continue;
            boolean bound = plugin.listed("second", o.getUniqueId());
            menu.players.put(slot, o.getUniqueId());
            menu.inv.setItem(slot++, AetherPlugin.item(bound ? Material.GOLD_BLOCK : Material.PLAYER_HEAD,
                    o.getName() + (bound ? " (bound)" : " (click to bind)")));
        }
        p.openInventory(menu.inv);
    }

    private void openEffects(Player p, UUID servant) {
        Menu menu = new Menu(servant);
        menu.inv = Bukkit.createInventory(menu, 9, Component.text("Left +1, right -1"));
        for (int i = 0; i < BUFFS.size(); i++)
            menu.inv.setItem(i, AetherPlugin.item(Material.POTION, BUFFS.get(i).replace('_', ' ') + ": " + level(servant, BUFFS.get(i))));
        menu.inv.setItem(8, AetherPlugin.item(Material.BARRIER, "Release"));
        p.openInventory(menu.inv);
    }

    private void click(Player p, Menu menu, int slot, boolean lower) {
        if (menu.servant == null) {
            UUID id = menu.players.get(slot);
            if (id == null) return;
            if (!plugin.listed("second", id)) {
                plugin.setListed("second", id, true);
                Player bound = Bukkit.getPlayer(id);
                if (bound != null) bound.showTitle(Title.title(Component.text("BOUND", NamedTextColor.GOLD),
                        Component.text("The Aether has claimed you.", NamedTextColor.YELLOW)));
            }
            openEffects(p, id);
        } else if (slot == 8) {
            plugin.setListed("second", menu.servant, false);
            data.set("servants." + menu.servant, null);
            save();
            openServants(p);
        } else if (slot >= 0 && slot < BUFFS.size()) {
            String name = BUFFS.get(slot);
            int max = plugin.getConfig().getInt("max-effect-level");
            int next = Math.max(0, Math.min(max, level(menu.servant, name) + (lower ? -1 : 1)));
            data.set("servants." + menu.servant + "." + name, next);
            save();
            openEffects(p, menu.servant);
        }
    }
}
