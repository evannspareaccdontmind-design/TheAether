package com.aether.plugin.listener;

import com.aether.plugin.TheAether;
import com.aether.plugin.rank.Rank;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

public final class PlayerListener implements Listener {
    private final TheAether plugin;
    public PlayerListener(TheAether plugin){this.plugin=plugin;}
    @EventHandler public void join(PlayerJoinEvent e){plugin.syncManualRanks(); plugin.applyPlayerState(e.getPlayer());}
    @EventHandler public void swap(PlayerItemHeldEvent e){plugin.getServer().getScheduler().runTask(plugin,()->plugin.applyPlayerState(e.getPlayer()));}
    @EventHandler public void hand(PlayerSwapHandItemsEvent e){plugin.getServer().getScheduler().runTask(plugin,()->plugin.applyPlayerState(e.getPlayer()));}
    @EventHandler public void respawn(PlayerRespawnEvent e){plugin.getServer().getScheduler().runTask(plugin,()->plugin.applyPlayerState(e.getPlayer()));}
    @EventHandler public void pickup(EntityPickupItemEvent e){ if(e.getEntity() instanceof Player p && plugin.items().is(e.getItem().getItemStack(),"ascension_tear")) { if(plugin.rank(p.getUniqueId())!=Rank.SERVANT){e.setCancelled(true);return;} plugin.setRank(p.getUniqueId(),Rank.SERVANT); e.getItem().remove(); p.sendMessage(ChatColor.GOLD+"You have been initiated as a Servant of the Aether."); } }
    @EventHandler public void interact(PlayerInteractEvent e){ if(e.getHand()!=EquipmentSlot.HAND)return; ItemStack item=e.getItem(); if(plugin.items().is(item,"ascension_tear")){e.setCancelled(true); Player p=e.getPlayer(); if(plugin.rank(p.getUniqueId())!=Rank.HOLDER){p.sendMessage(ChatColor.RED+"Only the Holder may use this item.");return;} Player target=null; for(Player near:p.getNearbyEntities(5,5,5).stream().filter(Player.class::isInstance).map(Player.class::cast).toList()){target=near;break;} if(target==null){p.sendMessage(ChatColor.RED+"No player nearby.");return;} plugin.setRank(target.getUniqueId(),Rank.SERVANT); item.setAmount(item.getAmount()-1); target.sendMessage(ChatColor.GOLD+"You have been initiated as a Servant of the Aether."); p.sendMessage(ChatColor.GREEN+"Initiated "+target.getName()+"."); } }
    @EventHandler public void inventory(InventoryClickEvent e){ if(e.getView().getTitle().startsWith("The Aether"))e.setCancelled(true); }
}
