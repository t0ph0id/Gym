"""
A laptop-sized, read-only dashboard of the Gym app's data: the muscle map, muscle balance, recent
workouts and every exercise's progress. It reads Firestore with the gym MCP's key and helpers
(../gym-mcp/server.py), so the two always agree.

    tools/gym-mcp/.venv/bin/python tools/gym-dashboard/dashboard.py [port]   # default 8765

Then open http://localhost:8765. Data is cached for a minute; the page's Refresh button reloads it.
"""
import json
import re
import sys
import time
import traceback
from collections import defaultdict
from datetime import datetime, timedelta
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, urlparse

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "gym-mcp"))
import server as gym  # noqa: E402

BODY_SHAPES_KT = gym.REPO / "composeApp/src/commonMain/kotlin/com/gym/app/ui/BodyShapes.kt"
ENUM_LABEL = {**gym.TARGET_ENUM, "Abductors": "Glutes"}  # the MCP has no abductors part; they're glutes there

# ---------------------------------------------------------------- a short cache over Firestore reads

_cache = {}
TTL = 60
_raw_coll = gym.coll


def cached_coll(name):
    hit = _cache.get(name)
    if hit and time.time() - hit[0] < TTL:
        return hit[1]
    data = _raw_coll(name)
    _cache[name] = (time.time(), data)
    return data


gym.coll = cached_coll  # every helper in server.py goes through coll()


def clear_cache():
    _cache.clear()


# ---------------------------------------------------------------- body outlines (from the app)

def body_shapes():
    """FRONT_SHAPES / BACK_SHAPES from BodyShapes.kt: [{part, points}] per side, parts as the MCP labels them."""
    text = BODY_SHAPES_KT.read_text()
    front, back = text.split("BACK_SHAPES", 1)
    shape = re.compile(r"BodyShape\((?:null|Target\.(\w+)), floatArrayOf\(([^)]*)\)")

    def parse(block):
        return [{"part": ENUM_LABEL.get(part, part) if part else None,
                 "points": [float(x.strip().rstrip("f")) for x in pts.split(",") if x.strip()]}
                for part, pts in shape.findall(block)]

    return {"front": parse(front), "back": parse(back)}


# ---------------------------------------------------------------- data

def ms(dt):
    return int(dt.timestamp() * 1000)


def score(p):
    """What decides up or down since last time: weight then reps; for a hold, seconds then weight."""
    w, r = p.get("topWeight") or 0, p.get("topReps") or 0
    return (r, w) if p.get("hold") else (w, r)


def month_start_ms():
    return ms(datetime.now(gym.TZ).replace(day=1, hour=0, minute=0, second=0, microsecond=0))


def personal_bests(points):
    """Ids of the sessions that beat every earlier one by that person on the same setup, with linked
    machines and free weights merged: heavier (longer for a hold), and a first session doesn't count.
    As personalBests in the app's ProgressOverview.kt."""
    links, g = gym.machine_links(), gym.gyms()
    own_eq = {gym.key(c.get("name")): c.get("equipment") for _, c in gym.coll("exercises")}
    top, bests = {}, set()
    for p in sorted(points, key=lambda p: p.get("at") or 0):
        k = (p.get("uid"), gym.machine_of(p, links, own_eq, g)[0])
        v = score(p)[0]
        if k in top and v > top[k]:
            bests.add(p.get("id"))
        top[k] = max(top.get(k, v), v)
    return bests


def bests_this_month(points):
    """How many exercises had a new best this month, as the app's Progress tab counts them: each grip,
    one side and hold on its own, and once however often it improved."""
    bests, start = personal_bests(points), month_start_ms()
    return len({(p.get("exerciseKey"), gym.key(p.get("grip")), bool(p.get("isometric")), bool(p.get("hold")))
                for p in points if p.get("id") in bests and (p.get("at") or 0) >= start})


