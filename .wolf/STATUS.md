---
description: session handoff, regenerate with /handoff when a quest finishes
budget_tokens: 1000
---
# STATUS — minecraft

> Last updated: 2026-11-28. Facts live in AGENT.md / README.md; this is only the handoff.

## ✅ Done (2026-11-28)
- TNVTools plugin live (plugins-src/tnvtools): AFK tracking + chunk loaders with crop random-ticks.
- Site: active-hours leaderboards, Claim all button, /guide page with 3D loader (in nav).
- Spec/plan: docs/superpowers/specs|plans/2026-11-28-tnvtools-claim-all*. Final review fixes in 09106a1.

## 🚀 Next
- Tamair tests in game: AFK after 5 min, water stream / fishing farm stay AFK, crafting the Chunk Loader, 3rd loader refused, someone else can't break it, creeper/piston can't move it.
- Deferred minors (from final review): spectators pause loader crop ticks; random ticks sample empty air sections (~7 ms/tick at 20 loaders); withers can break loaders; loader ids reused (max+1); a broken reward blocks Claim all; Claim all button can re-enable during a 30 s refresh; afk.json lags stats by up to 60 s.
- BlueMap inotify watch limit (needs sudo to raise fs.inotify.max_user_watches).

## 🔧 Commands
```bash
plugins-src/tnvtools/build.sh && cp plugins-src/tnvtools/target/TNVTools-1.0.0.jar crafty/servers/*/plugins/ && scripts/mc restart
scripts/mc loaders all | scripts/mc tnvtools afk <player>
docker build -q --target test web   # site tests
```
