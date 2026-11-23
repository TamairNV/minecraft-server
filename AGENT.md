# TNV SMP (Minecraft): AGENT.md

> Read this first. It's the human-curated fact sheet for this project on TNV-server. Keep it true: fix any fact you find wrong.
> Learned memory lives in OpenWolf's `.wolf/` (`.wolf/cerebrum.md` = decisions and preferences, `.wolf/STATUS.md` = session handoff, `.wolf/buglog.json` = bugs; AGENT.md holds the facts, .wolf holds what agents learned). Server-wide: `~/AGENT.md` (index of every project), `~/.claude/CLAUDE.md`, and infra notes (`read_note("apps/minecraft")` with the tnv-server MCP tools, or `~/infra/notes/apps/minecraft.md`).
> **Before you finish a session, update "Current state / where we left off" at the bottom** (date, what changed, what's next).

## Purpose

Paper Minecraft server run by Crafty Controller, plus a login-only website (mc.tamairnv.co.uk) with status, whitelist with 3D skins, BlueMap world map, client modpack and an admin area (console, backups, whitelist, world swap, server settings and borders, Nether/End lock, Chunky pre-generation). Currently a TEST WORLD on Paper 26.3 until 26.4 ships. Full details in README.md.

## Where it lives

| | |
|---|---|
| URL | https://mc.tamairnv.co.uk (game: MC_PUBLIC_ADDRESS, port 25565) |
| Login | Cloudflare Access on the whole site, panel card `mc` (roles user, admin); /admin needs admin |
| Folder | `~/minecraft` |
| Repo | TamairNV/minecraft-server (public: scan before pushing) |
| Branch state | Work on branch `stats-challenges` (2026-11-11), deployed; `main` is ahead of GitHub (not pushed). The server has no push credentials: push from the Mac by fetching over ssh |

## Run, deploy, roll back

- `cd ~/minecraft && docker compose up -d --build`. nginx config changes need `docker compose up -d --force-recreate proxy`.
- Console: `~/minecraft/scripts/mc` (e.g. `scripts/mc restart`).
- Update Paper when 26.4 is out (Tamair decides when): `scripts/update-server.sh 26.4`, then swap to a new world at /admin and rebuild the modpack once.
- Back up first: `tar czf ~/backups/minecraft_$(date +%Y%m%d-%H%M%S).tgz -C /home/tnv minecraft` (plus a copy of `.env`). For a Docker app also tag the running image: `docker tag <image> <image>:rollback-<date>`, then roll back by re-tagging it and `docker compose up -d --no-build`, or by restoring the tarball.

## Ports and binds

- 0.0.0.0:25565/tcp (game), 0.0.0.0:24454/udp (voice chat), 0.0.0.0:8444 (Crafty UI): all deliberately open.
- 127.0.0.1:8105 (BlueMap), 127.0.0.1:8106 (site via minecraft-proxy).

## Containers and processes

- `minecraft-crafty` (Crafty 4.11 + Paper + BlueMap, mem 14g, cpus 14, cgroup slice minecraft.slice), `minecraft-web` (FastAPI site, on access-net), `minecraft-proxy` (nginx, asks the app /authz before serving the map).
- `minecraft-playit` (playit.gg agent, host network, outbound only): public IPv4 way in for players, molecule-phases.tun.ply.gg port 46157 -> 127.0.0.1:25565. Every player then shows the same source address, so IP bans mean nothing.

## Data

- `crafty/` (config, servers, logs). World slots in crafty/servers/<id>/worlds/slots. Backups every 6 h, keeping 28, on /mnt/fpv2tb/minecraft-backups. `web-data/` (skins cache, modpack builds). Crafty DB crafty/config/db/crafty.sqlite.

## Secrets (names only, never values)

- `.env`: CRAFTY_ADMIN_USER, CRAFTY_ADMIN_PASSWORD, CRAFTY_SERVER_ID, MC_PUBLIC_ADDRESS, ACCESS_SITE, CF_TEAM_DOMAIN, CF_AUD, ACCESS_LOWEST_ROLE, CRAFTY_WEB_USER, CRAFTY_WEB_PASSWORD, CRAFTY_BACKUP_ID, PLAYIT_SECRET_KEY (playit.gg agent key; Tamair pasted it into a Claude chat on 2026-11-17, so rotate it in the playit account if that matters).

## Depends on

- access-panel (roles).
- Tunnel `house`.
- /mnt/fpv2tb for backups.

## Health check

- `curl -s localhost:8106/healthz`; after any Crafty start check schedule.log says 'Loaded schedules'.
- Smoke-test site: `mc` (a stopped game server is only a WARN).
- After any change run `smoke-test` (and `smoke-test --tests` if you touched access-panel or house-finder). Don't finish with a new FAIL.

## Gotchas

- Crafty 4.11 scheduler crash: users with emails make refresh_gravatar lock the DB; blank emails on new Crafty users (default@example.com) or backups silently stop.
- Crafty schedules need command=backup_server or they do nothing.
- CoreProtect is off (no 26.3 release). DHSupport is a 0.15.0-SNAPSHOT build; replace with 0.15.0 when released.
- nginx (web/nginx/default.conf) only lets GET/HEAD through, except /admin/api/ and /api/claim. A new player-facing POST route needs its own location block or it gets nginx's 403 (app tests don't go through nginx). Apply with `docker compose up -d --force-recreate proxy`.
- Files in web/app must be chmod 644 (app runs as uid 1000 and hashes every static file at startup).
- Sharing over Tailscale must restrict autogroup:shared to 25565/24454, or a share reaches every 0.0.0.0 service.

