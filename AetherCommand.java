package com.aether.plugin.command;

import com.aether.plugin.TheAether;
import com.aether.plugin.rank.Rank;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import java.sql.SQLException;
import java.util.*;

public final class AetherCommand implements CommandExecutor, TabCompleter {
    private final TheAether plugin;
    public AetherCommand(TheAether plugin){this.plugin=plugin;}
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(command.getName().equalsIgnoreCase("eon")){if(sender instanceof Player p){if(plugin.rank(p.getUniqueId())!=Rank.EON && plugin.rank(p.getUniqueId())!=Rank.HOLDER){p.sendMessage(ChatColor.RED+"Eon rank required.");return true;} p.sendMessage(ChatColor.AQUA+"Eon abilities are reserved for the Eon rank.");}return true;}
        if(args.length==0){if(sender instanceof Player p) {p.sendMessage(ChatColor.GOLD+"✦ The Aether ✦");p.sendMessage(ChatColor.WHITE+"Rank: "+ChatColor.AQUA+plugin.rank(p.getUniqueId()).display());p.sendMessage(ChatColor.GRAY+"Use /aether tear, bearers, info, remove, reload");} else sender.sendMessage("The Aether");return true;}
        switch(args[0].toLowerCase(Locale.ROOT)){
            case "tear" -> {if(!(sender instanceof Player p)||plugin.rank(p.getUniqueId())!=Rank.HOLDER){sender.sendMessage(ChatColor.RED+"Only the Holder can summon a Tear of Ascension.");return true;} p.getInventory().addItem(plugin.items().ascensionTear());p.sendMessage(ChatColor.GOLD+"Tear of Ascension created.");}
            case "bearers" -> {sender.sendMessage(ChatColor.GOLD+"Online Aether members:");for(Player p:plugin.getServer().getOnlinePlayers())sender.sendMessage(ChatColor.AQUA+p.getName()+ChatColor.GRAY+" — "+plugin.rank(p.getUniqueId()).display());}
            case "info" -> {if(args.length<2){sender.sendMessage("Usage: /aether info <player>");return true;} Player t=Bukkit.getPlayerExact(args[1]); if(t==null){sender.sendMessage(ChatColor.RED+"Player must be online.");return true;}sender.sendMessage(t.getName()+" — "+plugin.rank(t.getUniqueId()).display());}
            case "remove" -> {if(!(sender instanceof Player p)||plugin.rank(p.getUniqueId())!=Rank.HOLDER){sender.sendMessage(ChatColor.RED+"Holder authority required.");return true;}if(args.length<2){sender.sendMessage("Usage: /aether remove <player>");return true;}Player t=Bukkit.getPlayerExact(args[1]);if(t==null){sender.sendMessage("Player must be online.");return true;}plugin.setRank(t.getUniqueId(),Rank.SERVANT);sender.sendMessage("Reset "+t.getName()+" to Servant.");}
            case "reload" -> {if(!(sender instanceof Player p)||plugin.rank(p.getUniqueId())!=Rank.HOLDER){sender.sendMessage(ChatColor.RED+"Holder authority required.");return true;}plugin.reloadConfig();plugin.syncManualRanks();for(Player p2:Bukkit.getOnlinePlayers())plugin.applyPlayerState(p2);sender.sendMessage(ChatColor.GREEN+"The Aether config reloaded.");}
            default -> sender.sendMessage("Usage: /aether [tear|bearers|info|remove|reload]");
        }return true;
    }
    @Override public List<String> onTabComplete(CommandSender s,Command c,String a,String[] args){if(args.length==1)return List.of("tear","bearers","info","remove","reload").stream().filter(x->x.startsWith(args[0].toLowerCase())).toList();return Collections.emptyList();}
}
