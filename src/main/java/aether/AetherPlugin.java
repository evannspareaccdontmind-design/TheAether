package aether;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.*;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

public class AetherPlugin extends JavaPlugin implements Listener {
    private static final Particle.DustOptions GOLD = new Particle.DustOptions(Color.fromRGB(255, 200, 40), 1.5f);
    private static final Particle.DustOptions WHITE = new Particle.DustOptions(Color.WHITE, 1.3f);

    final Map<String, Long> cooldowns = new HashMap<>();
    private final Map<UUID, Long> flying = new HashMap<>();
    private final Map<UUID, Long> overload = new HashMap<>();
    private final Map<UUID, Shield> shields = new HashMap<>();
    private final Map<UUID, Gate> gates = new HashMap<>();
    private final Set<UUID> charging = new HashSet<>();

    private Relics relics;
    Extras extras;
    Ui ui;
    Trims trims;
    Powers powers;

    private static final class Shield { double left; long end; Shield(double l, long e) { left = l; end = e; } }
    private record Gate(Location at, UUID target, long end) {}

    private static final class Menu implements InventoryHolder {
        final boolean players;
        final Map<Integer, UUID> targets = new HashMap<>();
        Inventory inv;
        Menu(boolean players) { this.players = players; }
        @Override public Inventory getInventory() { return inv; }
    }

