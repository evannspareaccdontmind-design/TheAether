package aether;

import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

/** Attacks, quests, vanish, whisper, totem, sigil, kill messages and the price of borrowed power. */
final class Extras implements Listener {
    private record Hit(UUID killer, String attack, long at) {}

    private final AetherPlugin plugin;
    private final Relics relics;
    private final NamespacedKey trimKey;
    private final Map<String, Long> cooldowns = new HashMap<>();
    private final Map<UUID, Hit> hits = new HashMap<>();
    private final Set<UUID> vanished = new HashSet<>();
    private final Set<UUID> whispering = new HashSet<>();

    Extras(AetherPlugin plugin, Relics relics) {
        this.plugin = plugin;
        this.relics = relics;
        trimKey = new NamespacedKey(plugin, "old_trim");
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    private boolean bearer(Player p) {
        return plugin.listed("holder", p.getUniqueId()) && relics.hasAether(p) && !relics.cursed(p);
    }

    private double num(String path) { return plugin.getConfig().getDouble(path); }

    void menu(Player p, int slot) {
        if (!bearer(p)) return;
        if (slot == 9) stormwrath(p);
        if (slot == 10) skyscream(p);
        if (slot == 11) { if (whispering.contains(p.getUniqueId())) unwhisper(p); else whisper(p); }
        if (slot == 12) vanish(p, !vanished.contains(p.getUniqueId()));
    }

    // ---------- attacks ----------
    private boolean ready(Player p, String attack) {
        long left = cooldowns.getOrDefault(p.getUniqueId() + attack, 0L) - System.currentTimeMillis();
        if (left <= 0) return true;
        AetherPlugin.msg(p, "Ready in " + (left / 1000 + 1) + "s.");
        return false;
    }

    private void cooldown(Player p, String attack) {
        cooldowns.put(p.getUniqueId() + attack, System.currentTimeMillis() + (long) (num(attack + ".cooldown-seconds") * 1000));
    }

    private boolean valid(Player p, Entity e) {
        if (e == p || e instanceof ArmorStand || !(e instanceof LivingEntity t) || t.isDead()) return false;
        if (t instanceof Tameable pet && pet.isTamed()) return false;
        if (!(t instanceof Player other)) return true;
        if (!plugin.getConfig().getBoolean("damage-players")) return false;
        return !plugin.getConfig().getBoolean("protect-whitelisted")
                || plugin.rank(other.getUniqueId()) == 0;
    }

    private void stormwrath(Player p) {
        if (!ready(p, "lightning")) return;
        if (!(p.getTargetEntity((int) num("lightning.range")) instanceof LivingEntity t) || !valid(p, t)) {
            AetherPlugin.msg(p, "No target.");
            return;
        }
        cooldown(p, "lightning");
        progress(p, "LIGHTNING");
        long interval = (long) num("lightning.interval-ticks");
        for (int i = 0; i < (int) num("lightning.bolts"); i++) {
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline() || !valid(p, t)) return;
                t.getWorld().strikeLightningEffect(t.getLocation());
                double r = num("lightning.around-radius");
                ThreadLocalRandom random = ThreadLocalRandom.current();
                for (int n = 0; n < (int) num("lightning.around-bolts"); n++)
                    t.getWorld().strikeLightningEffect(t.getLocation().add(random.nextDouble(-r, r + 0.1), 0, random.nextDouble(-r, r + 0.1)));
                hits.put(t.getUniqueId(), new Hit(p.getUniqueId(), "Stormwrath of the Heavens", System.currentTimeMillis()));
                t.setNoDamageTicks(0);
                t.damage(num("lightning.damage-per-bolt"), p);
            }, i * interval);
        }
    }

    private void skyscream(Player p) {
        if (!ready(p, "sonic")) return;
        cooldown(p, "sonic");
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_WARDEN_SONIC_CHARGE, 2f, 1.2f);
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline() || p.isDead()) return;
            Location at = p.getEyeLocation();
            Vector dir = at.getDirection();
            p.getWorld().playSound(at, Sound.ENTITY_WARDEN_SONIC_BOOM, 2f, 1.2f);
            Set<Entity> done = new HashSet<>();
            boolean landed = false;
            for (int d = 1; d <= (int) num("sonic.range"); d++) {
                Location point = at.clone().add(dir.clone().multiply(d));
                if (point.getBlock().getType().isOccluding()) break;
                point.getWorld().spawnParticle(Particle.SONIC_BOOM, point, 1);
                for (Entity e : point.getWorld().getNearbyEntities(point, 1, 1, 1)) {
                    if (!valid(p, e) || !done.add(e)) continue;
                    LivingEntity t = (LivingEntity) e;
                    hits.put(t.getUniqueId(), new Hit(p.getUniqueId(), "Skyscream", System.currentTimeMillis()));
                    double before = t.getHealth() + t.getAbsorptionAmount();
                    t.damage(num("sonic.damage"), DamageSource.builder(DamageType.SONIC_BOOM)
                            .withCausingEntity(p).withDirectEntity(p).build());
                    if (t.getHealth() + t.getAbsorptionAmount() < before) {
                        t.setVelocity(dir.clone().multiply(num("sonic.knockback")).setY(0.4));
                        landed = true;
                    }
                }
            }
            if (landed) progress(p, "SCREAM");
        }, (long) num("sonic.charge-ticks"));
    }

    // ---------- vanish ----------
    private void vanish(Player p, boolean on) {
        if (on) vanished.add(p.getUniqueId()); else vanished.remove(p.getUniqueId());
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other == p) continue;
            boolean owner = plugin.listed("holder", other.getUniqueId());
            if (on && (!owner || plugin.getConfig().getBoolean("vanish-hide-from-owners"))) other.hidePlayer(plugin, p);
            else other.showPlayer(plugin, p);
        }
        AetherPlugin.msg(p, on ? "You fade into the Aether." : "You return.");
    }

    @EventHandler public void onJoin(PlayerJoinEvent e) {
        for (UUID id : vanished) {
            Player hidden = Bukkit.getPlayer(id);
            if (hidden != null && (!plugin.listed("holder", e.getPlayer().getUniqueId())
                    || plugin.getConfig().getBoolean("vanish-hide-from-owners"))) e.getPlayer().hidePlayer(plugin, hidden);
        }
    }

    // ---------- whisper (armor trims) ----------
    private void whisper(Player p) {
        whispering.add(p.getUniqueId());
        ItemStack[] armor = p.getInventory().getArmorContents();
        for (ItemStack item : armor) {
            if (item == null || !(item.getItemMeta() instanceof ArmorMeta meta)) continue;
            ArmorTrim old = meta.getTrim();
            meta.getPersistentDataContainer().set(trimKey, PersistentDataType.STRING,
                    old == null ? "none" : old.getMaterial().getKey() + "," + old.getPattern().getKey());
            meta.setTrim(new ArmorTrim(TrimMaterial.GOLD, TrimPattern.TIDE));
            item.setItemMeta(meta);
        }
        p.getInventory().setArmorContents(armor);
        p.showTitle(Title.title(Component.text("ASCENDED", NamedTextColor.GOLD),
                Component.text("The Aether whispers through you.", NamedTextColor.YELLOW)));
    }

    private void restoreTrim(ItemStack item) {
        if (item == null || !(item.getItemMeta() instanceof ArmorMeta meta)) return;
        String old = meta.getPersistentDataContainer().get(trimKey, PersistentDataType.STRING);
        if (old == null) return;
        ArmorTrim trim = null;
        String[] parts = old.split(",");
        if (parts.length == 2) {
            TrimMaterial material = RegistryAccess.registryAccess().getRegistry(RegistryKey.TRIM_MATERIAL).get(NamespacedKey.fromString(parts[0]));
            TrimPattern pattern = RegistryAccess.registryAccess().getRegistry(RegistryKey.TRIM_PATTERN).get(NamespacedKey.fromString(parts[1]));
            if (material != null && pattern != null) trim = new ArmorTrim(material, pattern);
        }
        meta.setTrim(trim);
        meta.getPersistentDataContainer().remove(trimKey);
        item.setItemMeta(meta);
    }

    private void unwhisper(Player p) {
        whispering.remove(p.getUniqueId());
        ItemStack[] all = p.getInventory().getContents();
        for (ItemStack item : all) restoreTrim(item);
        p.getInventory().setContents(all);
        AetherPlugin.msg(p, "The whisper fades.");
    }

    boolean hidden(Player p) { return vanished.contains(p.getUniqueId()); }

    void reset(Player p) {
        if (vanished.contains(p.getUniqueId())) vanish(p, false);
        if (whispering.contains(p.getUniqueId())) unwhisper(p);
    }

    @EventHandler public void onQuit(PlayerQuitEvent e) { reset(e.getPlayer()); }

    // ---------- sigil ----------
    void sigil(Player p) {
        ItemStack item = new ItemStack(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Skybound Sigil", NamedTextColor.GOLD));
        meta.lore(List.of(Component.text("An eternal mark of allegiance.", NamedTextColor.GRAY),
                Component.text("You were not chosen to inherit its power.", NamedTextColor.GRAY),
                Component.text("You were chosen to serve it.", NamedTextColor.GRAY),
                Component.text("The Aether claims you.", NamedTextColor.YELLOW)));
        item.setItemMeta(meta);
        p.getInventory().addItem(item);
    }

    // ---------- totem, kill messages ----------
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onFatal(EntityDamageEvent e) {
        if (e.isCancelled() || !(e.getEntity() instanceof Player p) || !bearer(p)) return;
        if (e.getCause() == EntityDamageEvent.DamageCause.VOID || e.getCause() == EntityDamageEvent.DamageCause.KILL) return;
        if (e.getFinalDamage() < p.getHealth()) return;
        String key = p.getUniqueId() + "totem";
        if (cooldowns.getOrDefault(key, 0L) > System.currentTimeMillis()) return;
        cooldowns.put(key, System.currentTimeMillis() + (long) (num("totem-cooldown-seconds") * 1000));
        e.setCancelled(true);
        p.setHealth(Math.min(8, p.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue()));
        p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 200, 1));
        p.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 100, 1));
        p.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, p.getLocation().add(0, 1, 0), 150, 0.5, 1, 0.5, 0.3);
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_TOTEM_USE, 1f, 1f);
    }

    @EventHandler public void onDeath(PlayerDeathEvent e) {
        Player dead = e.getPlayer();
        whispering.remove(dead.getUniqueId());
        for (ItemStack item : e.getDrops()) restoreTrim(item);
        for (ItemStack item : e.getItemsToKeep()) restoreTrim(item);
        if ("SURVIVE".equals(relics.data.getString("quest." + dead.getUniqueId() + ".type"))) finish(dead, false);
        Hit hit = hits.remove(dead.getUniqueId());
        Player killer = dead.getKiller();
        if (hit != null && System.currentTimeMillis() - hit.at < num("kill-window-seconds") * 1000) {
            Player by = Bukkit.getPlayer(hit.killer);
            if (by != null) e.deathMessage(Component.text(dead.getName() + " was undone by " + by.getName() + "'s " + hit.attack, NamedTextColor.GOLD));
        }
        if (killer != null && dead.getName().equals(relics.data.getString("quest." + killer.getUniqueId() + ".target")))
            progress(killer, "KILL_PLAYER");
    }

    @EventHandler public void onKill(EntityDeathEvent e) {
        Player killer = e.getEntity().getKiller();
        if (killer != null && e.getEntity() instanceof Enemy) progress(killer, "KILL_MOBS");
    }

    // ---------- quests ----------
    private void progress(Player p, String type) {
        String q = "quest." + p.getUniqueId();
        if (!bearer(p) || !type.equals(relics.data.getString(q + ".type"))) return;
        int done = relics.data.getInt(q + ".progress") + 1;
        relics.data.set(q + ".progress", done);
        relics.save();
        if (done >= relics.data.getInt(q + ".goal")) finish(p, true);
    }

    private void finish(Player p, boolean won) {
        String q = "quest." + p.getUniqueId();
        long min = (long) num("quest.min-interval-minutes"), max = (long) num("quest.max-interval-minutes");
        relics.data.set(q + ".type", null);
        relics.data.set(q + ".target", null);
        relics.data.set(q + ".next", System.currentTimeMillis() + ThreadLocalRandom.current().nextLong(min, max + 1) * 60000);
        if (won) relics.data.set("favor." + p.getUniqueId(), relics.data.getInt("favor." + p.getUniqueId()) + 1);
        relics.save();
        AetherPlugin.msg(p, won ? "Quest complete. Favor: " + relics.data.getInt("favor." + p.getUniqueId()) : "You failed the Aether's quest.");
    }

    private void quest(Player p, long now) {
        String q = "quest." + p.getUniqueId();
        String type = relics.data.getString(q + ".type");
        if (type != null) {
            if (now < relics.data.getLong(q + ".until")) return;
            finish(p, type.equals("SURVIVE"));
            return;
        }
        if (now < relics.data.getLong(q + ".next")) return;
        List<String> types = new ArrayList<>(List.of("KILL_MOBS", "LIGHTNING", "SCREAM", "SURVIVE"));
        List<Player> targets = new ArrayList<>(Bukkit.getOnlinePlayers());
        targets.removeIf(o -> plugin.rank(o.getUniqueId()) > 0);
        if (!targets.isEmpty()) types.add("KILL_PLAYER");
        type = types.get(ThreadLocalRandom.current().nextInt(types.size()));
        int goal = 1;
        long minutes = (long) num("quest.time-limit-minutes");
        String text;
        switch (type) {
            case "KILL_MOBS" -> { goal = (int) num("quest.kill-count"); text = "Slay " + goal + " hostile mobs."; }
            case "LIGHTNING" -> { goal = (int) num("quest.lightning-count"); text = "Use Stormwrath " + goal + " times."; }
            case "SCREAM" -> { goal = (int) num("quest.voidscream-count"); text = "Land Skyscream " + goal + " times."; }
            case "SURVIVE" -> { minutes = (long) num("quest.survive-minutes"); text = "Survive for " + minutes + " minutes."; }
            default -> {
                String name = targets.get(ThreadLocalRandom.current().nextInt(targets.size())).getName();
                relics.data.set(q + ".target", name);
                text = "Slay " + name + ".";
            }
        }
        relics.data.set(q + ".type", type);
        relics.data.set(q + ".goal", goal);
        relics.data.set(q + ".progress", 0);
        relics.data.set(q + ".until", now + minutes * 60000);
        relics.save();
        AetherPlugin.msg(p, "The Aether gives you a quest: " + text);
    }

    // ---------- borrowed power ----------
    void command(CommandSender s, String[] args) {
        if (!s.hasPermission("aether.admin") && !(s instanceof Player p && bearer(p))) {
            AetherPlugin.msg(s, "Only the bearer can do that.");
            return;
        }
        Player to = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : null;
        if (to == null) { AetherPlugin.msg(s, "/aether grant <player> <minutes> or /aether revoke <player>"); return; }
        if (args[0].equalsIgnoreCase("revoke")) {
            relics.data.set("grant." + to.getUniqueId(), null);
            relics.save();
            AetherPlugin.msg(to, "The Aether has withdrawn its favor.");
            return;
        }
        int minutes;
        try { minutes = Integer.parseInt(args[2]); }
        catch (RuntimeException e) { AetherPlugin.msg(s, "Give a number of minutes."); return; }
        if (minutes < 1) return;
        relics.data.set("grant." + to.getUniqueId(), System.currentTimeMillis() + minutes * 60000L);
        relics.save();
        AetherPlugin.msg(to, "The Aether lends you its power for " + minutes + " minutes.");
        AetherPlugin.msg(to, "When the time runs out it demands " + (int) num("price.points") + " points of gear.");
    }

    private int value(ItemStack item) {
        if (item == null || item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().getKeys()
                .stream().anyMatch(k -> k.getKey().equals("aether") || k.getKey().equals("skyrender"))) return 0;
        String n = item.getType().name();
        String key = n.equals("ENCHANTED_GOLDEN_APPLE") ? "enchanted-golden-apple" : n.equals("MACE") ? "mace"
                : n.equals("ELYTRA") ? "elytra" : n.endsWith("_SPEAR") ? "spear" : n.endsWith("_SWORD") ? "sword"
                : n.endsWith("_AXE") ? "axe" : n.endsWith("_PICKAXE") ? "pickaxe"
                : n.matches("NETHERITE_(HELMET|CHESTPLATE|LEGGINGS|BOOTS)") ? "netherite-armor" : null;
        return key == null ? 0 : (int) num("price.values." + key);
    }

    private void collect(Player p) {
        int owed = (int) num("price.points"), paid = 0;
        List<String> taken = new ArrayList<>();
        ItemStack[] all = p.getInventory().getContents();
        for (ItemStack item : all) {
            int worth = value(item);
            while (worth > 0 && paid < owed && item.getAmount() > 0) {
                taken.add(item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' '));
                item.setAmount(item.getAmount() - 1);
                paid += worth;
            }
        }
        p.getInventory().setContents(all);
        p.showTitle(Title.title(Component.text("YOUR TIME IS UP", NamedTextColor.RED),
                Component.text("The Aether demands its price.", NamedTextColor.GOLD)));
        AetherPlugin.msg(p, "Taken: " + (taken.isEmpty() ? "nothing" : String.join(", ", taken)));
        if (paid >= owed) return;
        AetherPlugin.msg(p, "You could not pay the price.");
        p.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, (int) num("curse.wither-seconds") * 20, 1));
    }

    private void tick() {
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            if (bearer(p)) quest(p, now);
            else if (vanished.contains(id) || whispering.contains(id)) reset(p);
            long grant = relics.data.getLong("grant." + id);
            if (grant == 0 || p.isDead()) continue;
            if (grant <= now) {
                relics.data.set("grant." + id, null);
                relics.save();
                collect(p);
                continue;
            }
            p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 60, 1, true, false));
            p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 60, 1, true, false));
            p.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 60, 0, true, false));
        }
    }
}
