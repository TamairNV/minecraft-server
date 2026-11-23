"""Which Minecraft player a website login belongs to.

Approved sign-ups from the Discord bot (~/mc-onboard/data/onboard.db, mounted read-only) give email -> whitelist name.
Manual links set on the admin page (web-data/links.json) win over those. A manual entry of null hides a
sign-up's email (used when an admin changes or removes an email that came from the bot).
"""
import json
import os
import re
import sqlite3
import threading
from pathlib import Path

NAME_RE = re.compile(r"^[A-Za-z0-9_]{3,16}$")


class LinkError(Exception):
    pass


class Links:
    def __init__(self, onboard_db: Path, data: Path, server: Path):
        self.onboard_db, self.file, self.server = onboard_db, data / "links.json", server
        self._lock = threading.Lock()

    def _onboard(self) -> dict:
        try:
            con = sqlite3.connect(f"file:{self.onboard_db}?mode=ro", uri=True, timeout=3)
        except sqlite3.Error:
            return {}
        try:
            rows = con.execute("SELECT email, mc_name FROM requests WHERE status='approved' ORDER BY id").fetchall()
        except sqlite3.Error:
            return {}
        finally:
            con.close()
        return {email.strip().lower(): name for email, name in rows}

    def _manual(self) -> dict:
        try:
            return json.loads(self.file.read_text())
        except (OSError, ValueError):
            return {}

    def _accounts(self) -> list:
        out = []
        for f in ("usercache.json", "whitelist.json"):  # whitelist last: its names win
            try:
                out += [(e["uuid"], e["name"]) for e in json.loads((self.server / f).read_text()) if e.get("uuid") and e.get("name")]
            except (OSError, ValueError, TypeError, KeyError):
                pass
        return out

    def player_for(self, email: str) -> dict | None:
        """The player for a login, with the name exactly as the game has it (the link may differ in case)."""
        email = (email or "").strip().lower()
        manual = self._manual()
        name = manual[email] if email in manual else self._onboard().get(email)
        if not name or not NAME_RE.fullmatch(name):
            return None
        accounts = self._accounts()
        uuid = next((u for u, n in reversed(accounts) if n.lower() == name.lower()), None)
        if not uuid:
            return None
        real = next((n for u, n in reversed(accounts) if u == uuid), name)
        return {"name": real, "uuid": uuid}

    def list(self) -> dict:
        manual = self._manual()
        return {"onboard": [{"email": e, "name": n, "hidden": e in manual} for e, n in self._onboard().items()],
                "manual": [{"email": e, "name": n} for e, n in manual.items() if n]}

    def all(self) -> list:
        """Every email that logs in as someone: [{email, name, from}], a link set here winning over the sign-up."""
        manual = self._manual()
        out = [{"email": e, "name": n, "from": "admin"} for e, n in manual.items() if n]
        out += [{"email": e, "name": n, "from": "signup"} for e, n in self._onboard().items() if e not in manual]
        return sorted(out, key=lambda r: (r["name"].lower(), r["email"]))

    @staticmethod
    def _clean(email: str, name: str) -> tuple:
        email = (email or "").strip().lower()
        if not re.fullmatch(r"[^@\s]{1,64}@[^@\s]{1,190}", email):
            raise LinkError("That doesn't look like an email address.")
        if not NAME_RE.fullmatch(name or ""):
            raise LinkError("Minecraft names are 3-16 letters, digits or _.")
        return email, name

    def set_manual(self, email: str, name: str) -> None:
        email, name = self._clean(email, name)
        with self._lock:
            m = self._manual()
            m[email] = name
            self._write(m)

    def remove_manual(self, email: str) -> None:
        """Unlinks an email. A sign-up's email is hidden (kept as null) so the bot's link doesn't come back."""
        email = (email or "").strip().lower()
        with self._lock:
            m = self._manual()
            if email in self._onboard():
                m[email] = None
            else:
                m.pop(email, None)
            self._write(m)

    def change(self, old: str, email: str, name: str) -> None:
        """Moves a player's login from one email to another in one step."""
        email, name = self._clean(email, name)
        old = (old or "").strip().lower()
        with self._lock:
            m = self._manual()
            if old and old != email:
                if old in self._onboard():
                    m[old] = None
                else:
                    m.pop(old, None)
            m[email] = name
            self._write(m)

    def _write(self, m: dict) -> None:
        self.file.parent.mkdir(parents=True, exist_ok=True)
        tmp = self.file.with_suffix(".tmp")
        tmp.write_text(json.dumps(m, indent=1))
        os.replace(tmp, self.file)
