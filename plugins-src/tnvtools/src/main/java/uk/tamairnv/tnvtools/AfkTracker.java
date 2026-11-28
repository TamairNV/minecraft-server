package uk.tamairnv.tnvtools;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.Action;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Who is AFK, and for how long. A player is AFK after `afk.minutes` without real input (keys, camera, chat, commands,
 * blocks, interacting, attacking, inventory clicks), or right away with /afk. Being pushed by water, riding a
 * minecart, pressure plates and fishing-rod casts are not input. AFK ticks per player are saved (lifetime, per world) to <world>/tnvtools/afk.json for the
 * site, which takes them off play time on the hours leaderboards.
 */
final class AfkTracker implements Listener {
    private static final Gson GSON = new Gson();
    private final TNVTools plugin;
    private final Path file;
    private final long limitMs;
    private final Map<UUID, Long> lastActive = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> afk = new ConcurrentHashMap<>();
    private final Map<String, Long> ticks = new TreeMap<>();  // uuid -> AFK ticks; main thread only
    /** afk.json was there but unreadable: don't overwrite it (that would wipe everyone's AFK time). */
    private boolean loadFailed;

    AfkTracker(TNVTools plugin, Path worldFolder, int minutes) {
        this.plugin = plugin;
        this.file = worldFolder.resolve("tnvtools").resolve("afk.json");
        this.limitMs = Math.max(1, minutes) * 60_000L;
        load();
    }

    private void load() {
        if (!Files.exists(file)) return;
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Map<String, Long> saved = GSON.fromJson(r, new TypeToken<Map<String, Long>>() {}.getType());
            if (saved != null) saved.forEach((k, v) -> { if (v != null && v > 0) ticks.put(k, v); });
        } catch (IOException | JsonParseException e) {
            loadFailed = true;
            plugin.getLogger().severe("Couldn't read " + file + ": AFK time isn't saved until it's fixed and the server restarts: " + e.getMessage());
        }
    }

    /** Write afk.json atomically (temp file + rename) so the site never reads half a file. */
    void save() {
        if (loadFailed) return;
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("afk.json.tmp");
            try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(ticks, w);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            plugin.getLogger().warning("Couldn't save " + file + ": " + e.getMessage());
        }
    }

    void start() {
        Bukkit.getOnlinePlayers().forEach(p -> lastActive.put(p.getUniqueId(), System.currentTimeMillis()));
        Bukkit.getScheduler().runTaskTimer(plugin, this::everySecond, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::save, 1200L, 1200L);
    }

    boolean isAfk(Player p) {
        return afk.getOrDefault(p.getUniqueId(), false);
    }

    private void everySecond() {
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            if (!isAfk(p) && now - lastActive.getOrDefault(id, now) >= limitMs) goAfk(p);
            if (isAfk(p)) ticks.merge(id.toString(), 20L, Long::sum);
        }
    }

    /** /afk: AFK now; any real input brings the player back. */
    void goAfk(Player p) {
        if (isAfk(p)) return;
        afk.put(p.getUniqueId(), true);
        p.playerListName(Component.text("[AFK] " + p.getName(), NamedTextColor.GRAY));
        p.sendMessage(Component.text("You're AFK: this time won't count on the hours leaderboards.", NamedTextColor.GRAY));
    }

    private void active(Player p) {
        lastActive.put(p.getUniqueId(), System.currentTimeMillis());
        if (!isAfk(p)) return;
        if (Bukkit.isPrimaryThread()) back(p);
        else Bukkit.getScheduler().runTask(plugin, () -> back(p));
    }

    private void back(Player p) {
        if (afk.remove(p.getUniqueId()) == null || !p.isOnline()) return;
        p.playerListName(null);
        p.sendMessage(Component.text("Welcome back.", NamedTextColor.GRAY));
    }

    // ---- what counts as being there
    @EventHandler(priority = EventPriority.MONITOR)
    public void onInput(PlayerInputEvent e) {
        Input i = e.getInput();
        if (i.isForward() || i.isBackward() || i.isLeft() || i.isRight() || i.isJump() || i.isSneak() || i.isSprint()) active(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location a = e.getFrom(), b = e.getTo();
        if (a.getYaw() != b.getYaw() || a.getPitch() != b.getPitch()) active(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChat(AsyncChatEvent e) { active(e.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        String m = e.getMessage().toLowerCase();
        if (!m.equals("/afk") && !m.startsWith("/afk ")) active(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBreak(BlockBreakEvent e) { active(e.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlace(BlockPlaceEvent e) { active(e.getPlayer()); }

    /**
     * Interacting counts, except what AFK farms do on their own: being pushed onto a pressure plate or tripwire
     * (PHYSICAL), and holding right-click with a fishing rod (the vanilla AFK fish farm re-casts by itself).
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() == Action.PHYSICAL) return;
        if (e.getItem() != null && e.getItem().getType() == Material.FISHING_ROD) return;
        active(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onAttack(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Player p) active(p);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClick(InventoryClickEvent e) {
        if (e.getWhoClicked() instanceof Player p) active(p);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        lastActive.put(e.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        lastActive.remove(id);
        afk.remove(id);
        save();
    }

    /** /tnvtools afk <player>: the AFK ticks counted for one player. */
    long afkTicks(UUID id) {
        return ticks.getOrDefault(id.toString(), 0L);
    }
}