    @Override public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, 2L, 2L);
        relics = new Relics(this);
        getServer().getPluginManager().registerEvents(relics, this);
        extras = new Extras(this, relics);
        getServer().getPluginManager().registerEvents(extras, this);
        trims = new Trims(this);
        getServer().getPluginManager().registerEvents(trims, this);
        powers = new Powers(this, relics, extras);
        getServer().getPluginManager().registerEvents(powers, this);
        ui = new Ui(this, relics);
        getServer().getPluginManager().registerEvents(ui, this);
        getCommand("aether").setExecutor(ui);
        getCommand("aether").setTabCompleter(ui);
    }

    @Override public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            end(p);
            if (extras != null) extras.reset(p);
            if (ui != null) ui.clearHearts(p);
        }
    }

    // ---------- access ----------
    boolean listed(String rank, UUID id) {
        return getConfig().getStringList("whitelist." + rank).stream().anyMatch(s -> s.equalsIgnoreCase(id.toString()));
    }

    static final String[] RANKS = {"", "Servant of the Aether", "Aetherling", "Aetherborn", "Aether Sentinel",
            "Aether Ascendant", "Aether Archon", "Aether Theos", "Aether Eon", "Holder of the Aether"};
    private static final int[] RANK_COLORS = {0xFFFFFF, 0xAAB4C8, 0x87CEFA, 0x55AAFF, 0x55DDAA,
            0xBB99FF, 0xFFCC66, 0xEEEE88, 0xFF99EE, 0xFFAA33};

    /** 0 = none, 1-7 given by the bearer, 8 = second whitelist, 9 = holder whitelist. */
    int rank(UUID id) {
        if (listed("holder", id)) return 9;
        if (listed("second", id)) return 8;
        return relics == null ? 0 : relics.data.getInt("rank." + id);
    }

    boolean bound(UUID id) { int r = rank(id); return r >= 1 && r <= 8; }

    static Component rankName(int rank) {
        return Component.text(RANKS[rank], net.kyori.adventure.text.format.TextColor.color(RANK_COLORS[rank]));
    }

    boolean can(Player p, Ability a) {
        if (listed("holder", p.getUniqueId())) return relics.hasAether(p) && !relics.cursed(p);
        return listed("second", p.getUniqueId()) && getConfig().getStringList("second-rank-abilities")
                .stream().anyMatch(s -> s.equalsIgnoreCase(a.name()));
    }

    private double num(Ability a, String key) { return getConfig().getDouble("abilities." + a.name() + "." + key); }
    private long endsAt(Ability a) { return System.currentTimeMillis() + (long) (num(a, "duration") * 1000); }
    private double boost(Player p) {
        return overload.containsKey(p.getUniqueId()) ? getConfig().getDouble("overload-multiplier", 1.5) : 1;
    }

    static void msg(CommandSender s, String text) { s.sendMessage(Component.text(text, NamedTextColor.GOLD)); }

    // ---------- command ----------
    @Override public boolean onCommand(CommandSender s, Command c, String label, String[] args) {
        if (args.length > 0 && (args[0].equalsIgnoreCase("grant") || args[0].equalsIgnoreCase("revoke"))) {
            extras.command(s, args);
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("item")) {
            if (!(s instanceof Player p) || !listed("holder", p.getUniqueId())) msg(s, "Only the bearer can claim the Aether.");
            else if (relics.hasAether(p)) msg(p, "You already carry the Aether.");
            else relics.give(p, p, false);
            return true;
        }
        if (args.length > 0) { admin(s, args); return true; }
        if (!(s instanceof Player p)) return true;
        if (Arrays.stream(Ability.values()).noneMatch(a -> can(p, a))) {
            int r = rank(p.getUniqueId());
            if (r == 0) msg(p, "The Aether does not answer you.");
            else if (r == 9) msg(p, "Claim your item with /aether item.");
            else p.sendMessage(Component.text("Your rank: ").append(rankName(r)));
            return true;
        }
        Menu menu = new Menu(false);
        menu.inv = Bukkit.createInventory(menu, 18, Component.text("The Aether"));
        if (listed("holder", p.getUniqueId())) menu.inv.setItem(13, item(Material.GOLD_INGOT, "Bind the second rank"));
        if (listed("holder", p.getUniqueId())) {
            menu.inv.setItem(9, item(Material.LIGHTNING_ROD, "Stormwrath of the Heavens"));
            menu.inv.setItem(10, item(Material.ECHO_SHARD, "Divine Force"));
            menu.inv.setItem(11, item(Material.GOLD_NUGGET, "Aether Whisper (on/off)"));
            menu.inv.setItem(12, item(Material.GLASS, "Vanish (on/off)"));
        }
        for (Ability a : Ability.values()) if (can(p, a)) menu.inv.setItem(a.ordinal(), item(a.icon, a.title));
        p.openInventory(menu.inv);
        return true;
    }

    private void admin(CommandSender s, String[] args) {
        if (!s.hasPermission("aether.admin")) { msg(s, "No permission."); return; }
        if (args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            for (Player online : Bukkit.getOnlinePlayers()) if (rank(online.getUniqueId()) < 9) end(online);
            msg(s, "Reloaded. Holders: " + getConfig().getStringList("whitelist.holder").size()
                    + ", second rank: " + getConfig().getStringList("whitelist.second").size()
                    + ", Skyrender: " + getConfig().getStringList("whitelist.weapon").size());
            return;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        if (action.equals("give") || action.equals("weapon")) {
            Player to = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : null;
            if (to == null) msg(s, "Name an online player.");
            else relics.give(s, to, action.equals("weapon"));
            return;
        }
        String rank = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        if (!rank.equals("holder") && !rank.equals("second") && !rank.equals("weapon")) {
            msg(s, "/aether add|remove <holder|second> <online name|uuid>, /aether list <holder|second>, /aether reload");
            return;
        }
        List<String> list = new ArrayList<>(getConfig().getStringList("whitelist." + rank));
        if (action.equals("list")) { msg(s, rank + ": " + list); return; }
        if (getConfig().getBoolean("hard-whitelist") && (action.equals("add") || action.equals("remove"))) {
            msg(s, "Hard whitelist is on. Edit whitelist." + rank + " in config.yml, then use /aether reload.");
            return;
        }
        if (args.length < 3 || !(action.equals("add") || action.equals("remove"))) { msg(s, "Use add or remove with a name or UUID."); return; }
        Player online = Bukkit.getPlayerExact(args[2]);
        UUID id;
        try { id = online != null ? online.getUniqueId() : UUID.fromString(args[2]); }
        catch (IllegalArgumentException e) { msg(s, "Player is offline: use their UUID."); return; }
        list.removeIf(x -> x.equalsIgnoreCase(id.toString()));
        if (action.equals("add")) list.add(id.toString());
        getConfig().set("whitelist." + rank, list);
        saveConfig();
        Player changed = Bukkit.getPlayer(id);
        if (action.equals("remove") && changed != null) { end(changed); changed.closeInventory(); }
        msg(s, "Updated " + rank + " whitelist.");
    }

    void setListed(String rank, UUID id, boolean on) {
        List<String> list = new ArrayList<>(getConfig().getStringList("whitelist." + rank));
        list.removeIf(x -> x.equalsIgnoreCase(id.toString()));
        if (on) list.add(id.toString());
        getConfig().set("whitelist." + rank, list);
        saveConfig();
        Player changed = Bukkit.getPlayer(id);
        if (!on && changed != null) { end(changed); changed.closeInventory(); }
    }

    static ItemStack item(Material m, String name) {
        ItemStack stack = new ItemStack(m);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.GOLD));
        stack.setItemMeta(meta);
        return stack;
    }

    // ---------- menus ----------
    @EventHandler public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    @EventHandler public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || e.getClickedInventory() != e.getInventory()) return;
        int slot = e.getSlot();
        getServer().getScheduler().runTask(this, () -> {
            p.closeInventory();
            if (menu.players) {
                UUID target = menu.targets.get(slot);
                if (target != null) openGate(p, Bukkit.getPlayer(target));
            } else if (slot == 13 && listed("holder", p.getUniqueId()) && relics.hasAether(p)) {
                relics.openServants(p);
            } else if (slot >= 9 && slot <= 12) {
                extras.menu(p, slot);
            } else if (slot >= 0 && slot < Ability.values().length) {
                use(p, Ability.values()[slot]);
            }
        });
    }

    private boolean ready(Player p, Ability a) {
        if (!can(p, a) || p.isDead() || p.getGameMode() == GameMode.SPECTATOR) return false;
        long left = cooldowns.getOrDefault(p.getUniqueId() + a.name(), 0L) - System.currentTimeMillis();
        if (left > 0) { msg(p, a.title + " is ready in " + (left / 1000 + 1) + "s."); return false; }
        return true;
    }

    double cooldownSeconds(String path) {
        double all = getConfig().getDouble("global-cooldown");
        return all > 0 ? all : getConfig().getDouble(path);
    }

    private void cooldown(Player p, Ability a) {
        cooldowns.put(p.getUniqueId() + a.name(), System.currentTimeMillis() + (long) (cooldownSeconds("abilities." + a.name() + ".cooldown") * 1000));
    }

    void use(Player p, Ability a) {
        if (!ready(p, a)) return;
        boolean used = switch (a) {
            case WRATH -> wrath(p);
            case WINGS -> wings(p);
            case RESTORATION -> restore(p);
            case PROTECTION -> {
                shields.put(p.getUniqueId(), new Shield(num(a, "shield") * boost(p), endsAt(a)));
                sound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE);
                yield true;
            }
            case NOVA -> charge(p, a, 20);
            case RIFT -> rift(p);
            case GATEWAY -> { openPlayers(p); yield false; } // cooldown starts when the gate opens
            case OVERLOAD -> {
                overload.put(p.getUniqueId(), endsAt(a));
                sound(p.getLocation(), Sound.ITEM_TOTEM_USE);
                burst(p.getLocation().add(0, 1, 0), 120, 1);
                yield true;
            }
            case DOMINION -> charge(p, a, 60);
        };
        if (used) cooldown(p, a);
    }

    // ---------- abilities ----------
    private boolean wrath(Player p) {
        double range = num(Ability.WRATH, "range");
        RayTraceResult hit = p.getWorld().rayTrace(p.getEyeLocation(), p.getEyeLocation().getDirection(), range,
                FluidCollisionMode.NEVER, true, 0.5, e -> e != p && e instanceof LivingEntity);
        if (hit == null) { msg(p, "Nothing in range."); return false; }
        Location at = hit.getHitPosition().toLocation(p.getWorld());
        at.getWorld().strikeLightningEffect(at); // visual only, never hurts the holder
        for (double y = 0; y < 12; y += 0.3) dust(at.clone().add(0, y, 0), GOLD, 4, 0.15);
        burst(at, 80, 1.5);
        sound(at, Sound.ENTITY_LIGHTNING_BOLT_THUNDER);
        strike(p, at, num(Ability.WRATH, "radius"), num(Ability.WRATH, "damage") * boost(p), 0);
        return true;
    }

    private boolean wings(Player p) {
        if (p.getAllowFlight()) { msg(p, "You can already fly."); return false; }
        p.setAllowFlight(true);
        p.setFlying(true);
        flying.put(p.getUniqueId(), endsAt(Ability.WINGS));
        sound(p.getLocation(), Sound.ITEM_ELYTRA_FLYING);
        return true;
    }

    private boolean restore(Player p) {
        double max = p.getAttribute(Attribute.MAX_HEALTH).getValue();
        p.setHealth(Math.min(max, p.getHealth() + num(Ability.RESTORATION, "heal") * boost(p)));
        for (PotionEffect e : p.getActivePotionEffects())
            if (e.getType().getCategory() == PotionEffectTypeCategory.HARMFUL) p.removePotionEffect(e.getType());
        p.setFireTicks(0);
        for (double y = 0; y < 2.4; y += 0.2) ring(p.getLocation().add(0, y, 0), 1, GOLD);
        sound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME);
        return true;
    }

    private boolean charge(Player p, Ability a, int ticks) {
        if (!charging.add(p.getUniqueId())) { msg(p, "Already charging."); return false; }
        sound(p.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT);
        getServer().getScheduler().runTaskLater(this, () -> {
            if (!charging.remove(p.getUniqueId()) || !p.isOnline() || p.isDead()) return;
            double radius = num(a, "radius");
            Location at = p.getLocation().add(0, 1, 0);
            for (double r = 1; r <= radius; r += 1.5) ring(at, r, r % 3 < 1.5 ? GOLD : WHITE);
            at.getWorld().spawnParticle(Particle.EXPLOSION_EMITTER, at, a == Ability.DOMINION ? 4 : 1);
            burst(at, a == Ability.DOMINION ? 500 : 150, radius / 3);
            sound(at, Sound.ENTITY_GENERIC_EXPLODE);
            double power = a == Ability.NOVA ? boost(p) : 1; // Overload does not boost Dominion
            strike(p, p.getLocation(), radius, num(a, "damage") * power, a == Ability.DOMINION ? 1.8 : 1.1 * power);
        }, ticks);
        return true;
    }

    private void strike(Player p, Location at, double radius, double damage, double knock) {
        for (LivingEntity t : at.getNearbyLivingEntities(radius)) {
            if (t == p || t instanceof ArmorStand) continue;
            if (t instanceof Tameable pet && pet.isTamed()) continue;
            if (t instanceof Player other) {
                if (!getConfig().getBoolean("damage-players")) continue;
                if (getConfig().getBoolean("protect-whitelisted")
                        && rank(other.getUniqueId()) > 0) continue;
            } else if (!(t instanceof Enemy)) continue;
            double before = t.getHealth() + t.getAbsorptionAmount();
            t.damage(damage, p);
            // only push if the hit landed, so protected areas are respected
            if (knock > 0 && t.getHealth() + t.getAbsorptionAmount() < before) {
                Vector v = t.getLocation().toVector().subtract(at.toVector()).setY(0);
                if (v.lengthSquared() < 0.01) v = new Vector(1, 0, 0);
                t.setVelocity(v.normalize().multiply(knock).setY(0.5));
            }
        }
    }

    static boolean safe(Location l) {
        Block feet = l.getBlock(), head = feet.getRelative(0, 1, 0), floor = feet.getRelative(0, -1, 0);
        for (Block b : new Block[] {feet, head})
            if (!b.isPassable() || b.isLiquid() || b.getType().name().matches(".*(FIRE|POWDER_SNOW|PORTAL).*")) return false;
        return floor.getType().isSolid() && !floor.getType().name().matches(".*(MAGMA|CAMPFIRE|CACTUS).*")
                && l.getWorld().getWorldBorder().isInside(l);
    }

    private boolean rift(Player p) {
        double range = num(Ability.RIFT, "range");
        Vector dir = p.getEyeLocation().getDirection();
        RayTraceResult wall = p.getWorld().rayTraceBlocks(p.getEyeLocation(), dir, range, FluidCollisionMode.NEVER, true);
        if (wall != null) range = wall.getHitPosition().distance(p.getEyeLocation().toVector()) - 0.5;
        for (double d = range; d >= 2; d -= 0.5) {
            Location to = p.getLocation().add(dir.clone().multiply(d));
            to.setY(Math.floor(to.getY()));
            if (!safe(to)) continue;
            Location from = p.getLocation();
            if (!p.teleport(to)) return false;
            for (Location l : new Location[] {from, to}) burst(l.clone().add(0, 1, 0), 80, 0.6);
            sound(to, Sound.ENTITY_ENDERMAN_TELEPORT);
            return true;
        }
        msg(p, "No safe destination that way.");
        return false;
    }

    private void openPlayers(Player p) {
        Menu menu = new Menu(true);
        menu.inv = Bukkit.createInventory(menu, 54, Component.text("Choose a player"));
        int slot = 0;
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other == p || !p.canSee(other) || slot >= 54) continue;
            ItemStack head = item(Material.PLAYER_HEAD, other.getName());
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(other);
            head.setItemMeta(meta);
            menu.targets.put(slot, other.getUniqueId());
            menu.inv.setItem(slot++, head);
        }
        p.openInventory(menu.inv);
    }

    private void openGate(Player p, Player target) {
        if (target == null || !ready(p, Ability.GATEWAY)) return;
        Vector dir = p.getLocation().getDirection().setY(0);
        if (dir.lengthSquared() < 0.01) { msg(p, "Look ahead, not straight up or down."); return; }
        Location at = p.getLocation().add(dir.normalize().multiply(3));
        if (!safe(at)) { msg(p, "No room for a gateway there."); return; }
        gates.put(p.getUniqueId(), new Gate(at, target.getUniqueId(), endsAt(Ability.GATEWAY)));
        for (Player v : new Player[] {p, target}) v.playSound(v == p ? at : v.getLocation(), Sound.BLOCK_PORTAL_TRIGGER, 0.6f, 1.4f);
        msg(target, p.getName() + " has opened a Heavenly Gateway to you.");
        cooldown(p, Ability.GATEWAY);
    }

    // ---------- ticking ----------
    private void tick() {
        long now = System.currentTimeMillis();
        overload.values().removeIf(end -> end <= now);
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            Location body = p.getLocation().add(0, 1, 0);
            if (overload.containsKey(id)) dust(body, GOLD, 15, 0.6);
            Long fly = flying.get(id);
            if (fly != null) {
                if (fly <= now) land(p); else drawWings(p);
            }
            Shield shield = shields.get(id);
            if (shield != null) {
                if (shield.end <= now) breakShield(p); else ring(body, 1.1, GOLD);
            }
            Gate gate = gates.get(id);
            if (gate == null) continue;
            Player target = Bukkit.getPlayer(gate.target);
            if (gate.end <= now || target == null) { gates.remove(id); continue; }
            drawGate(p, gate.at);
            drawGate(target, gate.at);
            if (p.getWorld() == gate.at.getWorld() && p.getLocation().distanceSquared(gate.at) < 1.2) {
                gates.remove(id);
                if (p.teleport(target.getLocation())) sound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT);
            }
        }
    }

    private void drawWings(Player p) {
        Location l = p.getLocation();
        double yaw = Math.toRadians(l.getYaw());
        Vector side = new Vector(Math.cos(yaw), 0, Math.sin(yaw));
        Vector back = new Vector(Math.sin(yaw), 0, -Math.cos(yaw)).multiply(0.35);
        for (double x = 0.2; x <= 1.8; x += 0.2)
            for (int s : new int[] {-1, 1})
                dust(l.clone().add(back).add(side.clone().multiply(x * s)).add(0, 1.2 + Math.sin(x * 1.8) * 0.6, 0), GOLD, 1, 0);
        l.getWorld().spawnParticle(Particle.END_ROD, l, 1, 0.4, 0.2, 0.4, 0.02);
    }

    private static void drawGate(Player viewer, Location at) {
        if (viewer.getWorld() != at.getWorld()) return;
        for (int i = 0; i < 24; i++) {
            double a = Math.PI * 2 * i / 24;
            // circle faces whoever is looking
            Vector side = viewer.getLocation().toVector().subtract(at.toVector()).setY(0);
            side = side.lengthSquared() < 0.01 ? new Vector(1, 0, 0) : new Vector(-side.getZ(), 0, side.getX()).normalize();
            Location point = at.clone().add(side.multiply(Math.cos(a) * 1.1)).add(0, 1.3 + Math.sin(a) * 1.3, 0);
            viewer.spawnParticle(Particle.DUST, point, 1, GOLD);
        }
        viewer.spawnParticle(Particle.END_ROD, at.clone().add(0, 1.3, 0), 4, 0.3, 0.6, 0.3, 0.01);
    }

    private static void dust(Location l, Particle.DustOptions d, int count, double spread) {
        l.getWorld().spawnParticle(Particle.DUST, l, count, spread, spread, spread, 0, d);
    }
    private static void ring(Location c, double r, Particle.DustOptions d) {
        for (double a = 0; a < Math.PI * 2; a += 0.35 / Math.max(1, r / 2))
            dust(c.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r), d, 1, 0);
    }
    private static void burst(Location l, int count, double spread) {
        dust(l, GOLD, count, spread);
        dust(l, WHITE, count / 2, spread);
    }
    private static void sound(Location l, Sound s) { l.getWorld().playSound(l, s, 1.5f, 1f); }

    // ---------- cleanup and shield ----------
    private void land(Player p) {
        if (flying.remove(p.getUniqueId()) == null) return;
        if (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE) {
            p.setFlying(false);
            p.setAllowFlight(false);
            p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, (int) (num(Ability.WINGS, "slow-fall") * 20), 0));
        }
    }

    private void breakShield(Player p) {
        if (shields.remove(p.getUniqueId()) == null) return;
        burst(p.getLocation().add(0, 1, 0), 60, 0.8);
        sound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_BREAK);
    }

    void end(Player p) {
        land(p);
        breakShield(p);
        gates.remove(p.getUniqueId());
        overload.remove(p.getUniqueId());
        charging.remove(p.getUniqueId());
    }

    @EventHandler public void onQuit(PlayerQuitEvent e) { end(e.getPlayer()); }
    @EventHandler public void onDeath(PlayerDeathEvent e) { end(e.getPlayer()); }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Shield shield = shields.get(p.getUniqueId());
        if (shield == null || e.getCause() == EntityDamageEvent.DamageCause.VOID
                || e.getCause() == EntityDamageEvent.DamageCause.KILL) return;
        double hit = e.getFinalDamage();
        if (hit <= 0) return;
        if (hit < shield.left) { shield.left -= hit; e.setCancelled(true); return; }
        e.setDamage(e.getDamage() * (hit - shield.left) / hit);
        breakShield(p);
    }
}
