package uk.tamairnv.tnvtools;

import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

/** TNV SMP extras: AFK tracking and chunk loaders. Facts for the site go to plugins/TNVTools/site.json. */
public final class TNVTools extends JavaPlugin {

    @Override
    public void onEnable() {
        saveDefaultConfig();
    }

    @Override
    public void onDisable() {
        Bukkit.getWorlds().forEach(w -> w.removePluginChunkTickets(this));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length >= 4 && args[0].equalsIgnoreCase("ticktest")) {
            try {
                tickTest(sender, Integer.parseInt(args[1]), Integer.parseInt(args[2]), Integer.parseInt(args[3]),
                        args.length > 4 && args[4].equalsIgnoreCase("control"));
            } catch (NumberFormatException e) {
                return false;
            }
            return true;
        }
        return false;
    }

    /**
     * Spike: plant a lit 9x9 wheat field at y=200 in chunk (cx, cz) of the overworld, keep the chunk loaded with a
     * plugin ticket, then random-tick it (unless `control`) for 600 ticks at `speed`, and report wheat growth and cost.
     */
    private void tickTest(CommandSender sender, int cx, int cz, int speed, boolean control) {
        World w = Bukkit.getWorlds().get(0);
        Chunk chunk = w.getChunkAt(cx, cz);
        w.addPluginChunkTicket(cx, cz, this);
        int x0 = (cx << 4) + 3, z0 = (cz << 4) + 3, y = 200;
        for (int dx = 0; dx < 9; dx++) {
            for (int dz = 0; dz < 9; dz++) {
                w.getBlockAt(x0 + dx, y - 1, z0 + dz).setType(Material.STONE);
                boolean mid = dx == 4 && dz == 4;
                w.getBlockAt(x0 + dx, y, z0 + dz).setType(mid ? Material.WATER : Material.FARMLAND);
                Block crop = w.getBlockAt(x0 + dx, y + 1, z0 + dz);
                crop.setType(mid ? Material.AIR : Material.WHEAT);
            }
        }
        for (int[] g : new int[][] {{2, 2}, {2, 6}, {6, 2}, {6, 6}}) w.getBlockAt(x0 + g[0], y + 2, z0 + g[1]).setType(Material.GLOWSTONE);
        long[] nanos = {0};
        int[] ticks = {0}, skipped = {0};
        BukkitTask[] task = new BukkitTask[1];
        task[0] = Bukkit.getScheduler().runTaskTimer(this, () -> {
            if (!control) {
                long t = System.nanoTime();
                if (RandomTicker.playerNear(chunk)) skipped[0]++;
                else RandomTicker.tick(chunk, speed);
                nanos[0] += System.nanoTime() - t;
            }
            if (++ticks[0] < 600) return;
            task[0].cancel();
            int grown = 0, ripe = 0, total = 0;
            for (int dx = 0; dx < 9; dx++) {
                for (int dz = 0; dz < 9; dz++) {
                    Block crop = w.getBlockAt(x0 + dx, y + 1, z0 + dz);
                    if (!(crop.getBlockData() instanceof Ageable a)) continue;
                    total++;
                    if (a.getAge() > 0) grown++;
                    if (a.getAge() == a.getMaximumAge()) ripe++;
                }
            }
            String msg = String.format("ticktest chunk %d,%d speed %d%s: %d/%d wheat grew, %d ripe; %.3f ms per tick, %d ticks skipped (player near)",
                    cx, cz, speed, control ? " CONTROL" : "", grown, total, ripe, nanos[0] / 1e6 / 600, skipped[0]);
            getLogger().info(msg);
            sender.sendMessage(msg);
            w.removePluginChunkTicket(cx, cz, this);
        }, 1L, 1L);
        sender.sendMessage("ticktest started for 600 ticks (30 s)");
    }
}
