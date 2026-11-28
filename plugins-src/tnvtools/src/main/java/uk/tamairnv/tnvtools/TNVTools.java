package uk.tamairnv.tnvtools;

import java.nio.file.Files;
import java.nio.file.Path;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * TNV SMP extras: AFK tracking and chunk loaders (explained to players at mc.tamairnv.co.uk/guide).
 * Data the site reads: <world>/tnvtools/afk.json, <world>/tnvtools/loaders.json, plugins/TNVTools/site.json.
 */
public final class TNVTools extends JavaPlugin {
    private AfkTracker afk;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        afk = new AfkTracker(this, levelFolder(), getConfig().getInt("afk.minutes", 5));
        getServer().getPluginManager().registerEvents(afk, this);
        afk.start();
    }

    /**
     * The save folder holding level.dat and players/stats (what the site reads). On 26.x getWorldFolder() is the
     * dimension's folder (world/dimensions/minecraft/overworld), so walk up to the level root.
     */
    static Path levelFolder() {
        Path p = Bukkit.getWorlds().get(0).getWorldFolder().toPath().toAbsolutePath();
        for (Path q = p; q != null; q = q.getParent()) {
            if (Files.exists(q.resolve("level.dat"))) return q;
        }
        return p;
    }

    @Override
    public void onDisable() {
        if (afk != null) afk.save();
        Bukkit.getWorlds().forEach(w -> w.removePluginChunkTickets(this));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("afk")) {
            if (!(sender instanceof Player p)) {
                sender.sendMessage("Only players can go AFK.");
                return true;
            }
            afk.goAfk(p);
            return true;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("afk")) {
            OfflinePlayer target = Bukkit.getOfflinePlayerIfCached(args[1]);
            if (target == null) {
                sender.sendMessage(Component.text("No player called " + args[1] + " has been on this server.", NamedTextColor.RED));
                return true;
            }
            long t = afk.afkTicks(target.getUniqueId());
            String now = target.getPlayer() != null && afk.isAfk(target.getPlayer()) ? " (AFK now)" : "";
            sender.sendMessage(String.format("%s: %.1f h AFK in this world%s", target.getName(), t / 72000.0, now));
            return true;
        }
        return false;
    }
}
