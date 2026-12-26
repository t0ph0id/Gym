"""Daily backup of the Gym app's data to dated JSON files on this Mac.

Reads everything under the pair in Firestore (the pair document and every collection below it, so
new collections are included without changing this script) plus both people's profiles, with the
read-only service account the gym MCP server uses. Writes nothing to Firestore.

    tools/gym-mcp/.venv/bin/python tools/gym-backup/backup.py [--dir DIR] [--days N] [--weeks N]

Files are gym-backup-YYYY-MM-DD.json in DIR (default ~/Documents/Gym backups). Kept: the newest N daily
ones (default 14), plus the newest of each week for the last N weeks that have one (default 12). Run
daily by launchd, see README.md.
"""

import argparse
import datetime as dt
import json
import os
import sys
import tempfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "gym-mcp"))
import server  # noqa: E402  (the MCP server's read-only Firestore access)


def plain(value):
    """Firestore values as JSON: timestamps as ISO text, references as paths, bytes as hex."""
    if isinstance(value, dict):
        return {k: plain(v) for k, v in value.items()}
    if isinstance(value, list):
        return [plain(v) for v in value]
    if isinstance(value, dt.datetime):
        return value.isoformat()
    if hasattr(value, "path") and hasattr(value, "id"):  # DocumentReference
        return value.path
    if isinstance(value, bytes):
        return value.hex()
    if hasattr(value, "latitude"):  # GeoPoint
        return {"latitude": value.latitude, "longitude": value.longitude}
    return value


def dump(doc_ref, workers=16):
    """
    A document with its data and every subcollection, all the way down. Read level by level, [workers]
    records at a time: every set needs its own lookup, so one by one takes minutes. Any failed read
    raises, so a backup is never missing something quietly.
    """
    def read(ref):
        snap = ref.get()
        return plain(snap.to_dict()) if snap.exists else None, list(ref.collections())

    root = {"id": doc_ref.id}
    level = [(doc_ref, root)]
    with ThreadPoolExecutor(workers) as pool:
        while level:
            below = []  # (collection, the list its documents go in)
            for (_, out), (data, colls) in zip(level, pool.map(read, [ref for ref, _ in level])):
                out["data"] = data
                if colls:
                    out["collections"] = {c.id: [] for c in colls}
                    below += [(c, out["collections"][c.id]) for c in colls]
            level = []
            for (_, docs), refs in zip(below, pool.map(lambda c: list(c[0].list_documents()), below)):
                for ref in refs:
                    docs.append({"id": ref.id})
                    level.append((ref, docs[-1]))
    return root


def to_remove(names, days, weeks):
    """The backups (file names) no longer needed: not among the newest [days], nor the newest of a recent week."""
    dated = {}
    for n in names:
        try:
            dated[n] = dt.date.fromisoformat(n[len("gym-backup-"):-len(".json")])
        except ValueError:
            pass  # not one of ours: leave it alone
    newest = sorted(dated, key=dated.get, reverse=True)
    weekly = {}
    for n in newest:
        weekly.setdefault(dated[n].isocalendar()[:2], n)
    keep = set(newest[:days]) | set(list(weekly.values())[:weeks])
    return [n for n in newest if n not in keep]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dir", default="~/Documents/Gym backups")
    ap.add_argument("--days", type=int, default=14)
    ap.add_argument("--weeks", type=int, default=12)
    args = ap.parse_args()

    folder = Path(args.dir).expanduser()
    folder.mkdir(parents=True, exist_ok=True)
    db = server.db()
    pid, pair = server.pair()
    members = pair.get("members", []) or []
    backup = {
        "exportedAt": dt.datetime.now(dt.timezone.utc).isoformat(),
        "partnershipId": pid,
        "partnership": dump(db.document(f"partnerships/{pid}")),
        "users": [dump(db.document(f"users/{uid}")) for uid in members],
    }

    # Write to a temporary file first, so a failed run never leaves a half-written backup.
    target = folder / f"gym-backup-{dt.date.today().isoformat()}.json"
    fd, tmp = tempfile.mkstemp(dir=folder, prefix="gym-backup-", suffix=".part")
    try:
        with os.fdopen(fd, "w") as f:
            json.dump(backup, f, ensure_ascii=False, indent=1, sort_keys=True)
        os.replace(tmp, target)
    finally:
        if os.path.exists(tmp):
            os.unlink(tmp)

    old = to_remove([p.name for p in folder.glob("gym-backup-*.json")], max(args.days, 1), args.weeks)
    for name in old:
        (folder / name).unlink()

    counts = {k: len(v) for k, v in backup["partnership"].get("collections", {}).items()}
    print(f"{dt.datetime.now():%Y-%m-%d %H:%M} saved {target.name} ({target.stat().st_size // 1024} KB): {counts}; removed {len(old)} old")


if __name__ == "__main__":
    main()
