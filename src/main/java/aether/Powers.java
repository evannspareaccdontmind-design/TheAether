package aether;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;

/** Teleports to and from members, Blessing and Execution. */
final class Powers implements Listener {
    private static final Particle.DustOptions GOLD = new Particle.DustOptions(Color.fromRGB(255, 200, 40), 1.5f);
    static final String[] KEYS = {"ascend", "summon", "summon-all", "execution", "blessing"};

    enum Mode { ASCEND, SUMMON, EXECUTE }

    private static final class Screen implements InventoryHolder {
        final Mode mode;
        final UUID target; // set on the confirmation screen
        final Map<Integer, UUID> heads = new HashMap<>();
        Inventory inv;
        Screen(Mode mode, UUID target) { this.mode = mode; this.target = target; }
        @Override public Inventory getInventory() { return inv; }
    }

    private final AetherPlugin plugin;
    private final Relics relics;
    private final Extras extras;
    private final Map<UUID, String> executed = new HashMap<>();

    Powers(AetherPlugin plugin, Relics relics, Extras extras) {
        this.plugin = plugin;
        this.relics = relics;
        this.extras = extras;
    }

    private boolean bearer(Player p) {
        return plugin.listed("holder", p.getUniqueId()) && relics.hasAether(p) && !relics.cursed(p);
    }

    private boolean member(Player o) { return plugin.rank(o.getUniqueId()) > 0; }

    void use(Player p, int index) {
        if (!bearer(p)) { AetherPlugin.msg(p, "Only the bearer can do that."); return; }
        switch (index) {
            case 13 -> picker(p, Mode.ASCEND);
            case 14 -> picker(p, Mode.SUMMON);
            case 15 -> summonAll(p);
            case 16 -> picker(p, Mode.EXECUTE);
            case 17 -> blessing(p);
            default -> { }
        }
    }

    // ---------- screens ----------
    private static ItemStack item(Material m, String name, NamedTextColor color) {
        ItemStack stack = new ItemStack(m);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
        stack.setItemMeta(meta);
        return stack;
    }