## Current state / where we left off

Agents: add a dated line here at the end of every session, newest last, and trim old lines once they stop mattering.

- 2026-11-08: AGENT.md created from the code, compose files and infra notes (server map work).
- 2026-11-08: added Admin tabs Server settings (server.properties form, live/restart tags, per-dimension world borders) and Pre-generate (Chunky per dimension with progress). Code in web/app/settings.py and pregen.py, tests in web/tests/test_settings.py. Web image before this tagged minecraft-web:rollback-20261108. Committed as ebf705b and 092e931.
- 2026-11-08: map cache fix in web/nginx/default.conf (BlueMap's day-long cache on empty 204 tiles hid newly rendered areas) and BlueMap status + Render map button on the Pre-generate tab. Rollback image minecraft-web:rollback-20261108b.
- 2026-11-10: blanked the Crafty system user email (DB backup ~/backups/crafty.sqlite.20261110-190346). Added scripts/backup-drive-guard.sh (Tamair runs with sudo) so a missing 2TB drive makes backups fail instead of filling the main disk.
- 2026-11-11: Nether/End lock: own Paper plugin DimLock (plugins-src/dimlock, jar in server plugins/) plus a Dimensions card on Admin > Server settings (web/app/dimensions.py, tests web/tests/test_dimensions.py). Both dimensions locked now; Tamair unlocks from the site. Rollback image minecraft-web:rollback-20261111, backup ~/backups/minecraft_20261111-131251.tgz. Committed on local main; push from the Mac.
- 2026-11-11: Admin > System: htop-style per-thread CPU meters and a real Minecraft CPU card (100% = one thread), every 1.5 s (web/app/cpu.py, tests web/tests/test_cpu.py). crafty now runs with cgroup_parent minecraft.slice and web mounts /sys/fs/cgroup read-only; Crafty's CPU stat was the 0% bug (it samples badly). Rollback images minecraft-web:rollback-20261111b, compose backup ~/backups/minecraft-compose.yml_20261111-*. Uncommitted: this and the TNV SMP rename.
- 2026-11-11: Challenges, claimable rewards, weekly boards, hall of fame, community goals, season awards and an admin Challenges tab (branch stats-challenges; spec/plan in docs/superpowers). web mounts ~/mc-onboard/data read-only (ONBOARD_DB). Reviewed by a fresh reviewer; fixes in 001b832. Rollback: minecraft-web:rollback-20261111c, ~/backups/minecraft-web-data_20261111-142943.tgz. Next: Tamair links his own email on the Challenges tab and tries Test reward in game; deferred minors are in the session summary.
- 2026-11-11: Claim buttons grey out while the player isn't in game (server list ping, 10 s cache) and rewards show item pictures from the BlueMap client jar (web/app/icons.py, /api/icon/<item>.png; chest has none). Test data added for RadioactiveAnt7 (manual link, swapped challenges, lowered marks): clear it with Reset on the Challenges tab. Rollback image minecraft-web:rollback-20261111d. Commit f1b4a6c.
- 2026-11-11: rewards now show as inventory slots (count in the corner, game-style tooltip); blocks are drawn as shaded isometric cubes from the client jar's models, chests from the entity texture (web/app/icons.py, needs Pillow, added to requirements). Rollback image minecraft-web:rollback-20261111e.
- 2026-11-11: enchantment glint on enchanted rewards (CSS mask over the icon, still with reduced motion); README Challenges section now covers greyed Claim buttons and reward pictures. Commit ca08db4. Test data for RadioactiveAnt7 still in place until Tamair presses Reset.
- 2026-11-11: claims failed in production with "something went wrong": nginx denied every POST outside /admin/api/. Added `location = /api/claim` (POST only). Backup ~/backups/minecraft-nginx-default.conf_*.
- 2026-11-16: the server has a public IPv6 address and players can use smp.tamairnv.co.uk (DNS-only AAAA, IPv6 only; mc.tamairnv.co.uk stays the website). scripts/smp-ddns.sh (tnv cron, every 5 min) keeps the record on the current eno1 address; state and log in data/ddns (gitignored). Uncommitted: the script and .gitignore. Next: Tamair adds the router IPv6 firewall rule for TCP 25565 (and UDP 24454 for voice); if the prefix ever changes, the router rule needs the new address too. Details: infra notes `machine` and `apps/minecraft`.
- 2026-11-17: added the playit.gg agent as compose service `playit` (container minecraft-playit) because friends on IPv4-only networks can't use the IPv6 address; tested with a status ping through molecule-phases.tun.ply.gg:46157. scripts/ping.py fails through playit (its edge resets the protocol -1 handshake), so test with a real protocol number. Compose backup ~/backups/minecraft-compose.yml_20261117-001149. Uncommitted. Next: Tamair decides whether smp.tamairnv.co.uk gets an SRV record to the playit address.
- 2026-11-17: game address is now mc.tamairnv.co.uk: SRV record _minecraft._tcp.mc -> molecule-phases.tun.ply.gg:46157 (playit). The website record for mc is untouched. playit resets a handshake that carries any hostname other than its own; the vanilla client sends the SRV target so it should be fine, but Tamair has not yet confirmed a real join by that name. smp.tamairnv.co.uk (IPv6 AAAA + scripts/smp-ddns.sh cron) still exists as a direct route. MC_PUBLIC_ADDRESS in .env is empty; set it to mc.tamairnv.co.uk if the site should show the address.
- 2026-11-17: Players now join via the friend's reverse proxy (server.tamairnv.co.uk -> WireGuard wg0, this server 10.100.0.2; infra note `wireguard`). playit.gg container stopped at Tamair's request (was failing); SRV for mc.tamairnv.co.uk still points at playit, pending Tamair's DNS decision.
- 2026-11-17: bot load test through the friend's proxy (infra note `wireguard`): chunk loading ~4x slower than direct, limited per connection by lag + packet loss between the two ISPs. Server was briefly on a vanilla 26.1.2 jar with a throwaway world (online-mode off) for the test; everything restored from ~/backups/minecraft-loadtest_*, test world in ~/_attic/20261117. Next: BBR congestion control for the crafty container (needs sudo modprobe tcp_bbr).
- 2026-11-17: Admin > Network tab: netmon + netmon-sockets compose services (netmon/netmon.py) and web/app/network.py; tunnel, public join route, per-player ss stats, alerts, 7-day history in volume netmon-history. Commit ac7b888; stats-challenges pushed to GitHub (draft PR #1, main was 24 behind). Proxy UPnP forwards expire ~23 h after being made, and the renewal timer for mini-nixos is waiting on Tamair to push it (infra note wireguard).
- 2026-11-18: DNS: deleted AAAA smp.tamairnv.co.uk and removed scripts/smp-ddns.sh from tnv crontab (script kept, unused; crontab backup ~/backups/crontab_20261118-091508). SRV _minecraft._tcp.mc.tamairnv.co.uk now -> server.tamairnv.co.uk:25565 (friend proxy + WireGuard), was playit; record backups ~/backups/cf-dns-*_20261118-091521.json. Players type mc.tamairnv.co.uk in game; website unchanged.
- 2026-11-18: Admin > Network: Stress test panel (web/app/stress.py, POST/GET /admin/api/network/stress, tests web/tests/test_stress.py): N parallel real handshake+status+ping exchanges for up to 60 s, via server.tamairnv.co.uk (proxy) or crafty (direct); one at a time, max 50 connections, audited. First run: direct 3000/s 0% fail; proxy 49/s, 2% timeouts, connect p50 81 ms. Packets are small, so it does not show MTU effects. Rollback image minecraft-web:rollback-20261118. Path MTU between the homes is 1500, so the best WireGuard MTU is 1440 (IPv4 endpoint, 60 B overhead); tunnel still at 1420.
- 2026-11-18: stress test now paces new connections (default 20/s, 0 = unlimited). Unpaced runs got blocked: after ~300 new connections in ~3 s from one address, the friend's side (their router or mini-nixos firewall, not ours: our router took 1000+ in 8 s) drops new SYNs before WireGuard for ~20 s. Real players use one connection, so it does not affect play. At 20/s for 20 s: 399/399 ok, connect p50 79 ms, max 171 ms. Tunnel MTU now 1440 on this side (MSS 1400); mini-nixos still to match.
- 2026-11-18: Smart tuning live (Admin > Network): web/app/autotune.py lowers view distance (DimLock 1.1.0 /viewdist, live) and DHSupport request limits (/dhs config set, live) when the friend's upload is busy, raises them when quiet; panel shows level, live values read from the game, meter, settings, change log. iperf3 showed the friend's upload (~19 Mbit/s) is the real bottleneck, not loss. DimLock 1.0.0 jar in ~/_attic/20261118. Rollback image minecraft-web:rollback-20261118b. Commit 74f6aa9. Not yet seen stepping under real load (unit tests + live command tests only).
- 2026-11-18: copied the old pre-Crafty server's worlds (~/Desktop/MCServer, left untouched) into world slots: big-cube-world (bigCubeWorld, 26.2 RC2), old-server-world (world, 26.2 RC2), old-world-1 / old-world-2 (world_old, world_old_2, 1.21.8, old DIM-1/region layout). All older than live 26.3, so Paper upgrades them on first start. No BlueMap data in these slots, so the map re-renders after a swap. Tamair swaps from /admin.
- 2026-11-19: backup game address smp.tamairnv.co.uk: playit container started again (connected fine, tunnel molecule-phases.tun.ply.gg:46157 answers Paper 26.3) and SRV _minecraft._tcp.smp.tamairnv.co.uk -> molecule-phases.tun.ply.gg:46157 added (record id 7275c81deab700805aabcb634ebac4b5, TTL 300; no A/AAAA for smp, Java clients use the SRV). Both routes work at once: mc.tamairnv.co.uk = friend proxy, smp.tamairnv.co.uk = playit. At the time the proxy route had been down since ~07:49 (netmon alert, likely the friend's UPnP lease). Next: netmon only probes the proxy route; could add a playit probe to Admin > Network. Bedrock ignores SRV.
- 2026-11-19: proxy route outage fixed. The friend router's UPnP port moved 49153 -> 49152 on 2026-11-18, so mini-nixos renewals failed and the forwards expired ~07:49 today. Pushed mini-nixos-config 5c07acb (finds the UPnP port each run), deployed, forwards ok, server.tamairnv.co.uk status ping ok. Details: infra note `wireguard`. smp.tamairnv.co.uk (playit) stays up as the backup.
- 2026-11-19: modpack now includes Sodium Extra (Video Settings > Extra > Reduce resolution on macOS, for Retina/4K Macs). New pack TNV-Server-Pack-26.3-20261119-185756 built and current. Rollback image minecraft-web:rollback-20261119.
- 2026-11-22: Daily challenges are now 3 hard + 5 easy per day (tier field on daily pool entries; engine.DAILY_TIERS; fill_daily tops a day up, so days picked before tiers kept their 2 picks and progress). New pool: 31 easy (9 new), 16 hard (all new). Finished dailies whisper the player ([Hard] red / [Daily] green). Also fixed the empty "Rewards waiting" box showing when nothing is claimable. Rollback: minecraft-web:rollback-20261122, ~/backups/daily-challenges_20261122-130705.tgz, /data/progress-backups/progress-20261122-before-tiers.db.
- 2026-11-23: (1) Website logins (email -> Minecraft name) moved from Admin > Challenges to Admin > Whitelist: each player row lists its emails with Edit / Unlink / + Add; "Logins for players not on the whitelist" below. Links.change() / GET+POST /admin/api/progress/links[/change]. Unlinking a Discord sign-up email stores null in web-data/links.json so the bot's link stays hidden. (2) Community goals now have `reward` (every linked player claims once, key goal:<id>, no expiry, frozen in meta goal_rewards when reached) and `unlock` (nether|end): goal 1 "Mine 100,000 blocks together" opens the Nether, goal 2 "Defeat 300 blazes and endermen together" opens the End (via the shared Dimensions in main.py; failed unlocks stay in meta unlocks_pending and retry each tick). web-data/goals.json doesn't exist, so the defaults in challenges_default.py apply; a season Reset clears goals but does NOT re-lock dimensions. (3) Weeklies are 1 hard + 3 easy (engine.WEEKLY_TIERS, hw-* pool entries: netherite/totem/mending/god-apple rewards); the running week got hw-trader added. (4) Skin flicker fix in static/figure.js: body/arm/leg outer layer painted on the base face (two backgrounds) instead of a 0.12 px offset box; hidden coplanar faces skipped/inset; hat stays 3D at 9/8. Not checked in a real browser yet. Rollback: minecraft-web:rollback-20261123, ~/backups/minecraft-web_20261123-092416.tgz, ~/backups/minecraft-links_20261123-092416.json. Committed on stats-challenges as "Challenges: goal rewards open Nether/End, hard weekly, ..." (not pushed; the server has no GitHub credentials).
- 2026-11-23: voice chat for the playit route: plugins/voicechat/voicechat-server.properties voice_host was blank (clients used their join host:24454, so smp.tamairnv.co.uk/playit players had no voice). Now voice_host=server.tamairnv.co.uk:24454, so ALL voice goes through the friend's proxy whichever address players join with (if the proxy is down, voice is down). Paper restarted (nobody online); log shows "Voice host is 'server.tamairnv.co.uk:24454'". Backup ~/backups/voicechat-server.properties_20261123-*. Optional spare: a playit UDP tunnel -> 127.0.0.1:24454, then point voice_host at it if the proxy dies.
- 2026-11-23: fonts: headings are Pixelify Sans again (bold weights as before); Minecraft.ttf (CraftronGaming, one weight, web/app/static/fonts, chmod 644) is used only for the digits 0-9 in the heading font (@font-face unicode-range U+0030-0039, first in --head). :root has font-synthesis:none so those digits are never faux-bolded. main.py registers font/ttf and font/woff2 MIME types (the slim image served fonts as text/plain with nosniff).
- 2026-11-23: Minecraft.ttf digits looked smeared because the font is drawn on a 16-per-em pixel grid (64 of 1024 units), so its pixels are only square at 16 px multiples. Every heading-font size now uses a scaled copy (@font-face "Minecraft <pct>" with size-adjust, end of site.css; admin ones at the end of admin.css) that lands digits on 16 or 32 px; Pixelify sizes unchanged. Home title (.scene-title h1) is 2rem, 3rem from 960px wide (was clamp()). Checked in headless Chromium: blurred digit pixels 45% -> 0%. New heading-font sizes need their own entry.
- 2026-11-23 (supersedes the font lines above): ALL heading-font text (--head: h1-h3, brand, splash, sign, badges, item counts, tooltips, admin big numbers) is now Minecraft.ttf, no unicode-range and no scaled per-size faces; body text is unchanged (system font). Its pixel grid is 16 per em with half-pixel details in every glyph, so heading-font sizes are 16/32/48 px only (cards and labels 1rem, h2 2rem, page h1 3rem / 2rem under 640px, home title 2rem / 3rem from 960px) and letter-spacing 0. Pixelify Sans stays only as the fallback for characters the font lacks (… ✔ · – — curly quotes ° ×). Weight is regular everywhere (font-synthesis:none). Checked in headless Chromium: 0% blurred pixels at every size.
- 2026-11-23: heading-font letter-spacing is .0625em (one font grid cell: 1/2/3 px at 16/32/48 px, always whole pixels) on every var(--head) rule; Tamair wanted a bit more spacing. Any other value must stay a whole px at the size used.
