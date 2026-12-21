package com.aether.plugin.item;

import com.aether.plugin.TheAether;
import org.bukkit.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import java.util.*;

public final class AetherItems {
    private final TheAether plugin; private final NamespacedKey key;
    public AetherItems(TheAether plugin) { this.plugin=plugin; this.key=new NamespacedKey(plugin,"aether_item"); }
    private ItemStack create(Material material, String name, List<String> lore, String id) {
        ItemStack item=new ItemStack(material); ItemMeta meta=item.getItemMeta();
        meta.setDisplayName(ChatColor.translateAlternateColorCodes('&',name));
        meta.setLore(lore.stream().map(s->ChatColor.translateAlternateColorCodes('&',s)).toList());
        meta.addEnchant(Enchantment.UNBREAKING,1,true); meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        meta.getPersistentDataContainer().set(key,PersistentDataType.STRING,id); item.setItemMeta(meta); return item;
    }
    public ItemStack holderStar() { return create(Material.NETHER_STAR,plugin.getConfig().getString("items.holder-name"),List.of("&fBearer of the highest authority","&bMust remain in your offhand"),"holder_star"); }
    public ItemStack eonFeather() { return create(Material.FEATHER,plugin.getConfig().getString("items.eon-name"),List.of("&fBearer of the Aether Eon","&bMust remain in your offhand"),"eon_feather"); }
    public ItemStack ascensionTear() { return create(Material.GHAST_TEAR,plugin.getConfig().getString("items.tear-name"),List.of("&fRight-click to initiate a nearby player","&bA gift from the Holder"),"ascension_tear"); }
    public boolean is(ItemStack item,String id) { return item!=null && item.hasItemMeta() && id.equals(item.getItemMeta().getPersistentDataContainer().get(key,PersistentDataType.STRING)); }
}