    private ItemStack head(Player o) {
        ItemStack stack = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) stack.getItemMeta();
        meta.setOwningPlayer(o);
        meta.displayName(Component.text(o.getName(), NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        int rank = plugin.rank(o.getUniqueId());
        Component line = rank > 0 ? AetherPlugin.rankName(rank) : Component.text("Not ranked", NamedTextColor.GRAY);
        meta.lore(List.of(line));
        stack.setItemMeta(meta);
        return stack;
    }

    void picker(Player p, Mode mode) {
        if (!bearer(p)) { AetherPlugin.msg(p, "Only the bearer can do that."); return; }
        Screen screen = new Screen(mode, null);
        String title = mode == Mode.ASCEND ? "Ascend to..." : mode == Mode.SUMMON ? "Summon..." : "Execute...";
        screen.inv = Bukkit.createInventory(screen, 54, Component.text(title, NamedTextColor.GOLD));
        int slot = 0;
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o == p || slot >= 54 || !p.canSee(o)) continue;
            boolean allowed = mode == Mode.EXECUTE ? !plugin.listed("holder", o.getUniqueId()) : member(o);
            if (!allowed) continue;
            screen.heads.put(slot, o.getUniqueId());
            screen.inv.setItem(slot++, head(o));
        }
        if (slot == 0) {
            AetherPlugin.msg(p, mode == Mode.EXECUTE ? "Nobody to execute." : "No Aether members are online.");
            return;
        }
        p.openInventory(screen.inv);
    }

    private void confirm(Player p, Player t) {
        Screen screen = new Screen(Mode.EXECUTE, t.getUniqueId());
        screen.inv = Bukkit.createInventory(screen, 27, Component.text("Execute " + t.getName() + "?", NamedTextColor.DARK_RED));
        screen.inv.setItem(11, item(Material.LIME_CONCRETE, "Execute", NamedTextColor.GREEN));
        screen.inv.setItem(13, head(t));
        screen.inv.setItem(15, item(Material.RED_CONCRETE, "Cancel", NamedTextColor.RED));
        p.openInventory(screen.inv);
    }

    @EventHandler public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Screen) e.setCancelled(true);
    }

    @EventHandler public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Screen screen)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        int slot = e.getSlot();
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            p.closeInventory();
            if (screen.target != null) {
                if (slot == 11) execute(p, Bukkit.getPlayer(screen.target));
                return;
            }
            UUID id = screen.heads.get(slot);
            if (id == null) return;
            Player t = Bukkit.getPlayer(id);
            if (t == null) return;
            switch (screen.mode) {
                case ASCEND -> ascend(p, t);
                case SUMMON -> summon(p, t);
                case EXECUTE -> confirm(p, t);
            }
        });
    }

    // ---------- teleports ----------
    private static void ring(Location c, double r) {
        for (double a = 0; a < Math.PI * 2; a += 0.3)
            c.getWorld().spawnParticle(Particle.DUST, c.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r), 1, 0, 0, 0, 0, GOLD);
    }

    private static void rift(Location at) {
        World w = at.getWorld();
        for (int i = 0; i < 24; i++) {
            double a = Math.PI * i / 6;
            Location l = at.clone().add(Math.cos(a) * 0.7, i * 0.1, Math.sin(a) * 0.7);
            w.spawnParticle(Particle.END_ROD, l, 1, 0, 0, 0, 0);
            w.spawnParticle(Particle.DUST, l, 1, 0, 0, 0, 0, GOLD);
        }
        w.spawnParticle(Particle.TOTEM_OF_UNDYING, at.clone().add(0, 1, 0), 20, 0.3, 0.6, 0.3, 0.2);
        w.playSound(at, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.3f);
    }

    private boolean memberOk(Player p, Player t) {
        if (!bearer(p)) { AetherPlugin.msg(p, "Only the bearer can do that."); return false; }
        if (t == null || !t.isOnline() || t == p || !member(t)) {
            AetherPlugin.msg(p, "That member is not available.");
            return false;
        }
        return true;
    }

    void ascend(Player p, Player t) {
        if (!memberOk(p, t) || !extras.ready(p, "ascend")) return;
        extras.cooldown(p, "ascend");
        rift(p.getLocation());
        p.teleport(t.getLocation());
        rift(p.getLocation());
        AetherPlugin.msg(t, p.getName() + " has ascended to you.");
    }

    void summon(Player p, Player t) {
        if (!memberOk(p, t) || !extras.ready(p, "summon")) return;
        extras.cooldown(p, "summon");
        rift(t.getLocation());
        t.teleport(p.getLocation());
        rift(t.getLocation());
        t.showTitle(Title.title(Component.text("SUMMONED", NamedTextColor.GOLD),
                Component.text("The bearer calls you.", NamedTextColor.YELLOW)));
    }

    void summonAll(Player p) {
        if (!bearer(p)) { AetherPlugin.msg(p, "Only the bearer can do that."); return; }
        List<Player> members = new ArrayList<>();
        for (Player o : Bukkit.getOnlinePlayers()) if (o != p && member(o)) members.add(o);
        if (members.isEmpty()) { AetherPlugin.msg(p, "No Aether members are online."); return; }
        if (!extras.ready(p, "summon-all")) return;
        extras.cooldown(p, "summon-all");
        int i = 0;
        for (Player o : members) {
            double angle = Math.PI * 2 * i++ / members.size();
            Location spot = p.getLocation().add(Math.cos(angle) * 2.5, 0, Math.sin(angle) * 2.5);
            if (!AetherPlugin.safe(spot)) spot = p.getLocation();
            rift(o.getLocation());
            o.teleport(spot);
            rift(spot);
            o.showTitle(Title.title(Component.text("SUMMONED", NamedTextColor.GOLD),
                    Component.text("The bearer calls all of you.", NamedTextColor.YELLOW)));
        }
        AetherPlugin.msg(p, "Summoned " + members.size() + " member(s).");
    }

    void blessing(Player p) {
        if (!bearer(p)) { AetherPlugin.msg(p, "Only the bearer can do that."); return; }
        if (!extras.ready(p, "blessing")) return;
        extras.cooldown(p, "blessing");
        double r = plugin.getConfig().getDouble("blessing.radius", 40);
        int count = 0;
        for (Player o : p.getWorld().getPlayers()) {
            if (o != p && !(member(o) && o.getLocation().distanceSquared(p.getLocation()) <= r * r)) continue;
            o.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 200, 1));
            o.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 600, 1));
            for (double y = 0; y < 2.2; y += 0.25) ring(o.getLocation().add(0, y, 0), 0.8);
            o.getWorld().spawnParticle(Particle.HEART, o.getLocation().add(0, 2, 0), 6, 0.4, 0.3, 0.4, 0);
            o.playSound(o.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.3f);
            if (o != p) AetherPlugin.msg(o, "The bearer blesses you.");
            count++;
        }
        AetherPlugin.msg(p, "Blessed " + count + " player(s).");
    }

    // ---------- execution ----------
    private String place() {
        List<String> pool = plugin.getConfig().getStringList("execution.places");
        if (pool.isEmpty()) pool = List.of("the Golden Altar of Dawn");
        String day = LocalDate.now().getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH);
        return pool.get(ThreadLocalRandom.current().nextInt(pool.size())).replace("%day%", day);
    }

    void execute(Player p, Player t) {
        if (!bearer(p)) { AetherPlugin.msg(p, "Only the bearer can do that."); return; }
        if (t == null || !t.isOnline() || t == p || plugin.listed("holder", t.getUniqueId())) {
            AetherPlugin.msg(p, "You cannot execute them.");
            return;
        }
        if (!extras.ready(p, "execution")) return;
        extras.cooldown(p, "execution");
        t.showTitle(Title.title(Component.text("JUDGED", NamedTextColor.DARK_RED),
                Component.text("The Aether has weighed you.", NamedTextColor.GOLD)));
        t.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 9));
        t.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 60, 0));
        t.getWorld().playSound(t.getLocation(), Sound.BLOCK_BELL_USE, 2f, 0.6f);
        new BukkitRunnable() {
            int tick = 0;

            @Override public void run() {
                if (!t.isOnline() || t.isDead()) { cancel(); return; }
                Location at = t.getLocation();
                if (tick < 40) {
                    ring(at.clone().add(0, 0.1, 0), 2.5 - tick * 0.05);
                    for (double y = 0; y < 14; y += 0.7)
                        at.getWorld().spawnParticle(Particle.END_ROD, at.clone().add(0, y, 0), 1, 0.1, 0, 0.1, 0);
                    if (tick % 10 == 0) at.getWorld().playSound(at, Sound.BLOCK_BELL_USE, 1.5f, 0.5f + tick / 40f);
                    tick += 2;
                    return;
                }
                cancel();
                executed.put(t.getUniqueId(), place());
                at.getWorld().strikeLightningEffect(at);
                at.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, at, 1);
                at.getWorld().spawnParticle(Particle.DUST, at.clone().add(0, 1, 0), 150, 1, 1, 1, 0, GOLD);
                at.getWorld().playSound(at, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 2f, 0.8f);
                t.setHealth(0);
                plugin.getServer().getScheduler().runTaskLater(plugin, () -> executed.remove(t.getUniqueId()), 10L);
            }
        }.runTaskTimer(plugin, 0L, 2L);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        String place = executed.remove(e.getPlayer().getUniqueId());
        if (place == null) return;
        e.deathMessage(null);
        Bukkit.broadcast(Component.text(e.getPlayer().getName(), NamedTextColor.RED)
                .append(Component.text(" was Executed on ", NamedTextColor.GOLD))
                .append(Component.text(place + ".", NamedTextColor.YELLOW)));
    }
}
