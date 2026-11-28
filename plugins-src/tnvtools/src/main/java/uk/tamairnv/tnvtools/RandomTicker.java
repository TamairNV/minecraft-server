package uk.tamairnv.tnvtools;

import java.util.concurrent.ThreadLocalRandom;

import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/**
 * Vanilla only random-ticks (crop, sapling, cane growth) chunks within 128 blocks of a player.
 * This does the same for a chunk nobody is near: `speed` random blocks per 16x16x16 section per tick,
 * like the randomTickSpeed game rule.
 */
final class RandomTicker {
    static final double PLAYER_RANGE = 128.0;

    private RandomTicker() {}

    /** True when vanilla already random-ticks this chunk: a player within 128 blocks (horizontally) of its centre. */
    static boolean playerNear(Chunk chunk) {
        World w = chunk.getWorld();
        double cx = (chunk.getX() << 4) + 8, cz = (chunk.getZ() << 4) + 8;
        for (Player p : w.getPlayers()) {
            if (p.isDead()) continue;
            Location l = p.getLocation();
            double dx = l.getX() - cx, dz = l.getZ() - cz;
            if (dx * dx + dz * dz <= PLAYER_RANGE * PLAYER_RANGE) return true;
        }
        return false;
    }

    /** Random-tick one tick's worth of blocks in a loaded chunk. Returns how many blocks actually got a tick. */
    static int tick(Chunk chunk, int speed) {
        if (speed <= 0 || !chunk.isLoaded()) return 0;
        World w = chunk.getWorld();
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int minY = w.getMinHeight(), maxY = w.getMaxHeight(), done = 0;
        for (int base = minY; base < maxY; base += 16) {
            for (int i = 0; i < speed; i++) {
                Block b = chunk.getBlock(r.nextInt(16), base + r.nextInt(16), r.nextInt(16));
                if (b.isEmpty() || !b.getBlockData().isRandomlyTicked()) continue;
                b.randomTick();
                done++;
            }
        }
        return done;
    }
}
