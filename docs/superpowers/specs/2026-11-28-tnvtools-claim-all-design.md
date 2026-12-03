# TNVTools plugin (AFK + chunk loaders) and Claim all: design

Date: 2026-11-28. Status: draft, waiting for Tamair's approval.

## Why

- **Claim all:** each reward has its own Claim button, and each click waits for the game and a page refresh, so claiming several is slow.
- **AFK:** players want to sit at a farm without their hours on the leaderboards shooting up. Only the leaderboards matter (Tamair, 2026-11-28): nobody gets kicked, and the "Play for X hours" challenges keep counting total time.
- **Chunk loaders:** players want farms to keep running when nobody is near, without client mods.

## Goals

1. One "Claim all" button on the Challenges page that claims every waiting reward in one go.
2. The game knows who is AFK; the site's hours leaderboards use **active hours** = play time minus AFK time.
3. Players can craft and place a chunk loader that keeps a 3×3 chunk area running, crops included.
4. Nothing needed on the client: vanilla clients and the existing modpack both work.

## Non-goals

- No AFK kick, no AFK announcements in chat.
- Challenges and community goals don't change (they keep using `minecraft:play_time`).
- No natural mob spawning in loader chunks (see Constraints); no website page to manage loaders in v1.

## Anti-goals (a failure even if it works)

- Normal players marked AFK while they're playing (building, mining, standing still reading chat).
- Water-stream / minecart / piston "anti-AFK" contraptions counting as active.
- Chunk loaders making the server lag for everyone, or a world swap mixing one world's AFK or loader data into another.
- This week's board suddenly showing lifetime active hours the day it ships.

## Constraints

- Paper 26.3 (paper-api 26.3.build.248-stable), Java 25, built in a throwaway Maven container like DimLock (`plugins-src/dimlock/build.sh`).
- Vanilla rule: random ticks (crop, sapling, cane growth) and natural mob spawning only happen in chunks within 128 blocks of a player. Keeping a chunk loaded runs redstone, hoppers, furnaces, entities, villagers; it doesn't grow crops or spawn mobs. The plugin does the random ticks itself; mob spawning stays vanilla (and spawners need a player within 16 blocks anyway).
- The site reads game stats from the world's `stats/*.json`, compared against saved "marks" (season, day, week) in progress.py. Boards: engine.BOARDS; the hours board is `custom:minecraft:play_time` / 72000.
- nginx lets only GET/HEAD through except `/admin/api/` and `= /api/claim`: a new POST route needs its own location block.
- web/app files chmod 644.

## Approaches considered

1. **Our own plugin, TNVTools, for AFK + chunk loaders** (picked by Tamair). Same build and deploy as DimLock, writes data in a form the site reads, can random-tick loader chunks, and we fix it ourselves when 26.4 lands.
2. Plugins someone else made (EssentialsX AFK + a chunk-loader plugin from Modrinth). Less code, but they may lag behind new Minecraft versions (CoreProtect has no 26.3 release), their AFK data isn't in a form the site reads, and they don't random-tick crops.
3. Vanilla ender-pearl loaders + our own AFK plugin. Nothing to build for loaders, but pearl loaders only load a small area and don't grow crops.

## Design

### 1. Claim all (website only)

- `POST /api/claim-all` (logged-in, linked player, must be online like single claims): runs `Claims.claim` for each claimable key in order (oldest expiry first), stops at the first failure, returns `{claimed: [{key, given}], failed: {key, error} | null}`.
- Challenges page: a "Claim all (N)" button at the top of the "Rewards waiting" box, shown when 2+ rewards are waiting, greyed out like the others while the player isn't in game. One toast: "Claimed 6 rewards: 12 diamond, 32 golden carrot, …", or what worked plus the error.
- nginx: `location = /api/claim-all` (POST only), same as /api/claim. Apply with `docker compose up -d --force-recreate proxy`.
- Full inventory isn't a problem: `/give` drops what doesn't fit at the player's feet.
- Audit: each claim is logged as now (one line per reward).

### 2. TNVTools: AFK