def summary(person, days):
    uid = gym.person_uid(person)
    now = datetime.now(gym.TZ)
    since = ms(now - timedelta(days=days))
    customs, own_also = gym.custom_muscles(), gym.custom_also()
    points = [p for _, p in gym.coll("progress") if (not uid or p.get("uid") == uid) and p.get("sets", 0) > 0]

    # Sets per part (full for the main part, half for parts it also works), as the app's muscle balance.
    parts = defaultdict(lambda: {"full": 0.0, "half": 0.0, "exercises": defaultdict(float), "last": 0})
    regions = defaultdict(lambda: {"sets": 0.0, "last": 0})
    for p in points:
        target = gym.target_of(p.get("exercise"), gym.muscle_of(p.get("exercise"), customs))
        region = gym.TARGET_REGION.get(target, target if target in gym.MUSCLES else "Other")
        at = p.get("at", 0)
        parts[target]["last"] = max(parts[target]["last"], at)
        regions[region]["last"] = max(regions[region]["last"], at)
        if at < since:
            continue
        n = p.get("sets", 0)
        parts[target]["full"] += n
        parts[target]["exercises"][p.get("exercise")] += n
        regions[region]["sets"] += n
        for t in gym.also_works(p.get("exercise"), target, own_also):
            parts[t]["half"] += n * gym.SECONDARY_SHARE
            parts[t]["exercises"][p.get("exercise") + " (half)"] += n * gym.SECONDARY_SHARE
            regions[gym.TARGET_REGION.get(t, t)]["sets"] += n * gym.SECONDARY_SHARE

    def days_since(at):
        return (now.date() - datetime.fromtimestamp(at / 1000, gym.TZ).date()).days if at else None  # calendar days

    # Per week over the days actually logged: logging began partway into a long period.
    first = min((p.get("at", 0) for p in points), default=0)
    span = min(days, (now.date() - datetime.fromtimestamp(first / 1000, gym.TZ).date()).days + 1) if first else days
    weeks = max(span / 7, 1)
    part_list = [{
        "part": t, "region": gym.TARGET_REGION.get(t, t), "sets": gym.num(v["full"] + v["half"]),
        "full": gym.num(v["full"]), "half": gym.num(v["half"]), "days_since": days_since(v["last"]),
        "exercises": {e: gym.num(n) for e, n in sorted(v["exercises"].items(), key=lambda x: -x[1])},
    } for t, v in parts.items()]
    region_list = [{
        "muscle": gym.MUSCLE_LABEL.get(m, m), "key": m, "sets": gym.num(regions[m]["sets"]),
        "per_week": round(regions[m]["sets"] / weeks, 1), "days_since": days_since(regions[m]["last"]),
        "parts": [t for t, r in gym.TARGET_REGION.items() if r == m],
    } for m in gym.MUSCLES if m not in ("FullBody", "Other") or regions[m]["sets"]]

    # Workouts: count, training days for the calendar.
    workouts, cal = 0, defaultdict(float)
    last = None
    for wid, w in gym.finished_workouts():
        if uid and not gym.includes(w, uid):
            continue
        s = w.get("startedAt", 0)
        last = last or {"id": wid, "name": w.get("name"), "date": gym.stamp(s)}
        if s >= since:
            workouts += 1
    cal_from = ms(now - timedelta(days=7 * 12))
    for p in points:
        if p.get("at", 0) >= cal_from:
            cal[gym.day(p["at"])] += p.get("sets", 0)

    sets_total = sum(p.get("sets", 0) for p in points if p.get("at", 0) >= since)
    volume = sum(p.get("volume", 0) for p in points if p.get("at", 0) >= since)
    return {
        "person": gym.name_of(uid) if uid else "Both",
        "people": list(gym.names().values()),
        "days": days,
        "from": gym.day(max(since, first)),
        "span_days": span,
        "today": now.strftime("%Y-%m-%d"),
        "workouts": workouts,
        "per_week": round(workouts / weeks, 1),
        "sets": gym.num(sets_total),
        "volume_kg": round(volume),
        "bests_month": bests_this_month(points),
        "last_workout": last,
        "parts": part_list,
        "regions": region_list,
        "calendar": {d: gym.num(n) for d, n in cal.items()},
    }


