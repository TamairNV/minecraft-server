"""Facts for the /guide page, from the TNVTools plugin's plugins/TNVTools/site.json (written when the plugin starts).

Missing or bad values fall back to DEFAULTS, the plugin's own defaults, so the page works before the plugin is installed.
"""
import json
import re
from pathlib import Path

ITEM_RE = re.compile(r"^[a-z0-9_]{1,64}$")
DEFAULTS = {
    "recipe": ["obsidian", "diamond", "obsidian", "diamond", "ender_pearl", "diamond", "obsidian", "diamond", "obsidian"],
    "result": "lodestone",
    "per_player": 2,
    "max_total": 20,
    "radius": 1,
    "afk_minutes": 5,
}
LIMITS = {"per_player": (0, 100), "max_total": (0, 1000), "radius": (0, 4), "afk_minutes": (1, 120)}


def _recipe_ok(v) -> bool:
    return isinstance(v, list) and len(v) == 9 and all(x is None or (isinstance(x, str) and ITEM_RE.fullmatch(x)) for x in v)


def guide_info(server: Path) -> dict:
    out = {**DEFAULTS, "recipe": list(DEFAULTS["recipe"])}
    try:
        raw = json.loads((server / "plugins" / "TNVTools" / "site.json").read_text())
    except (OSError, ValueError):
        return out
    if not isinstance(raw, dict):
        return out
    for key, (lo, hi) in LIMITS.items():
        v = raw.get(key)
        if isinstance(v, int) and not isinstance(v, bool) and lo <= v <= hi:
            out[key] = v
    if _recipe_ok(raw.get("recipe")):
        out["recipe"] = raw["recipe"]
    if isinstance(raw.get("result"), str) and ITEM_RE.fullmatch(raw["result"]):
        out["result"] = raw["result"]
    return out
