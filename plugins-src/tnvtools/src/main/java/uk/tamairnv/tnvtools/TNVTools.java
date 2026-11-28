package uk.tamairnv.tnvtools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.Gson;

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
    private Loaders loaders;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        afk = new AfkTracker(this, levelFolder(), getConfig().getInt("afk.minutes", 5));
        getServer().getPluginManager().registerEvents(afk, this);
        afk.start();
        loaders = new Loaders(this, levelFolder(), getConfig().getInt("loaders.per-player", 2),
                getConfig().getInt("loaders.max-total", 20), getConfig().getInt("loaders.radius", 1));
        getServer().getPluginManager().registerEvents(loaders, this);
        loaders.start();
        writeSiteJson();
    }

    /** plugins/TNVTools/site.json: what the /guide page shows (recipe and limits), so the page can't disagree with the game. */
    private void writeSiteJson() {
        Map<String, Object> site = new LinkedHashMap<>();
        site.put("recipe", Loaders.RECIPE_GRID);
        site.put("result", "lodestone");
        site.put("per_player", loaders.perPlayer);
        site.put("max_total", loaders.maxTotal);
        site.put("radius", loaders.radius);
        site.put("afk_minutes", Math.max(1, getConfig().getInt("afk.minutes", 5)));
        try {
            Files.createDirectories(getDataFolder().toPath());
            Files.writeString(getDataFolder().toPath().resolve("site.json"), new Gson().toJson(site));
        } catch (IOException e) {
            getLogger().warning("Couldn't write site.json: " + e.getMessage());
        }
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
        if (loaders != null) loaders.stop();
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
        if (command.getName().equalsIgnoreCase("loaders")) return loadersCommand(sender, args);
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

    private boolean loadersCommand(CommandSender sender, String[] args) {
        boolean admin = sender.hasPermission("tnvtools.admin");
        if (args.length == 2 && args[0].equalsIgnoreCase("remove") && admin) {
            try {
                int id = Integer.parseInt(args[1]);
                sender.sendMessage(loaders.remove(id) ? "Chunk loader #" + id + " removed." : "No chunk loader #" + id + ".");
            } catch (NumberFormatException e) {
                sender.sendMessage("Usage: /loaders remove <id>");
            }
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("all") && admin) {
            List<Loaders.Loader> all = loaders.all();
            sender.sendMessage(all.size() + " of " + loaders.maxTotal + " chunk loaders on the server:");
            all.forEach(l -> sender.sendMessage("#" + l.id + " " + l.owner_name + ": " + Loaders.where(l)));
            return true;
        }
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Usage: /loaders all | /loaders remove <id>");
            return true;
        }
        List<Loaders.Loader> mine = loaders.owned(p.getUniqueId());
        p.sendMessage(Component.text("Your chunk loaders: " + mine.size() + " of " + loaders.perPlayer + " used", NamedTextColor.AQUA));
        mine.forEach(l -> p.sendMessage(Component.text("#" + l.id + " at " + Loaders.where(l), NamedTextColor.GRAY)));
        if (mine.isEmpty()) p.sendMessage(Component.text("Craft one: obsidian corners, diamond sides, ender pearl in the middle.", NamedTextColor.GRAY));
        return true;
    }
}
