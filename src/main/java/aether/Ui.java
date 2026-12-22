package aether;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/** Menus, commands, action bar, auras and shortcuts. */
final class Ui implements TabExecutor, Listener {
    private static final int[] ABILITY_SLOTS = {11, 12, 13, 14, 15, 21, 22, 23, 31};
    private static final int[] SPECIAL_SLOTS = {38, 39, 41, 42};
    private static final int[] POWER_SLOTS = {28, 29, 30, 32, 33};
    private static final int TRIMS_SLOT = 34;
    private static final String[] POWERS = {"Ascend to a Member", "Summon a Member", "Summon All Members", "Execution", "Aether Blessing"};
    private static final Material[] POWER_ICONS = {Material.ENDER_EYE, Material.RECOVERY_COMPASS, Material.BELL, Material.NETHERITE_AXE, Material.GLOW_BERRIES};
    private static final String[] POWER_HELP = {"Travel to an Aether member.", "Call one member to you.",
            "Call every member to you.", "Pass judgment on someone.", "Heal and shield nearby members."};
    private static final Particle.DustOptions HALO = new Particle.DustOptions(Color.fromRGB(255, 215, 80), 1f);
    private static final String[] SPECIALS = {"Stormwrath of the Heavens", "Divine Force", "Aether Whisper", "Vanish"};
    private static final Material[] SPECIAL_ICONS = {Material.LIGHTNING_ROD, Material.ECHO_SHARD, Material.GOLD_NUGGET, Material.GLASS};
    private static final String[] SPECIAL_HELP = {"A storm of bolts hunts your target.", "A beam of force that ignores armor.",
            "Golden armor trims. Click again to undo.", "Fade from sight. Click again to return."};
    private static final String[] HELP = {"Golden lightning where you aim.", "Temporary flight with golden wings.",
            "Heal and cleanse harmful effects.", "A shield that absorbs damage.", "A shockwave around you.",
            "Short teleport where you look.", "Open a gate to another player.", "Strengthen your other powers.",
            "Your ultimate celestial explosion."};

    private static final class Screen implements InventoryHolder {
        final String page;
        Inventory inv;
        Screen(String page) { this.page = page; }
        @Override public Inventory getInventory() { return inv; }
    }

    private final AetherPlugin plugin;
    private final Relics relics;
    private final Map<UUID, Integer> selected = new HashMap<>(); // 0-8 abilities, 9-12 specials
    private final Set<String> cooling = new HashSet<>();
    private final Set<UUID> noAura = new HashSet<>();
    private final Set<UUID> debugging = new HashSet<>();
    private double spin;

