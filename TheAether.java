package com.aether.plugin;

import com.aether.plugin.data.PlayerStore;
import com.aether.plugin.item.AetherItems;
import com.aether.plugin.rank.Rank;
import com.aether.plugin.command.AetherCommand;
import com.aether.plugin.listener.PlayerListener;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import java.sql.SQLException;
import java.util.*;

public final class TheAether extends JavaPlugin {
    private PlayerStore store; private AetherItems items;
    @Override public void onEnable() {
        saveDefaultConfig();
        try { store=new PlayerStore(new java.io.File(getDataFolder(),"players.db")); }
        catch(SQLException e) { getLogger().severe("Could not open SQLite database: "+e.getMessage()); getServer().getPluginManager().disablePlugin(this); return; }
        items=new AetherItems(this);
        AetherCommand command=new AetherCommand(this); getCommand("aether").setExecutor(command); getCommand("aether").setTabCompleter(command);
        getCommand("eon").setExecutor(command);
        getServer().getPluginManager().registerEvents(new PlayerListener(this),this);
        for(Player p:getServer().getOnlinePlayers()) { syncManualRanks(); applyPlayerState(p); }
        getLogger().info("The Aether enabled.");
    }
    @Override public void onDisable() { if(store!=null) try {store.close();} catch(SQLException e){getLogger().warning(e.getMessage());} }
    public PlayerStore store(){return store;} public AetherItems items(){return items;}
    public Rank rank(UUID uuid) { try{return store.getRank(uuid);}catch(SQLException e){getLogger().warning(e.getMessage());return Rank.SERVANT;} }
    public void setRank(UUID uuid,Rank rank) { try{store.setRank(uuid,rank);}catch(SQLException e){getLogger().warning(e.getMessage());} }
    public void syncManualRanks() {
        if(!getConfig().getBoolean("manual-players.enabled",true)) return;
        Map<UUID,Rank> assignments=new HashMap<>();
        for(Rank rank:Rank.values()) for(String raw:getConfig().getStringList("manual-players."+rank.name().toLowerCase(Locale.ROOT))) try {
            UUID id=UUID.fromString(raw); if(assignments.putIfAbsent(id,rank)!=null) getLogger().severe("Duplicate manual UUID across ranks: "+id+"; skipped.");
        } catch(IllegalArgumentException ex){getLogger().warning("Invalid UUID in manual-players."+rank.name().toLowerCase(Locale.ROOT)+": "+raw);}
        assignments.forEach(this::setRank);
    }
    public void applyPlayerState(Player p) {
        Rank r=rank(p.getUniqueId()); boolean validHolder=r==Rank.HOLDER && items.is(p.getInventory().getItemInOffHand(),"holder_star");
        boolean validEon=r==Rank.EON && items.is(p.getInventory().getItemInOffHand(),"eon_feather");
        double hearts=validHolder?getConfig().getDouble("health.holder-hearts",50):validEon?getConfig().getDouble("health.eon-hearts",25):10;
        var attr=p.getAttribute(Attribute.MAX_HEALTH); if(attr!=null){attr.setBaseValue(hearts*2); if(p.getHealth()>hearts*2)p.setHealth(hearts*2);}
    }
}
