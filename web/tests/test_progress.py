import json
import os
from datetime import datetime
from zoneinfo import ZoneInfo

os.environ.update(ACCESS_SITE="mc", CF_TEAM_DOMAIN="t.example", CF_AUD="aud", MC_SERVER_DIR="", MC_BACKUP_DIR="", MC_DATA_DIR="")

from app import progress as pg  # noqa: E402

LONDON = ZoneInfo("Europe/London")


def at(*args):
    return datetime(*args, tzinfo=LONDON).timestamp()


def test_flatten():
    raw = {"stats": {"minecraft:mined": {"minecraft:stone": 5}, "minecraft:custom": {"minecraft:jump": 2}}}
    assert pg.flatten(raw) == {"mined:minecraft:stone": 5, "custom:minecraft:jump": 2}


def test_metric_patterns_sum():
    flat = {"mined:minecraft:oak_log": 3, "mined:minecraft:birch_log": 2, "mined:minecraft:stone": 9,
            "crafted:minecraft:oak_log": 100}
    assert pg.metric_value(flat, {"cat": "mined", "keys": ["minecraft:*_log"]}) == 5
    assert pg.metric_value(flat, {"cat": "mined", "keys": ["*"]}) == 14
    assert pg.metric_value(flat, {"cat": "custom", "keys": ["minecraft:jump"]}) == 0


def test_delta_clamps_and_counts_new_players():
    assert pg.delta({"a": 5}, None) == {"a": 5}
    assert pg.delta({"a": 5, "b": 1}, {"a": 2}) == {"a": 3, "b": 1}
    assert pg.delta({"a": 1}, {"a": 4}) == {"a": 0}  # files went backwards (world swap)


def test_day_and_week_start_across_clock_change():
    # Clocks go back 2026-10-25 02:00 BST -> 01:00 GMT.
    assert pg.day_start(at(2026, 10, 25, 12)) == at(2026, 10, 25, 0)
    assert pg.week_start(at(2026, 10, 25, 12)) == at(2026, 10, 19, 0)
    assert pg.week_start(at(2026, 10, 26, 0, 30)) == at(2026, 10, 26, 0)
    assert pg.next_day(at(2026, 10, 25, 12)) == at(2026, 10, 26, 0)
    assert pg.next_day(at(2026, 10, 25, 12)) - pg.day_start(at(2026, 10, 25, 12)) == 25 * 3600
    # Clocks go forward 2027-03-28.
    assert pg.next_day(at(2027, 3, 28, 12)) - pg.day_start(at(2027, 3, 28, 12)) == 23 * 3600
    assert pg.next_week(at(2027, 3, 28, 12)) == at(2027, 3, 29, 0)
    assert pg.day_name(at(2026, 10, 25, 23, 59)) == "2026-10-25"


def test_store_marks_round_trip(tmp_path):
    s = pg.Store(tmp_path / "p.db")
    s.save_mark("season", {"u1": {"a": 1}, "u2": {"b": 2}})
    assert s.mark("season") == {"u1": {"a": 1}, "u2": {"b": 2}}
    assert s.mark("day:2026-11-11") is None
    s.save_mark("season", {"u1": {"a": 9}})  # replaces the whole mark
    assert s.mark("season") == {"u1": {"a": 9}}
    s.put("x", {"k": [1, 2]})
    assert s.get("x") == {"k": [1, 2]} and s.get("nope", 3) == 3


def test_read_totals_skips_bad_files(tmp_path):
    d = tmp_path / "world" / "players" / "stats"
    d.mkdir(parents=True)
    (d / "u1.json").write_text(json.dumps({"stats": {"minecraft:custom": {"minecraft:jump": 4}}}))
    (d / "u2.json").write_text("{not json")
    assert pg.read_totals(tmp_path) == {"u1": {"custom:minecraft:jump": 4}}


def test_progress_against_mark(tmp_path):
    s = pg.Store(tmp_path / "p.db")
    s.save_mark("week:2026-11-09", {"u1": {"custom:minecraft:jump": 10}})
    totals = {"u1": {"custom:minecraft:jump": 15}, "u2": {"custom:minecraft:jump": 3}}
    metric = {"cat": "custom", "keys": ["minecraft:jump"]}
    assert pg.progress(totals, s, "week:2026-11-09", metric) == {"u1": 5, "u2": 3}


def test_scale_and_describe_use_game_units():
    walk = {"cat": "custom", "keys": ["minecraft:walk_one_cm", "minecraft:sprint_one_cm"]}
    play = {"cat": "custom", "keys": ["minecraft:play_time"]}
    assert pg.scale(walk) == 100 and pg.scale(play) == 72000
    assert pg.scale({"cat": "mined", "keys": ["*"]}) == 1
    assert pg.describe({"text": "Walk {n} blocks", "metric": walk, "target": 300000}) == "Walk 3,000 blocks"
    assert pg.describe({"text": "Play for {n} hours", "metric": play, "target": 720000}) == "Play for 10 hours"
    assert pg.shown(walk, 12345) == 123 and pg.shown(play, 108000) == 1.5


def stats_file(server, uuid, play_time):
    d = server / "world" / "players" / "stats"
    d.mkdir(parents=True, exist_ok=True)
    (d / f"{uuid}.json").write_text(json.dumps({"stats": {"minecraft:custom": {"minecraft:play_time": play_time}}}))


def afk_file(server, text):
    d = server / "world" / "tnvtools"
    d.mkdir(parents=True, exist_ok=True)
    (d / "afk.json").write_text(text)


def test_active_time_subtracts_afk(tmp_path):
    stats_file(tmp_path, "u1", 144000)
    afk_file(tmp_path, json.dumps({"u1": 72000}))
    assert pg.read_totals(tmp_path)["u1"][pg.ACTIVE_KEY] == 72000


def test_active_time_no_afk_file(tmp_path):
    stats_file(tmp_path, "u1", 144000)
    assert pg.read_totals(tmp_path)["u1"][pg.ACTIVE_KEY] == 144000


def test_active_never_negative(tmp_path):
    stats_file(tmp_path, "u1", 100)
    afk_file(tmp_path, json.dumps({"u1": 999999}))
    assert pg.read_totals(tmp_path)["u1"][pg.ACTIVE_KEY] == 0


def test_bad_afk_json(tmp_path):
    stats_file(tmp_path, "u1", 144000)
    for bad in ("{oops", "[1, 2]", json.dumps({"u1": "lots"})):
        afk_file(tmp_path, bad)
        assert pg.read_totals(tmp_path)["u1"][pg.ACTIVE_KEY] == 144000


def test_old_mark_uses_play_time():
    now = {"custom:minecraft:play_time": 100, pg.ACTIVE_KEY: 90}
    mark = {"custom:minecraft:play_time": 60}
    assert pg.delta(now, mark)[pg.ACTIVE_KEY] == 30
    assert pg.delta(now, None)[pg.ACTIVE_KEY] == 90  # a brand-new player: everything counts


def test_active_scales_to_hours():
    assert pg.scale({"cat": "custom", "keys": ["tnv:active_play_time"]}) == 72000