    Ui(AetherPlugin plugin, Relics relics) {
        this.plugin = plugin;
        this.relics = relics;
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::second, 20L, 20L);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::aura, 4L, 4L);
        plugin.getServer().getScheduler().runTaskTimer(plugin, this::hearts, 5L, 5L);
    }

    private boolean bearer(Player p) {
        return plugin.listed("holder", p.getUniqueId()) && relics.hasAether(p) && !relics.cursed(p);
    }

    private boolean hasPowers(Player p) {
        return Arrays.stream(Ability.values()).anyMatch(a -> plugin.can(p, a));
    }

    private long left(Player p, Ability a) {
        return Math.max(0, (plugin.cooldowns.getOrDefault(p.getUniqueId() + a.name(), 0L) - System.currentTimeMillis() + 999) / 1000);
    }

    // ---------- commands ----------
    @Override public boolean onCommand(CommandSender s, Command c, String label, String[] args) {
        String sub = args.length == 0 ? "menu" : args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("help")) { help(s); return true; }
        if (!(s instanceof Player p)) return plugin.onCommand(s, c, label, args);
        switch (sub) {
            case "menu" -> {
                if (hasPowers(p) || plugin.rank(p.getUniqueId()) > 0) open(p, "main");
                else return plugin.onCommand(s, c, label, new String[0]);
            }
            case "trims" -> plugin.trims.open(p);
            case "members" -> members(p);
            case "ability" -> ability(p, args);
            case "tear" -> giveTear(p, args);
            case "debug" -> {
                if (!debugging.remove(p.getUniqueId())) debugging.add(p.getUniqueId());
                AetherPlugin.msg(p, "Debug " + (debugging.contains(p.getUniqueId()) ? "on. Now right-click." : "off.")
                        + " Version " + plugin.getPluginMeta().getVersion());
            }
            case "guide" -> open(p, "guide");
            case "ranks" -> open(p, "ranks");
            case "info" -> {
                int rank = plugin.rank(p.getUniqueId());
                p.sendMessage(Component.text("Rank: ", NamedTextColor.GRAY)
                        .append(rank == 0 ? Component.text("none") : AetherPlugin.rankName(rank)));
                AetherPlugin.msg(p, "Quest favor: " + relics.data.getInt("favor." + p.getUniqueId()));
            }
            case "cooldowns" -> {
                for (Ability a : Ability.values())
                    if (plugin.can(p, a)) AetherPlugin.msg(p, a.title + ": " + (left(p, a) == 0 ? "ready" : left(p, a) + "s"));
                if (!hasPowers(p)) AetherPlugin.msg(p, "You have no abilities.");
            }
            case "use" -> {
                Ability a = args.length > 1 ? find(args[1]) : null;
                if (a == null) AetherPlugin.msg(p, "/aether use <ability>, for example /aether use wrath");
                else cast(p, a);
            }
            case "particles" -> {
                if (!noAura.remove(p.getUniqueId())) noAura.add(p.getUniqueId());
                AetherPlugin.msg(p, "Your aura is now " + (noAura.contains(p.getUniqueId()) ? "off." : "on."));
            }
            default -> { return plugin.onCommand(s, c, label, args); }
        }
        return true;
    }

    @Override public List<String> onTabComplete(CommandSender s, Command c, String label, String[] args) {
        List<String> options = new ArrayList<>();
        String first = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 1) {
            options.addAll(List.of("menu", "guide", "ranks", "help", "info", "cooldowns", "use", "particles", "tear", "item", "grant", "revoke", "ability", "trims", "members"));
            if (s.hasPermission("aether.admin")) options.addAll(List.of("add", "remove", "list", "give", "weapon", "reload"));
        } else if (args.length == 2 && first.equals("use")) {
            for (Ability a : Ability.values()) options.add(a.name().toLowerCase(Locale.ROOT));
        } else if (args.length == 2 && first.equals("ability")) {
            options.addAll(List.of("trims", "ascend", "summon", "summonall", "blessing", "execute"));
        } else if (args.length == 3 && first.equals("ability")) {
            return null;
        } else if (args.length == 2 && List.of("add", "remove", "list").contains(first)) {
            options.addAll(List.of("holder", "second", "weapon"));
        } else if (args.length == 2 && List.of("give", "weapon", "grant", "revoke").contains(first)
                || args.length == 3 && List.of("add", "remove").contains(first)) {
            return null; // null = suggest online player names
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        options.removeIf(o -> !o.startsWith(typed));
        return options;
    }

    private void help(CommandSender s) {
        for (String line : new String[] {"--- The Aether ---", "/aether - open your menu", "/aether guide - what you can do",
                "/aether ranks - the nine ranks", "/aether info - your rank and favor", "/aether cooldowns",
                "/aether use <ability> - cast without the menu", "/aether particles - toggle your aura",
                "/aether item - claim The Aether (bearer)", "/aether members - who is online in the Aether",
                "/aether ability - trims (tier II+), teleports, blessing and execution", "/aether grant <player> <minutes>, /aether revoke <player>",
                "/aether tear <amount> - Ghast Tears that give tier I (bearer)",
                "Right-click The Aether: use selected ability. Sneak + right-click: menu."}) AetherPlugin.msg(s, line);
    }

    private static Ability find(String name) {
        for (Ability a : Ability.values()) if (a.name().equalsIgnoreCase(name)) return a;
        return null;
    }

    private void members(Player p) {
        List<Player> list = new ArrayList<>();
        for (Player o : Bukkit.getOnlinePlayers()) if (plugin.rank(o.getUniqueId()) > 0) list.add(o);
        list.sort((x, y) -> plugin.rank(y.getUniqueId()) - plugin.rank(x.getUniqueId()));
        if (list.isEmpty()) { AetherPlugin.msg(p, "No Aether members are online."); return; }
        for (Player o : list)
            p.sendMessage(Component.text(" - " + o.getName() + ": ", NamedTextColor.GRAY)
                    .append(AetherPlugin.rankName(plugin.rank(o.getUniqueId()))));
    }

    private void ability(Player p, String[] args) {
        String name = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        Player target = args.length > 2 ? Bukkit.getPlayerExact(args[2]) : null;
        switch (name) {
            case "trims" -> plugin.trims.open(p);
            case "ascend" -> { if (target != null) plugin.powers.ascend(p, target); else plugin.powers.picker(p, Powers.Mode.ASCEND); }
            case "summon" -> { if (target != null) plugin.powers.summon(p, target); else plugin.powers.picker(p, Powers.Mode.SUMMON); }
            case "execute" -> { if (target != null) plugin.powers.execute(p, target); else plugin.powers.picker(p, Powers.Mode.EXECUTE); }
            case "summonall" -> plugin.powers.summonAll(p);
            case "blessing" -> plugin.powers.blessing(p);
            default -> {
                for (String line : new String[] {"--- Aether abilities ---", "/aether ability trims - restyle your armor (tier II+)",
                        "/aether ability ascend [player] - travel to a member", "/aether ability summon [player] - call a member to you",
                        "/aether ability summonall - call every member", "/aether ability blessing - heal nearby members",
                        "/aether ability execute [player] - pass judgment"}) AetherPlugin.msg(p, line);
            }
        }
    }

    /** Extra hearts while the bearer holds The Aether (main hand or offhand). */
    private void hearts() {
        double bonus = plugin.getConfig().getDouble("held-bonus-hearts") * 2;
        for (Player p : Bukkit.getOnlinePlayers()) setHearts(p, bonus > 0 && bearer(p) && holding(p), bonus);
    }

    void clearHearts(Player p) { setHearts(p, false, 0); }

    private void setHearts(Player p, boolean want, double bonus) {
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        if (max == null) return;
        NamespacedKey key = new NamespacedKey(plugin, "held_hearts");
        AttributeModifier current = null;
        for (AttributeModifier m : max.getModifiers()) if (key.equals(m.getKey())) current = m;
        if (want && current == null) {
            boolean wasFull = p.getHealth() >= max.getValue() - 0.5;
            max.addTransientModifier(new AttributeModifier(key, bonus, AttributeModifier.Operation.ADD_NUMBER));
            if (wasFull) p.setHealth(max.getValue()); // only fills the new hearts if you were already at full health
        } else if (!want && current != null) {
            max.removeModifier(current);
            if (p.getHealth() > max.getValue()) p.setHealth(max.getValue());
        }
    }

    void openMain(Player p) {
        if (hasPowers(p) || plugin.rank(p.getUniqueId()) > 0) open(p, "main"); else p.closeInventory();
    }

    private void cast(Player p, Ability a) {
        if (!plugin.can(p, a)) { AetherPlugin.msg(p, "You cannot use that. The bearer must carry The Aether."); return; }
        plugin.use(p, a);
        if (left(p, a) > 0) p.sendActionBar(Component.text("✦ " + a.title + " ✦", NamedTextColor.GOLD));
    }

    // ---------- menus ----------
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

    private void open(Player p, String page) {
        Screen screen = new Screen(page);
        String title = page.equals("main") ? "✦ The Aether ✦" : page.equals("guide") ? "✦ Aether Guide ✦" : "✦ Aether Ranks ✦";
        screen.inv = Bukkit.createInventory(screen, 54, Component.text(title, NamedTextColor.GOLD));
        draw(p, screen);
        p.openInventory(screen.inv);
        p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.4f);
    }

    private void draw(Player p, Screen screen) {
        Inventory inv = screen.inv;
        for (int i = 0; i < 54; i++) {
            boolean edge = i < 9 || i >= 45 || i % 9 == 0 || i % 9 == 8;
            inv.setItem(i, edge ? icon(i % 2 == 0 ? Material.YELLOW_STAINED_GLASS_PANE : Material.WHITE_STAINED_GLASS_PANE,
                    " ", NamedTextColor.WHITE, false) : null);
        }
        if (screen.page.equals("ranks")) {
            int mine = plugin.rank(p.getUniqueId());
            int[] slots = {10, 11, 12, 13, 14, 15, 16, 22, 31};
            for (int r = 1; r <= 9; r++) {
                inv.setItem(slots[r - 1], icon(r == 9 ? Material.NETHER_STAR : Material.GOLD_INGOT, AetherPlugin.RANKS[r],
                        NamedTextColor.GOLD, r == mine, r == 9 ? "Wields all nine abilities" : "Effects: " + describe(r), r == mine ? "Your rank" : "Rank " + r));
            }
        } else {
            boolean guide = screen.page.equals("guide");
            for (Ability a : Ability.values()) {
                boolean can = plugin.can(p, a);
                long wait = left(p, a);
                String status = guide ? "Cooldown: " + (int) plugin.cooldownSeconds("abilities." + a.name() + ".cooldown") + "s"
                        : !can ? "Locked" : picked(p, a.ordinal()) ? "Selected - right-click to use"
                        : wait > 0 ? "Ready in " + wait + "s" : "Click to select";
                Material m = !guide && (!can || wait > 0) ? Material.GRAY_DYE : a.icon;
                inv.setItem(ABILITY_SLOTS[a.ordinal()], icon(m, a.title, NamedTextColor.GOLD, !guide && picked(p, a.ordinal()),
                        HELP[a.ordinal()], status));
            }
            for (int i = 0; i < 4; i++)
                inv.setItem(SPECIAL_SLOTS[i], icon(SPECIAL_ICONS[i], SPECIALS[i], NamedTextColor.AQUA, !guide && picked(p, 9 + i),
                        SPECIAL_HELP[i], picked(p, 9 + i) ? "Selected - right-click to use" : "Bearer only"));
            for (int i = 0; i < 5; i++)
                inv.setItem(POWER_SLOTS[i], icon(POWER_ICONS[i], POWERS[i], NamedTextColor.LIGHT_PURPLE, !guide && picked(p, 13 + i),
                        POWER_HELP[i], picked(p, 13 + i) ? "Selected - right-click to use" : "Bearer only"));
            if (plugin.rank(p.getUniqueId()) >= 2)
                inv.setItem(TRIMS_SLOT, icon(Material.SMITHING_TABLE, "Armor Trims", NamedTextColor.GREEN, false,
                        "Restyle your armor", "Tier II and up", "/aether ability trims"));
        }
        if (screen.page.equals("main")) {
            inv.setItem(4, icon(Material.NETHER_STAR, p.getName(), NamedTextColor.YELLOW, true,
                    "Rank: " + AetherPlugin.RANKS[plugin.rank(p.getUniqueId())],
                    "Quest favor: " + relics.data.getInt("favor." + p.getUniqueId())));
            inv.setItem(47, icon(Material.BOOK, "Guide", NamedTextColor.YELLOW, false, "See everything you can do"));
            inv.setItem(49, icon(Material.BARRIER, "Close", NamedTextColor.RED, false));
            inv.setItem(51, icon(Material.GOLDEN_HELMET, "Ranks", NamedTextColor.YELLOW, false, "The nine ranks"));
            if (bearer(p)) inv.setItem(53, icon(Material.PLAYER_HEAD, "Manage ranks", NamedTextColor.GOLD, false, "Bind, promote and release"));
        } else {
            inv.setItem(49, icon(Material.ARROW, "Back", NamedTextColor.YELLOW, false));
            if (screen.page.equals("guide")) {
                inv.setItem(4, icon(Material.WRITABLE_BOOK, "How it works", NamedTextColor.YELLOW, false,
                        "Right-click The Aether: use", "Sneak + right-click: menu",
                        "Quests arrive on their own", "Skyrender can destroy The Aether"));
            }
        }
    }

    private String describe(int rank) {
        var section = plugin.getConfig().getConfigurationSection("rank-effects." + rank);
        if (section == null) return "see config";
        List<String> parts = new ArrayList<>();
        for (String key : section.getKeys(false)) parts.add(key.replace('_', ' ') + " " + section.getInt(key));
        return String.join(", ", parts);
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
        if (!screen.page.equals("main")) {
            if (slot == 49) { if (hasPowers(p)) open(p, "main"); else p.closeInventory(); }
            return;
        }
        if (slot == 47) open(p, "guide");
        else if (slot == 51) open(p, "ranks");
        else if (slot == 49) p.closeInventory();
        else if (slot == 53 && bearer(p)) relics.openServants(p);
        for (Ability a : Ability.values())
            if (slot == ABILITY_SLOTS[a.ordinal()] && plugin.can(p, a)) { p.closeInventory(); choose(p, a.ordinal()); }
        for (int i = 0; i < 4; i++)
            if (slot == SPECIAL_SLOTS[i] && bearer(p)) { p.closeInventory(); choose(p, 9 + i); }
        for (int i = 0; i < 5; i++)
            if (slot == POWER_SLOTS[i] && bearer(p)) { p.closeInventory(); choose(p, 13 + i); }
        if (slot == TRIMS_SLOT && plugin.rank(p.getUniqueId()) >= 2) plugin.trims.open(p);
    }

    // ---------- shortcuts, welcome, action bar, aura ----------
    @EventHandler public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        if (debugging.contains(p.getUniqueId())) {
            Integer chosen = selected.get(p.getUniqueId());
            AetherPlugin.msg(p, "Click seen. holdingAether=" + holding(p)
                    + " holderListed=" + plugin.listed("holder", p.getUniqueId()) + " cursed=" + relics.cursed(p)
                    + " sneaking=" + p.isSneaking() + " selected=" + (chosen == null ? "none" : nameOf(chosen)));
        }
        if (!isAether(e.getItem())) return; // works from the main hand or the offhand
        e.setCancelled(true);
        Integer pick = selected.get(p.getUniqueId());
        if (!p.isSneaking() && pick != null) fire(p, pick);
        else if (hasPowers(p)) open(p, "main");
    }

    private boolean picked(Player p, int index) {
        return Integer.valueOf(index).equals(selected.get(p.getUniqueId()));
    }

    private static String nameOf(int index) {
        return index < 9 ? Ability.values()[index].title : index < 13 ? SPECIALS[index - 9] : POWERS[index - 13];
    }

    /** The bearer selects and then right-clicks; players without the item cast straight away. */
    private void choose(Player p, int index) {
        if (!bearer(p)) { fire(p, index); return; }
        selected.put(p.getUniqueId(), index);
        p.sendActionBar(Component.text("Selected " + nameOf(index) + " - right-click to use", NamedTextColor.GOLD));
        p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.8f);
    }

    private void fire(Player p, int index) {
        if (index < 9) cast(p, Ability.values()[index]);
        else if (index < 13) plugin.extras.menu(p, index);
        else plugin.powers.use(p, index);
    }

    // ---------- the Ghast Tear ----------
    private NamespacedKey tearKey() { return new NamespacedKey(plugin, "tear"); }

    private boolean mayRank(Player p) {
        return plugin.listed("holder", p.getUniqueId()) || p.hasPermission("aether.admin");
    }

    private void giveTear(Player p, String[] args) {
        if (!mayRank(p)) { AetherPlugin.msg(p, "Only the bearer can summon that."); return; }
        int amount = 1;
        try { if (args.length > 1) amount = Math.max(1, Math.min(64, Integer.parseInt(args[1]))); }
        catch (NumberFormatException e) { AetherPlugin.msg(p, "/aether tear <amount>"); return; }
        ItemStack tear = icon(Material.GHAST_TEAR, "Tear of the Aether", NamedTextColor.AQUA, true,
                "Right-click a player to make them", "a Servant of the Aether (tier I).");
        ItemMeta meta = tear.getItemMeta();
        meta.getPersistentDataContainer().set(tearKey(), PersistentDataType.BYTE, (byte) 1);
        tear.setItemMeta(meta);
        tear.setAmount(amount);
        if (!p.getInventory().addItem(tear).isEmpty()) AetherPlugin.msg(p, "Your inventory is full.");
    }

    @EventHandler public void onTear(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !(e.getRightClicked() instanceof Player target)) return;
        Player p = e.getPlayer();
        ItemStack tear = p.getInventory().getItemInMainHand();
        if (!tear.hasItemMeta() || !tear.getItemMeta().getPersistentDataContainer().has(tearKey(), PersistentDataType.BYTE)) return;
        e.setCancelled(true);
        if (!mayRank(p)) { AetherPlugin.msg(p, "Only the bearer can use this."); return; }
        if (plugin.rank(target.getUniqueId()) > 0) { AetherPlugin.msg(p, target.getName() + " already has a rank."); return; }
        relics.data.set("rank." + target.getUniqueId(), 1);
        relics.save();
        tear.setAmount(tear.getAmount() - 1);
        plugin.extras.sigil(target);
        target.showTitle(Title.title(AetherPlugin.rankName(1), Component.text("The Aether has claimed you.", NamedTextColor.GOLD)));
        target.getWorld().spawnParticle(Particle.END_ROD, target.getLocation().add(0, 1, 0), 60, 0.4, 0.8, 0.4, 0.05);
        target.getWorld().playSound(target.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.5f);
        AetherPlugin.msg(p, target.getName() + " is now a Servant of the Aether.");
    }

    /** Backup trigger: the swap-hands key (F) while holding The Aether. */
    @EventHandler public void onSwap(PlayerSwapHandItemsEvent e) {
        Player p = e.getPlayer();
        if (!holding(p)) return;
        e.setCancelled(true);
        Integer pick = selected.get(p.getUniqueId());
        if (!p.isSneaking() && pick != null) fire(p, pick);
        else if (hasPowers(p)) open(p, "main");
    }

    private static boolean isAether(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().getKeys().stream()
                .anyMatch(k -> k.getKey().equals("aether"));
    }

    private boolean holding(Player p) {
        return isAether(p.getInventory().getItemInMainHand()) || isAether(p.getInventory().getItemInOffHand());
    }

    @EventHandler public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        int rank = plugin.rank(p.getUniqueId());
        if (rank == 0) return;
        p.sendMessage(Component.text("✦ Welcome back, ", NamedTextColor.GOLD).append(AetherPlugin.rankName(rank))
                .append(Component.text(". Type /aether help.", NamedTextColor.GOLD)));
        p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.6f, 1.6f);
    }

    private void second() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Screen screen && screen.page.equals("main"))
                draw(p, screen);
            for (Ability a : Ability.values()) {
                String key = p.getUniqueId() + a.name();
                if (left(p, a) > 0) cooling.add(key);
                else if (cooling.remove(key) && plugin.can(p, a)) {
                    p.sendMessage(Component.text("✦ " + a.title + " is ready.", NamedTextColor.YELLOW));
                    p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.5f);
                }
            }
            Integer pick = selected.get(p.getUniqueId());
            if (pick == null || !holding(p)) continue;
            long wait = 0;
            if (pick < 9) wait = left(p, Ability.values()[pick]);
            else if (pick < 11 || pick >= 13) wait = Math.max(0, (plugin.extras.cooldowns.getOrDefault(
                    p.getUniqueId() + (pick == 9 ? "lightning" : pick == 10 ? "divine-force" : Powers.KEYS[pick - 13]), 0L) - System.currentTimeMillis() + 999) / 1000);
            p.sendActionBar(Component.text(nameOf(pick) + (wait == 0 ? " - right-click to use" : " - " + wait + "s"), NamedTextColor.GOLD));
        }
    }

    private void aura() {
        spin += 0.4;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (noAura.contains(p.getUniqueId()) || p.isInvisible() || p.getGameMode() == GameMode.SPECTATOR
                    || plugin.extras.hidden(p)) continue;
            Location base = p.getLocation();
            if (bearer(p)) {
                for (int i = 0; i < 2; i++) {
                    double angle = spin + Math.PI * i;
                    p.getWorld().spawnParticle(Particle.END_ROD, base.clone().add(Math.cos(angle) * 0.8, 0.2 + (spin % 2), Math.sin(angle) * 0.8), 1, 0, 0, 0, 0);
                }
                for (int i = 0; i < 8; i++) {
                    double angle = Math.PI * 2 * i / 8 + spin;
                    p.getWorld().spawnParticle(Particle.DUST, base.clone().add(Math.cos(angle) * 0.35, 2.3, Math.sin(angle) * 0.35), 1, 0, 0, 0, 0, HALO);
                }
            } else if (plugin.rank(p.getUniqueId()) >= 6) {
                double angle = spin * 2;
                p.getWorld().spawnParticle(Particle.END_ROD, base.clone().add(Math.cos(angle) * 0.6, 0.1, Math.sin(angle) * 0.6), 1, 0, 0, 0, 0);
            }
        }
    }
}
