package uk.tamairnv.tnvtools;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameRules;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/**
 * Chunk loaders: a crafted lodestone ("Chunk Loader") keeps the (2r+1)x(2r+1) chunks around it loaded with plugin
 * chunk tickets, and random-ticks them (crops grow) while no player is within 128 blocks. Saved in
 * <level>/tnvtools/loaders.json, so each world slot keeps its own loaders.
 */
final class Loaders implements Listener {
    static final String RECIPE_SHAPE_1 = "ODO", RECIPE_SHAPE_2 = "DPD";
    static final List<String> RECIPE_GRID = List.of("obsidian", "diamond", "obsidian", "diamond", "ender_pearl", "diamond",
            "obsidian", "diamond", "obsidian");

    static final class Loader {
        int id;
        String world;
        int x, y, z;
        String owner;
        String owner_name;
        long placed;
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private final TNVTools plugin;
    private final Path file;
    private final NamespacedKey tag, recipeKey;
    final int perPlayer, maxTotal, radius;
    private final List<Loader> loaders = new ArrayList<>();
    /** loaders.json was there but unreadable: never overwrite it, and refuse new loaders until an admin fixes it. */
    private boolean loadFailed;
    /** world name -> chunk key -> how many loaders cover it */
    private final Map<String, Map<Long, Integer>> covered = new HashMap<>();

    Loaders(TNVTools plugin, Path levelFolder, int perPlayer, int maxTotal, int radius) {
        this.plugin = plugin;
        this.file = levelFolder.resolve("tnvtools").resolve("loaders.json");
        this.tag = new NamespacedKey(plugin, "loader");
        this.recipeKey = new NamespacedKey(plugin, "chunk_loader");
        this.perPlayer = Math.max(0, perPlayer);
        this.maxTotal = Math.max(0, maxTotal);
        this.radius = Math.max(0, Math.min(4, radius));
    }

    // ---- the item and recipe
    ItemStack item() {
        ItemStack it = new ItemStack(Material.LODESTONE);
        ItemMeta m = it.getItemMeta();
        m.itemName(Component.text("Chunk Loader", NamedTextColor.AQUA));
        int n = radius * 2 + 1;
        m.lore(List.of(Component.text("Keeps a " + n + "×" + n + " chunk area running.", NamedTextColor.GRAY)
                .decoration(TextDecoration.ITALIC, false)));
        m.getPersistentDataContainer().set(tag, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(m);
        return it;
    }

    boolean isLoaderItem(ItemStack it) {
        return it != null && it.getType() == Material.LODESTONE && it.hasItemMeta()
                && it.getItemMeta().getPersistentDataContainer().has(tag, PersistentDataType.BYTE);
    }

    void start() {
        ShapedRecipe r = new ShapedRecipe(recipeKey, item());
        r.shape(RECIPE_SHAPE_1, RECIPE_SHAPE_2, RECIPE_SHAPE_1);
        r.setIngredient('O', Material.OBSIDIAN);
        r.setIngredient('D', Material.DIAMOND);
        r.setIngredient('P', Material.ENDER_PEARL);
        Bukkit.removeRecipe(recipeKey);
        Bukkit.addRecipe(r);
        Bukkit.getOnlinePlayers().forEach(p -> p.discoverRecipe(recipeKey));
        load();
        loaders.forEach(this::addTickets);
        plugin.getLogger().info(loaders.size() + " chunk loader(s) loaded from " + file);
        Bukkit.getScheduler().runTaskTimer(plugin, this::randomTicks, 1L, 1L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::checkBlocks, 1200L, 1200L);
    }

    void stop() {
        Bukkit.removeRecipe(recipeKey);
        save();
    }

    // ---- saving
    private void load() {
        loaders.clear();
        if (!Files.exists(file)) return;
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            List<Loader> saved = GSON.fromJson(r, new TypeToken<List<Loader>>() {}.getType());
            if (saved != null) saved.stream().filter(l -> l != null && l.world != null && l.owner != null).forEach(loaders::add);
        } catch (IOException | JsonParseException e) {
            loadFailed = true;
            plugin.getLogger().severe("Couldn't read " + file + ": no loaders active and the file won't be overwritten until it's fixed and the server restarts: " + e.getMessage());
        }
    }

    private void save() {
        if (loadFailed) return;
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("loaders.json.tmp");
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(loaders, w);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            plugin.getLogger().warning("Couldn't save " + file + ": " + e.getMessage());
        }
    }

