# TNVTools (AFK, chunk loaders), Claim all and Guide page: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Paper plugin TNVTools that tracks AFK time and provides craftable chunk loaders that also grow crops, plus a Claim all button, active-hours leaderboards and a /guide page with a 3D loader model.

**Architecture:** The plugin writes plain JSON into the world folder (`<world>/tnvtools/afk.json`, `loaders.json`) and the plugin folder (`plugins/TNVTools/site.json`); the FastAPI site only reads those files, never talks to the plugin. Active hours are a made-up stat `custom:tnv:active_play_time` added in `progress.read_totals`, so marks, boards and the hall of fame pick it up unchanged.

**Tech Stack:** Java 25 + paper-api 26.3.build.248-stable (Maven in a throwaway container, like DimLock); Python FastAPI + Jinja + vanilla JS; pytest via `docker build --target test web`.

**Spec:** `docs/superpowers/specs/2026-11-28-tnvtools-claim-all-design.md`

## Global Constraints

- Paper 26.3, `api-version: "26.3"`, built with a `build.sh` copied from `plugins-src/dimlock/build.sh` (maven:3.9-eclipse-temurin-25, shared `plugins-src/.m2`).
- Defaults: `afk.minutes: 5`, `loaders.per-player: 2`, `loaders.max-total: 20`, `loaders.radius: 1` (3×3 chunks).
- Recipe: obsidian corners, diamond sides, ender pearl centre → "Chunk Loader" (lodestone + PersistentDataContainer tag `tnvtools:loader`).
- Challenges and community goals keep `minecraft:play_time`; only the hours board, hall of fame and "Never logs off" use active hours.
- No kick and no public chat messages for AFK.
- Heading font sizes 16/32/48 px only, letter-spacing .0625em; web/app files chmod 644.
- New player POST routes need their own nginx `location =` block (POST only).
- Back up before deploying (`~/backups/<thing>_<YYYYMMDD-HHMMSS>`); tag `minecraft-web:rollback-20261128` before rebuilding.
- `/guide` gets no nav link until Task 7.

## Review Focus

1. A mark saved before launch lacks `custom:tnv:active_play_time`: this week's hours board must not jump to lifetime hours (test in Task 5).
2. `afk.json` missing, empty, half-written or with AFK > play_time: site still works, active never below 0 (tests in Task 5).
3. `site.json` missing (page built before the plugin is deployed): /api/guide returns the spec defaults (test in Task 1).
4. Claim all with one reward failing mid-way: earlier rewards stay claimed, the failed and later ones stay claimable, the response says which failed (test in Task 6).
5. Server restart / world swap: loaders re-ticketed from the new world's `loaders.json`, no leftover tickets from the old world (live check in Task 4).

---

### Task 1: Guide page with the 3D loader model (no nav link)

**Files:**
- Modify: `web/app/icons.py` (add `Icons.texture(name: str) -> bytes | None`)
- Create: `web/app/guide.py` (`guide_info(server: Path) -> dict`)
- Modify: `web/app/play.py` (routes `GET /api/texture/block/{name}.png`, `GET /api/guide`)
- Modify: `web/app/main.py` (`GET /guide` → `page(..., "guide.html", "guide")`)
- Create: `web/app/templates/guide.html`, `web/app/static/guide.js`; Modify: `web/app/static/site.css`
- Test: `web/tests/test_guide.py`

**Interfaces:**
- Produces: `TEXTURES = {"lodestone_top", "lodestone_side"}` allowlist; `guide_info()` → `{"recipe": [9 item ids or None, row-major], "result": "lodestone", "per_player": int, "max_total": int, "radius": int, "afk_minutes": int}` read from `plugins/TNVTools/site.json`, falling back to `DEFAULTS` (spec values; recipe `["obsidian","diamond","obsidian","diamond","ender_pearl","diamond","obsidian","diamond","obsidian"]`).
- Consumes (Task 4 writes it): `plugins/TNVTools/site.json` with the same keys.

- [ ] **Step 1: Write failing tests** in `web/tests/test_guide.py`:
  - `test_guide_defaults_without_plugin(tmp_path)`: `guide_info(tmp_path) == DEFAULTS`, `DEFAULTS["per_player"] == 2`, `DEFAULTS["recipe"][4] == "ender_pearl"`.
  - `test_guide_reads_site_json(tmp_path)`: writes `{"per_player": 3}` → result has `per_player == 3` and the default recipe.
  - `test_guide_bad_site_json(tmp_path)`: file contains `{oops` → returns DEFAULTS.
  - `test_texture_allowlist`: `Icons(tmp_path).texture("../../x")` and `.texture("stone")` are None (not in TEXTURES); the route returns 404 for them.