- **Who is AFK:** a player becomes AFK after **5 minutes** (config `afk.minutes`) without real input, or right away with `/afk`. Real input: WASD/jump/sneak (Paper `PlayerInputEvent`, so being pushed by water or ridden in a minecart doesn't count), turning the camera, chat, commands, breaking/placing blocks, interacting, attacking, inventory clicks. Any of those ends AFK.
- **Shown in game:** tab list name in grey with an `[AFK]` prefix. A private message to the player on the way in and out ("You're AFK: this time won't count on the hours leaderboards"). Nothing in public chat.
- **Counted:** AFK ticks per player UUID, lifetime for this world, saved to `<world>/tnvtools/afk.json` (`{"<uuid>": <ticks>}`) every 60 s and on quit/shutdown. Kept in the world folder so world swaps keep each world's numbers with its stats.
- **On the site:** `progress.read_totals` adds a made-up stat `custom:tnv:active_play_time` = `minecraft:play_time` − AFK ticks (never below 0) for each player. The hours board in engine.BOARDS, the hall of fame, and the "Never logs off" award use it. Its name ends in `play_time`, so the existing hours scaling applies.
- **Old marks:** marks saved before this ship have no `tnv:active_play_time`. When a mark is missing the key, the mark's value is taken as that mark's `minecraft:play_time` (AFK assumed 0 before the plugin existed), so this week's board doesn't jump.
- **Player list / profile:** hours shown stay total; a small "(X h AFK)" next to them when AFK time > 0. My call, so players can see why they rank lower.

### 3. TNVTools: chunk loaders

- **Item:** "Chunk Loader", a lodestone with a custom name and a hidden tag. Shaped recipe (config): obsidian corners, diamond on the sides, ender pearl in the middle. Nothing from the Nether, since the Nether is locked. A plain lodestone does nothing.
- **Place:** registers the loader if the owner is under their limit (**2 per player**, config `loaders.per-player`; server cap `loaders.max-total` 20); otherwise the placement is cancelled with a message. Breaking it (owner or admin; others are refused) drops the Chunk Loader item back and frees the slot. Explosions and pistons can't destroy or move it.
- **What it does:** a plugin chunk ticket (`Chunk.addPluginChunkTicket`) on the 3×3 chunks around it (config `loaders.radius` 1), so the area stays fully running. Always on, owner online or not.
- **Crops:** every tick, for each loader chunk with no player within 128 blocks, the plugin random-ticks `randomTickSpeed` (game rule, default 3) random blocks per 16×16×16 section, like vanilla, using Paper's block random-tick API. Chunks with a player nearby are skipped (vanilla already ticks them). **Must be proved on 26.3 before the rest is built (first task).** If the API isn't there or doesn't work, stop and come back to Tamair.
- **Saved:** `<world>/tnvtools/loaders.json` (location, owner UUID, owner name, placed at). Tickets are re-added at startup.
- **Commands:** `/loaders` lists your loaders with coordinates; admins: `/loaders all`, `/loaders remove <id>` (drops nothing, frees the slot).
- **Load:** 20 loaders × 9 chunks = 180 chunks at most. The server has 14 cores; spark is installed to check tick time after launch.

### 4. Guide page on the website (Tamair, 2026-11-28)

- New page `/guide` ("Server features"), same look as the other pages (base.html, Minecraft heading font at 16/32/48 px, .0625em spacing). Sections: Chunk loaders, AFK, Claim all.
- **Loader model:** a 3D lodestone made with CSS 3D transforms (like figure.js does skins), textured with `lodestone_top` / `lodestone_side` from the client jar, pixelated. It turns slowly on its own and can be dragged to spin; it stays still with reduced motion. A dashed outline of the 3×3 chunk area underneath shows what it covers. New route `/api/texture/block/<name>.png`, limited to a short list of allowed names, read from the same jar as icons.py.
- **Recipe:** a 3×3 crafting grid built from the existing `/api/icon/<item>.png` slots (obsidian, diamond, ender pearl) with an arrow to the Chunk Loader, read from the plugin's settings so the page can't disagree with the game.
- **Text:** what loaders do and don't do (crops yes, natural mob spawns no), the limits, `/loaders`; how AFK works, what counts as input, that AFK time doesn't count on the hours boards; Claim all in one line.
- **When it goes live:** the page is built first, so Tamair can look at it at /guide, but it only gets a nav link once the plugin is live. My call, so players aren't told about things that aren't in the game yet.

## Left to the builder

- Package layout, config file format, exact recipe class names, how the tab prefix is set (Adventure `playerListName`).
- Unit tests for the site parts (claim-all endpoint, active-hours stat, old-mark fallback) in web/tests, as for the existing features. The plugin is tested live on the test world (AFK in/out, a loader growing wheat with nobody near, limits, restart keeps loaders).
- README and AGENT.md updates, rollback image tag for minecraft-web, backup before deploying.
