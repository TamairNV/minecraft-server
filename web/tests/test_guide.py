import io
import json
import os
import zipfile

os.environ.update(ACCESS_SITE="mc", CF_TEAM_DOMAIN="t.example", CF_AUD="aud", MC_SERVER_DIR="", MC_BACKUP_DIR="", MC_DATA_DIR="")

from PIL import Image  # noqa: E402

from app import guide  # noqa: E402
from app.icons import Icons  # noqa: E402

HEAD = {"Cf-Access-Jwt-Assertion": "x", "Origin": "http://testserver"}


def site_json(server, text):
    d = server / "plugins" / "TNVTools"
    d.mkdir(parents=True, exist_ok=True)
    (d / "site.json").write_text(text)


def test_guide_defaults_without_plugin(tmp_path):
    assert guide.guide_info(tmp_path) == guide.DEFAULTS
    assert guide.DEFAULTS["per_player"] == 2
    assert guide.DEFAULTS["max_total"] == 20
    assert guide.DEFAULTS["radius"] == 1
    assert guide.DEFAULTS["afk_minutes"] == 5
    assert guide.DEFAULTS["recipe"][4] == "ender_pearl"
    assert guide.DEFAULTS["recipe"] == ["obsidian", "diamond", "obsidian", "diamond", "ender_pearl", "diamond",
                                        "obsidian", "diamond", "obsidian"]


def test_guide_reads_site_json(tmp_path):
    site_json(tmp_path, json.dumps({"per_player": 3}))
    got = guide.guide_info(tmp_path)
    assert got["per_player"] == 3
    assert got["recipe"] == guide.DEFAULTS["recipe"]


def test_guide_bad_site_json(tmp_path):
    site_json(tmp_path, "{oops")
    assert guide.guide_info(tmp_path) == guide.DEFAULTS


def test_guide_ignores_bad_values(tmp_path):
    site_json(tmp_path, json.dumps({"per_player": "lots", "radius": -1, "recipe": ["diamond"], "evil": 1}))
    assert guide.guide_info(tmp_path) == guide.DEFAULTS


def jar(server):
    d = server / "bluemap"
    d.mkdir(parents=True)
    buf = io.BytesIO()
    Image.new("RGBA", (16, 32), (200, 10, 10, 255)).save(buf, "PNG")  # animated-style strip
    with zipfile.ZipFile(d / "minecraft-client-26.3.jar", "w") as z:
        z.writestr("assets/minecraft/textures/block/lodestone_side.png", buf.getvalue())
        z.writestr("assets/minecraft/textures/block/stone.png", buf.getvalue())


def test_texture_allowlist(tmp_path):
    jar(tmp_path)
    icons = Icons(tmp_path)
    png = icons.texture("lodestone_side")
    assert png and Image.open(io.BytesIO(png)).size == (16, 16)
    assert icons.texture("stone") is None
    assert icons.texture("../../x") is None
    assert icons.texture("lodestone_top") is None  # allowed but not in this jar


def test_texture_and_guide_routes(tmp_path):
    from fastapi import FastAPI
    from fastapi.testclient import TestClient

    from app import play, tnv_access
    from app.tnv_access import AccessDenied, AccessUser

    class Guard:
        def check(self, token, required=None):
            if not token:
                raise AccessDenied(401, "no")
            return AccessUser("p@example.com", "user")

    tnv_access.configure(Guard())
    jar(tmp_path)
    app = FastAPI()
    app.include_router(play.build(None, None, icons=Icons(tmp_path), guide=lambda: guide.guide_info(tmp_path)))
    c = TestClient(app)
    r = c.get("/api/texture/block/lodestone_side.png", headers=HEAD)
    assert r.status_code == 200 and r.headers["content-type"] == "image/png"
    assert c.get("/api/texture/block/stone.png", headers=HEAD).status_code == 404
    g = c.get("/api/guide", headers=HEAD)
    assert g.status_code == 200 and g.json() == guide.DEFAULTS