- [ ] **Step 2: Run** `docker build --target test web` → new tests FAIL.
- [ ] **Step 3: Implement** `guide_info` (merge only known keys, ints validated), `Icons.texture` (reuse `_jar()` / `_texture()` for `block/<name>`, return PNG bytes, first frame), the two routes (Cache-Control like `/api/icon`), the `/guide` page route.
- [ ] **Step 4: Build the page.** `guide.html` extends base.html: h1 "Server features"; sections "Chunk loaders" (3D model, recipe grid, what works / what doesn't, limits, `/loaders`), "Going AFK" (5 min rule, what counts as input, tab tag, hours boards only), "Claim all" (one line). `guide.js`: a CSS-3D cube (6 faces, `image-rendering: pixelated`, top/bottom `lodestone_top`, sides `lodestone_side`) spinning ~20 s/turn, pointer-drag to rotate, no animation under `prefers-reduced-motion`; beneath it a 3×3 dashed chunk grid with the centre chunk marked. Recipe grid reuses the inventory slot markup from `items.js` (`slotsFor`) with `/api/icon/<item>.png`, filled from `/api/guide`; limit numbers in the text come from `/api/guide`.
- [ ] **Step 5: Run tests** → PASS. `chmod 644` new files.
- [ ] **Step 6: Deploy the site only** (tag rollback image, `docker compose up -d --build web`), open /guide in headless Chromium at 1280 and 390 px wide: cube renders with textures, recipe shows 9 slots, no horizontal scroll, heading digits crisp. Show Tamair the screenshots and the URL.
- [ ] **Step 7: Commit** `Guide page: loader model, recipe, AFK and Claim all help`.

### Task 2: Spike: does random ticking work on 26.3?

**Files:** Create: `plugins-src/tnvtools/` (pom.xml, build.sh, plugin.yml, `uk/tamairnv/tnvtools/TNVTools.java`) with only a `/tnvtools ticktest <chunkX> <chunkZ>` admin command.

- [ ] **Step 1:** Check the paper-api 26.3 jar has a block random-tick method (`unzip -p` the jar from `.m2` and `javap` `org.bukkit.block.Block`; look for `randomTick`). If absent, look for an alternative in `World`/`Chunk`; if none, STOP and report to Tamair.
- [ ] **Step 2:** Implement `ticktest`: add a plugin chunk ticket on the chunk, then for 600 ticks random-tick 3 random blocks per 16³ section (`gamerule randomTickSpeed`), only if no player within 128 blocks.
- [ ] **Step 3:** On the test world: plant a 9×9 wheat field with water at a spot far from spawn, `/tnvtools ticktest`, teleport away >200 blocks (or log off and use the console). After ~5 min, check growth with `data get block` or by going back. Expected: most wheat at age ≥4. Then repeat without the plugin ticks (ticket only): expected no growth. Note spark tick time while running.
- [ ] **Step 4:** Write the result (works / doesn't, MSPT cost) into the plan's Task 4 notes and tell Tamair. Commit the skeleton.

### Task 3: TNVTools AFK

**Files:**
- Create: `plugins-src/tnvtools/src/main/java/uk/tamairnv/tnvtools/AfkTracker.java`
- Modify: `TNVTools.java`, `plugin.yml` (command `afk`, permission `tnvtools.admin` default op), `config.yml` (`afk.minutes: 5`)

**Interfaces:**
- Produces: `<world>/tnvtools/afk.json` = `{"<uuid with dashes>": <afk ticks, long>}` (lifetime for that world, main overworld folder), written atomically (temp file + rename) every 60 s, on quit and on disable.

- [ ] **Step 1: Implement `AfkTracker`**: per online player, `lastActive` tick and `afk` flag. Activity events: `PlayerInputEvent` (any of forward/back/left/right/jump/sneak/sprint pressed), `PlayerMoveEvent` where yaw or pitch changed, `AsyncChatEvent`, `PlayerCommandPreprocessEvent` (except `/afk` itself), `BlockBreakEvent`, `BlockPlaceEvent`, `PlayerInteractEvent`, `EntityDamageByEntityEvent` (damager is the player), `InventoryClickEvent`. A 20-tick timer marks AFK after `afk.minutes`, and adds 20 ticks to the player's AFK count each second they are AFK. `/afk` marks AFK now (toggles off on next activity).
- [ ] **Step 2: Show it:** on AFK, `playerListName` = grey `[AFK] ` + name; private message `You're AFK: this time won't count on the hours leaderboards.`; on return, restore the name and send `Welcome back.` Nothing else.
- [ ] **Step 3: Build** with `plugins-src/tnvtools/build.sh` → `target/TNVTools-1.0.0.jar`.
- [ ] **Step 4: Live test** on the test world (copy jar into server plugins/, `scripts/mc restart` when nobody is on): stand still 5 min → tag + message; step into a water stream → still AFK; turn the camera → back. `afk.json` has a growing number for the player. Restart keeps the number.
- [ ] **Step 5: Commit** `TNVTools: AFK tracking`.

### Task 4: TNVTools chunk loaders

**Files:**
- Create: `plugins-src/tnvtools/src/main/java/uk/tamairnv/tnvtools/Loaders.java` (registry, events, tickets, random ticks), `LoaderCommand.java`
- Modify: `TNVTools.java`, `plugin.yml` (command `loaders`), `config.yml` (`loaders.per-player: 2`, `loaders.max-total: 20`, `loaders.radius: 1`)

**Interfaces:**
- Consumes: the random-tick method proved in Task 2.
- Produces: `<world>/tnvtools/loaders.json` = `[{"id": int, "world": str, "x": int, "y": int, "z": int, "owner": "<uuid>", "owner_name": str, "placed": <epoch s>}]`; `plugins/TNVTools/site.json` = Task 1's keys, written on enable from config.

- [ ] **Step 1: Item + recipe:** `ShapedRecipe` key `tnvtools:chunk_loader`, shape `ODO/DPD/ODO` (O obsidian, D diamond, P ender pearl), result lodestone named "Chunk Loader" (aqua, not italic), lore "Keeps a 3×3 chunk area running.", PDC `tnvtools:loader` = 1.
- [ ] **Step 2: Place/break:** `BlockPlaceEvent` with the tagged item → refuse with a message if the owner has `per-player` loaders or the server has `max-total`; else register, add tickets, save. `BlockBreakEvent` on a registered block → only owner or `tnvtools.admin`; cancel the vanilla drop, drop the Chunk Loader item, unregister, remove tickets, save. Protect from `BlockExplodeEvent`/`EntityExplodeEvent` (remove from the block list) and `BlockPistonExtend/RetractEvent` (cancel).
- [ ] **Step 3: Tickets:** `addPluginChunkTicket` on every chunk within `radius`; on enable re-add from `loaders.json`; on disable remove all plugin tickets. Two loaders sharing chunks: remove a ticket only when no other loader covers that chunk.
- [ ] **Step 4: Random ticks:** each tick, for each covered chunk that is loaded and has no player within 128 blocks of its centre (horizontal), random-tick `randomTickSpeed` random blocks per section between world min and max height, as in Task 2.
- [ ] **Step 5: Commands:** `/loaders` → your loaders with id and coordinates and "N of M used"; admin `/loaders all`, `/loaders remove <id>` (unregister + set block to air, no drop).
- [ ] **Step 6: Build and live test** on the test world: craft (recipe book shows it), place 2, third refused; other player can't break; break gives the item back; wheat grows with nobody near; creeper next to it doesn't remove it; restart → `/loaders` still lists them and the area is still loaded; swap to another world slot and back → only that world's loaders are ticketed (`/forceload query` doesn't show plugin tickets, so check with a hopper clock or spark). `site.json` exists. MSPT with 2 loaders noted.
- [ ] **Step 7: Commit** `TNVTools: chunk loaders`.

### Task 5: Active hours on the site

**Files:**
- Modify: `web/app/progress.py` (`ACTIVE_KEY`, `read_totals`, `delta`), `web/app/engine.py:37` (`BOARDS["hours"]`), `web/app/stats.py` (`player`, `awards`), `web/app/static/` players page script (AFK note)
- Test: `web/tests/test_progress.py`, `web/tests/test_stats.py`, `web/tests/test_engine.py`

**Interfaces:**
- Produces: `progress.ACTIVE_KEY = "custom:tnv:active_play_time"`; `progress.read_afk(server: Path, world: str = "world") -> dict[str, int]` (uuid → ticks; {} on any error; keys normalised to the stats file stem format); `read_totals` adds `ACTIVE_KEY = max(0, play_time − afk)` to every player; `stats.player()` adds `"active_hours"` and `"afk_hours"` (0.1 h).
- Consumes: Task 3's `afk.json`.

- [ ] **Step 1: Failing tests:**
  - `test_active_time_subtracts_afk`: play_time 144000, afk 72000 → `totals[u][ACTIVE_KEY] == 72000`.
  - `test_active_time_no_afk_file`: no file → equals play_time.
  - `test_active_never_negative`: afk 999999 > play_time → 0.
  - `test_bad_afk_json`: `{oops` → equals play_time, no exception.
  - `test_old_mark_uses_play_time`: now `{play_time: 100, ACTIVE_KEY: 90}`, mark `{play_time: 60}` (no ACTIVE_KEY) → `delta(...)[ACTIVE_KEY] == 30`.
  - `test_hours_board_uses_active`: engine week board for two players, one with AFK, ranks by active hours.
  - `test_never_logs_off_uses_active`: `stats.awards` picks the player with more active hours, not more total.
- [ ] **Step 2: Run** `docker build --target test web` → FAIL.
- [ ] **Step 3: Implement.** In `delta`, a missing `ACTIVE_KEY` in a non-empty mark falls back to the mark's `custom:minecraft:play_time`. `BOARDS["hours"] = ({"cat": "custom", "keys": ["tnv:active_play_time"]}, 72000)`. Players page: hours stay total, plus muted `(X h AFK)` when `afk_hours > 0`.
- [ ] **Step 4: Run tests** → PASS (whole suite: challenges that use `minecraft:play_time` unchanged).
- [ ] **Step 5: Commit** `Hours leaderboards count active time (AFK from TNVTools)`.

### Task 6: Claim all

**Files:**
- Modify: `web/app/rewards.py` (`Claims.claim_all`), `web/app/play.py` (`POST /api/claim-all`), `web/nginx/default.conf`, `web/app/static/challenges.js`, `web/app/templates/challenges.html`
- Test: `web/tests/test_rewards.py`, `web/tests/test_challenges_api.py`

**Interfaces:**
- Produces: `Claims.claim_all(email: str, now: float) -> {"claimed": [{"key": str, "given": list}], "failed": {"key": str, "error": str} | None, "name": str}`; raises `ClaimError` only when nothing could start (not linked / bad name / nothing to claim: "Nothing to claim right now.").

- [ ] **Step 1: Failing tests:**
  - `test_claim_all_claims_everything`: 3 claimable → 3 in `claimed`, `claimable()` now empty, 3 audit lines.
  - `test_claim_all_stops_at_failure`: fake query refuses the 2nd give → `claimed` has 1, `failed.key` is the 2nd, the 2nd and 3rd still in `claimable()`.
  - `test_claim_all_order`: dailies (earliest expiry) before weeklies before goals (`expires None` last).
  - `test_claim_all_nothing`: raises ClaimError "Nothing to claim right now."
  - API: `POST /api/claim-all` needs same-origin, returns 200 with the dict; 400 with the ClaimError text.
- [ ] **Step 2: Run** → FAIL.
- [ ] **Step 3: Implement** `claim_all` as a loop over `claimable()` sorted by `(expires is None, expires)` calling `claim()`; the route mirrors `/claim`. nginx: copy the `location = /api/claim` block as `location = /api/claim-all`.
- [ ] **Step 4: UI:** in the Rewards waiting box, a primary "Claim all (N)" button above the list when N ≥ 2, disabled with the same title as single buttons while offline, busy state while running; one toast `Claimed N rewards: <itemsText of all given>. Check your inventory!`, or on failure `Claimed N, then: <error>`; then `refresh(true)`.
- [ ] **Step 5: Run tests** → PASS. **Commit** `Claim all button`.

### Task 7: Deploy and launch

- [ ] **Step 1: Back up:** `tar czf ~/backups/minecraft_$(date +%Y%m%d-%H%M%S).tgz -C /home/tnv minecraft`, copy of `.env`, `docker tag minecraft-web minecraft-web:rollback-20261128b`.
- [ ] **Step 2:** Copy `TNVTools-1.0.0.jar` into the server's plugins/, restart Paper when nobody is online (`scripts/mc restart`), check the log for TNVTools enabled and Crafty schedule.log "Loaded schedules".
- [ ] **Step 3:** Add the Guide link to the nav in base.html; `docker compose up -d --build web` and `docker compose up -d --force-recreate proxy`.
- [ ] **Step 4: Verify:** `curl -s localhost:8106/healthz`; POST /api/claim-all through nginx is not 403 (without login → 401/403 from the app, not nginx's page); /guide shows site.json values; `smoke-test` has no new FAIL.
- [ ] **Step 5: Docs:** README (TNVTools section: commands, config, files, rebuild), AGENT.md (containers/gotchas + "where we left off" line), infra note `apps/minecraft` via `edit_note`. Commit `Launch TNVTools, Claim all, Guide`.