def progress(person):
    """Every exercise per setup (linked machines and free weights merged, as the app), with each person's points."""
    uid = gym.person_uid(person)
    g = gym.gyms()
    customs = gym.custom_muscles()
    links = gym.machine_links()
    own_eq = {gym.key(c.get("name")): c.get("equipment") for _, c in gym.coll("exercises")}
    rows = {}
    bests = personal_bests([p for _, p in gym.coll("progress")])
    for _, p in gym.coll("progress"):
        if uid and p.get("uid") != uid:
            continue
        mk, label = gym.machine_of(p, links, own_eq, g)
        gid = mk.split("@")[1] if "@" in mk else None
        where = label or " · ".join(x for x in [g.get(gid, gid) if gid else None, p.get("brand")] if x)
        row = rows.setdefault(mk, {
            "id": mk, "exercise": p.get("exercise"), "setup": where,
            "muscle": gym.MUSCLE_LABEL.get(m := gym.muscle_of(p.get("exercise"), customs), m),
            "part": gym.target_of(p.get("exercise"), m),
            "kind": "hold" if p.get("hold") else "carry" if gym.is_carry(p.get("exercise")) else "reps",
            "one_side": bool(p.get("isometric")), "points": [],
        })
        row["exercise"] = p.get("exercise")  # the newest name wins after a rename
        row["points"].append({
            "at": p.get("at"), "date": gym.day(p.get("at")), "person": gym.name_of(p.get("uid")),
            "weight": p.get("topWeight"), "reps": p.get("topReps"), "sets": p.get("sets"),
            "volume": round(p.get("volume", 0)), "grip": p.get("grip"), "workout": p.get("workoutId"),
            "best": p.get("id") in bests, "score": score(p),
        })
    month_start = month_start_ms()
    out = []
    for r in rows.values():
        r["points"].sort(key=lambda x: x["at"] or 0)
        by_person = defaultdict(list)
        for pt in r["points"]:
            by_person[pt["person"]].append(pt)
        trend = {}
        for who, pts in by_person.items():
            latest, prev = pts[-1], pts[-2] if len(pts) > 1 else None
            trend[who] = {
                "latest": latest, "count": len(pts),
                "change": None if not prev else ("up" if latest["score"] > prev["score"]
                                                 else "down" if latest["score"] < prev["score"] else "same"),
                "best": latest["best"],
                "best_this_month": any(x["best"] and x["at"] >= month_start for x in pts),
                "new_this_month": pts[0]["at"] >= month_start,
                "this_month": latest["at"] >= month_start,
            }
        r["trend"] = trend
        r["last_at"] = r["points"][-1]["at"]
        out.append(r)
    out.sort(key=lambda r: -(r["last_at"] or 0))
    return {"rows": out, "people": list(gym.names().values())}


# ---------------------------------------------------------------- HTTP

class Handler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        sys.stderr.write("%s\n" % (fmt % args))

    def send(self, code, body, ctype="application/json; charset=utf-8"):
        data = body if isinstance(body, bytes) else body.encode()
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        url = urlparse(self.path)
        q = {k: v[0] for k, v in parse_qs(url.query).items()}
        person = q.get("person") if q.get("person") not in (None, "", "Both") else None
        try:
            if q.get("fresh"):
                clear_cache()
            if url.path in ("/", "/index.html"):
                return self.send(200, (HERE / "index.html").read_bytes(), "text/html; charset=utf-8")
            if url.path == "/api/shapes":
                result = body_shapes()
            elif url.path == "/api/summary":
                result = summary(person, int(q.get("days") or 56))
            elif url.path == "/api/progress":
                result = progress(person)
            elif url.path == "/api/workouts":
                result = gym.t_list_workouts({"person": person, "limit": int(q.get("limit") or 40)})
            elif url.path == "/api/workout":
                result = gym.t_get_workout({"id": q.get("id")})
            else:
                return self.send(404, json.dumps({"error": "not found"}))
            self.send(200, json.dumps(result, ensure_ascii=False))
        except gym.UserError as e:
            self.send(400, json.dumps({"error": str(e)}))
        except Exception as e:  # noqa: BLE001
            traceback.print_exc()
            self.send(500, json.dumps({"error": f"{type(e).__name__}: {e}"}))


def main():
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8765
    print(f"Gym dashboard on http://localhost:{port}", flush=True)
    ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()


if __name__ == "__main__":
    main()