    // ---- tickets
    private void addTickets(Loader l) {
        World w = Bukkit.getWorld(l.world);
        if (w == null) return;
        Map<Long, Integer> cov = covered.computeIfAbsent(l.world, k -> new HashMap<>());
        int cx = l.x >> 4, cz = l.z >> 4;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (cov.merge(Chunk.getChunkKey(cx + dx, cz + dz), 1, Integer::sum) == 1) w.addPluginChunkTicket(cx + dx, cz + dz, plugin);
            }
        }
    }

    private void removeTickets(Loader l) {
        World w = Bukkit.getWorld(l.world);
        Map<Long, Integer> cov = covered.get(l.world);
        if (w == null || cov == null) return;
        int cx = l.x >> 4, cz = l.z >> 4;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                long key = Chunk.getChunkKey(cx + dx, cz + dz);
                Integer left = cov.computeIfPresent(key, (k, v) -> v > 1 ? v - 1 : null);
                if (left == null) w.removePluginChunkTicket(cx + dx, cz + dz, plugin);
            }
        }
    }

    // ---- crops: vanilla random ticks only reach chunks with a player within 128 blocks, so do them here
    private void randomTicks() {
        for (Map.Entry<String, Map<Long, Integer>> e : covered.entrySet()) {
            World w = Bukkit.getWorld(e.getKey());
            if (w == null) continue;
            Integer speed = w.getGameRuleValue(GameRules.RANDOM_TICK_SPEED);
            int s = speed == null ? 3 : speed;
            for (long key : e.getValue().keySet()) {
                int cx = (int) key, cz = (int) (key >> 32);
                if (!w.isChunkLoaded(cx, cz)) continue;
                Chunk c = w.getChunkAt(cx, cz);
                if (!RandomTicker.playerNear(c)) RandomTicker.tick(c, s);
            }
        }
    }

    /** A loader removed some other way (/fill, an admin edit) stops loading within a minute. */
    private void checkBlocks() {
        boolean changed = false;
        for (Iterator<Loader> it = loaders.iterator(); it.hasNext(); ) {
            Loader l = it.next();
            World w = Bukkit.getWorld(l.world);
            if (w == null || !w.isChunkLoaded(l.x >> 4, l.z >> 4)) continue;
            if (w.getBlockAt(l.x, l.y, l.z).getType() != Material.LODESTONE) {
                removeTickets(l);
                it.remove();
                changed = true;
                plugin.getLogger().info("Chunk loader #" + l.id + " at " + where(l) + " is gone; removed.");
            }
        }
        if (changed) save();
    }

    // ---- lookups
    private Loader at(Block b) {
        for (Loader l : loaders) {
            if (l.x == b.getX() && l.y == b.getY() && l.z == b.getZ() && l.world.equals(b.getWorld().getName())) return l;
        }
        return null;
    }

    List<Loader> owned(UUID owner) {
        return loaders.stream().filter(l -> l.owner.equals(owner.toString())).toList();
    }

    List<Loader> all() {
        return List.copyOf(loaders);
    }

    static String where(Loader l) {
        return l.x + " " + l.y + " " + l.z + " (" + l.world + ")";
    }

    /** Admin: remove a loader by id (the block becomes air, nothing drops). */
    boolean remove(int id) {
        for (Loader l : loaders) {
            if (l.id != id) continue;
            World w = Bukkit.getWorld(l.world);
            if (w != null) w.getBlockAt(l.x, l.y, l.z).setType(Material.AIR);
            removeTickets(l);
            loaders.remove(l);
            save();
            return true;
        }
        return false;
    }

    // ---- events
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        e.getPlayer().discoverRecipe(recipeKey);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (!isLoaderItem(e.getItemInHand())) return;
        Player p = e.getPlayer();
        if (loadFailed) {
            e.setCancelled(true);
            p.sendMessage(Component.text("Chunk loaders are switched off for a moment while an admin fixes something. Try again later.", NamedTextColor.RED));
            return;
        }
        if (owned(p.getUniqueId()).size() >= perPlayer) {
            e.setCancelled(true);
            p.sendMessage(Component.text("You already have " + perPlayer + " chunk loaders. Break one to move it (/loaders shows where they are).", NamedTextColor.RED));
            return;
        }
        if (loaders.size() >= maxTotal) {
            e.setCancelled(true);
            p.sendMessage(Component.text("The server already has " + maxTotal + " chunk loaders, the most it allows.", NamedTextColor.RED));
            return;
        }
        Block b = e.getBlockPlaced();
        Loader l = new Loader();
        l.id = loaders.stream().mapToInt(x -> x.id).max().orElse(0) + 1;
        l.world = b.getWorld().getName();
        l.x = b.getX();
        l.y = b.getY();
        l.z = b.getZ();
        l.owner = p.getUniqueId().toString();
        l.owner_name = p.getName();
        l.placed = System.currentTimeMillis() / 1000;
        loaders.add(l);
        addTickets(l);
        save();
        int n = radius * 2 + 1;
        p.sendMessage(Component.text("Chunk loader placed: the " + n + "×" + n + " chunks around it keep running. ("
                + owned(p.getUniqueId()).size() + " of " + perPlayer + " used)", NamedTextColor.AQUA));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Loader l = at(e.getBlock());
        if (l == null) return;
        Player p = e.getPlayer();
        if (!l.owner.equals(p.getUniqueId().toString()) && !p.hasPermission("tnvtools.admin")) {
            e.setCancelled(true);
            p.sendMessage(Component.text("That's " + l.owner_name + "'s chunk loader. Only they can break it.", NamedTextColor.RED));
            return;
        }
        e.setDropItems(false);
        Block b = e.getBlock();
        b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), item());
        removeTickets(l);
        loaders.remove(l);
        save();
        p.sendMessage(Component.text("Chunk loader picked up.", NamedTextColor.AQUA));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> at(b) != null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> at(b) != null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonOut(BlockPistonExtendEvent e) {
        if (e.getBlocks().stream().anyMatch(b -> at(b) != null)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonIn(BlockPistonRetractEvent e) {
        if (e.getBlocks().stream().anyMatch(b -> at(b) != null)) e.setCancelled(true);
    }
}
