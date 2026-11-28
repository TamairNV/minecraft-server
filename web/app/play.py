"""Player-facing challenge routes: /api/challenges (what's on, everyone's progress, my rewards), /api/claim and /api/claim-all."""
import threading
import time

from fastapi import APIRouter, Depends, HTTPException, Response
from pydantic import BaseModel

from . import challenges_default as cd
from . import progress as pg
from .admin import same_origin
from .rewards import ClaimError
from .tnv_access import AccessUser, current_user


class Claim(BaseModel):
    key: str


def build(engine, claims, clock=time.time, online=lambda: None, icons=None, guide=None) -> APIRouter:
    """online() -> set of lower-case names in game, or None when it can't tell (the button then stays enabled)."""
    router = APIRouter(prefix="/api", dependencies=[Depends(current_user)])
    cache = {"at": 0.0, "value": None}
    cache_lock = threading.Lock()

    def shared() -> dict:
        """Everything that's the same for every viewer, rebuilt at most every 30 s."""
        now = clock()
        with cache_lock:
            if cache["value"] is not None and now - cache["at"] < 30:
                return cache["value"]
        totals = engine.totals()
        names = engine.names()

        def card(inst: dict) -> dict:
            prog = engine.instance_progress(inst, totals)
            done = pg.completed(engine.store, inst["iid"])
            first = pg.first_finisher(engine.store, inst["iid"])
            rows = [{"uuid": u, "name": names.get(u, u[:8]), "value": pg.shown(inst["metric"], v), "done": u in done}
                    for u, v in prog.items() if v > 0 or u in done]
            rows.sort(key=lambda r: (not r["done"], -r["value"], r["name"].lower()))
            out = {"iid": inst["iid"], "text": pg.describe(inst), "target": pg.shown(inst["metric"], inst["target"]),
                   "reward": inst["reward"], "progress": rows, "raw": prog}
            out["tier"] = cd.tier(inst)
            if inst["kind"] == "weekly":
                out["bonus"] = inst.get("bonus", [])
                out["bonus_winner"] = names.get(first, first[:8]) if first else None
            return out

        week, day = engine.store.get("week"), engine.store.get("day")
        goals = engine.goals_state(totals)
        value = {
            # hard ones first (days picked before tiers existed have their easy ones first by id)
            "daily": sorted((card(i) for i in engine.store.current("daily", day)), key=lambda c: c["tier"] != "hard") if day else [],
            "weekly": sorted((card(i) for i in engine.store.current("weekly", week)), key=lambda c: c["tier"] != "hard") if week else [],
            "goal": goals["current"],
            "goals_done": len(goals["done"]),
            "goals_reached": [{"text": g["text"], "unlock": g.get("unlock", ""), "reward": g.get("reward") or []} for g in goals["reached"]],
            "goals_next": goals["upcoming"],
            "boards": engine.week_boards(totals),
            "hall": engine.hall(),
            "ends": {"day": pg.next_day(now), "week": pg.next_week(now)},
        }
        with cache_lock:
            cache.update(at=now, value=value)
        return value

    @router.get("/challenges")
    def challenges(user: AccessUser = Depends(current_user)):
        base = shared()
        player = claims.links.player_for(user.email)
        me = {"linked": bool(player), "name": player["name"] if player else None, "claimable": [], "online": None}
        if player:
            me["claimable"] = claims.claimable(player["uuid"], clock())
            names = online()
            me["online"] = None if names is None else player["name"].lower() in names
        mine = {c["key"] for c in me["claimable"]}

        def strip(card: dict) -> dict:
            card = {k: v for k, v in card.items() if k != "raw"}
            if player:
                value = next((r["value"] for r in card["progress"] if r["uuid"] == player["uuid"]), 0)
                done = any(r["uuid"] == player["uuid"] and r["done"] for r in card["progress"])
                card["mine"] = {"value": value, "done": done, "claimable": [k for k in mine if k.startswith(f"{card['iid']}:")]}
            else:
                card["mine"] = None
            return card

        return {**base, "daily": [strip(c) for c in base["daily"]], "weekly": [strip(c) for c in base["weekly"]], "me": me}

    @router.post("/claim", dependencies=[Depends(same_origin)])
    def claim(body: Claim, user: AccessUser = Depends(current_user)):
        try:
            result = claims.claim(user.email, body.key, clock())
        except ClaimError as e:
            raise HTTPException(400, str(e)) from None
        return {"ok": True, **result}

    @router.post("/claim-all", dependencies=[Depends(same_origin)])
    def claim_all(user: AccessUser = Depends(current_user)):
        """Every waiting reward in one go; stops at the first that fails (`failed` says which and why)."""
        try:
            result = claims.claim_all(user.email, clock())
        except ClaimError as e:
            raise HTTPException(400, str(e)) from None
        return {"ok": True, **result}

    @router.get("/icon/{item}.png")
    def icon(item: str):
        png = icons.get(item) if icons else None
        if png is None:
            raise HTTPException(404, "No picture for that item.")
        return Response(png, media_type="image/png", headers={"Cache-Control": "private, max-age=86400"})

    @router.get("/texture/block/{name}.png")
    def texture(name: str):
        png = icons.texture(name) if icons else None
        if png is None:
            raise HTTPException(404, "No such texture.")
        return Response(png, media_type="image/png", headers={"Cache-Control": "private, max-age=86400"})

    @router.get("/guide")
    def guide_facts():
        """Chunk loader recipe and limits, AFK minutes: what the /guide page shows (from the TNVTools plugin)."""
        if guide is None:
            raise HTTPException(404, "No guide.")
        return guide()

    def invalidate():
        with cache_lock:
            cache["value"] = None

    router.invalidate = invalidate
    return router
