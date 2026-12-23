"""
Write tools for the Gym MCP: log or fix workouts and save plans, the way the app does it.

Writes use a second key, at $GYM_MCP_WRITE_KEY or ~/.config/gym-mcp/writer.json (role: Cloud Datastore
User), so the read-only tools never hold write access. Every tool takes dry_run: it works everything
out with the read-only key and reports what would change, writing nothing.

After a finished workout changes, its progress records, personal bests and remembered weights are
worked out again exactly as the app does when you fix a workout in History (a Python copy of
WeightMemory.refinish in composeApp/.../WeightMemory.kt: keep the two in sync).
"""
import copy
import difflib
import os
import re
import secrets
import string
import time
from datetime import datetime
from pathlib import Path


WRITE_KEY_PATH = Path(os.environ.get("GYM_MCP_WRITE_KEY", "~/.config/gym-mcp/writer.json")).expanduser()
WRITE_HELP = (
    f"No write key at {WRITE_KEY_PATH}. Create one: Google Cloud console → project gym-cdgmp → IAM & Admin → "
    "Service accounts → Create (e.g. gym-writer, role: Cloud Datastore User) → Keys → Add key → JSON, and save it "
    f"as {WRITE_KEY_PATH}. Until then, dry_run shows what would be written."
)
WARM_UP_ORDER = -1000  # Models.kt: warm-up sets are ordered from here up
ID_CHARS = string.ascii_letters + string.digits

_wdb = None


def wdb():
    global _wdb
    if _wdb is None:
        if not WRITE_KEY_PATH.exists():
            raise g.UserError(WRITE_HELP)
        from google.cloud import firestore
        _wdb = firestore.Client.from_service_account_json(str(WRITE_KEY_PATH))
    return _wdb


def new_id():
    """Like the app's newId(): 20 random letters and digits."""
    return "".join(secrets.choice(ID_CHARS) for _ in range(20))


def now_ms():
    return int(time.time() * 1000)


# ---------------------------------------------------------------- exercise names

def _catalogue_names():
    """Display names of the built-in exercises and warm-up / cool-down moves, by key."""
    out = {}
    try:
        for m in re.finditer(r'\bex\("([^"]+)",\s*Equipment\.', g.CATALOG_KT.read_text()):
            out[key(m.group(1))] = m.group(1)
        for m in re.finditer(r'CatalogExercise\("([^"]+)"', g.MOBILITY_KT.read_text()):
            out.setdefault(key(m.group(1)), m.group(1))
    except OSError:
        pass
    return out


CATALOGUE_NAMES = {}
g = None  # the server module, see bind()


def bind(server_module):
    """Called by server.py with itself (importing it here would load a second copy when it runs as a script)."""
    global g, CATALOGUE_NAMES
    g = server_module
    CATALOGUE_NAMES = _catalogue_names()


def key(name):
    return (name or "").strip().lower()


def known_name(name):
    """The exercise's name as the catalogue (or your own exercises) spells it; an error names close ones."""
    if not name or not str(name).strip():
        raise g.UserError("An exercise needs a name.")
    names = dict(CATALOGUE_NAMES)
    for _, c in g.coll("exercises"):
        if c.get("name"):
            names[key(c["name"])] = c["name"]
    k = key(name)
    if k in names:
        return names[k]
    close = difflib.get_close_matches(k, list(names), n=5, cutoff=0.5)
    close += [n for n in names if k in n and n not in close][:5]
    hint = f" Close: {', '.join(names[c] for c in close)}." if close else ""
    raise g.UserError(f"No exercise called {name!r} in the catalogue or your own exercises.{hint} "
                    "Add new ones in the app first.")


# ---------------------------------------------------------------- set labels

SET_RE = re.compile(
    r"^(?:(?P<warm>warm-?up|w)\s*:?\s+)?"
    r"(?:(?P<kg>\d+(?:[.,]\d+)?)\s*(?:kg)?\s*[x×*]\s*)?"
    r"(?P<n>\d+)\s*(?P<unit>reps?|s|sec|secs|seconds?|m|metres?|meters?|kg)?$",
    re.I,
)


def parse_set(label):
    """'10x12', '2.5 x 12', 'warm-up 40x12', '12 reps', '12', '30s', '10x30s', '20x40m', '10 kg' -> dict."""
    s = str(label).strip()
    m = SET_RE.match(s)
    if not m:
        raise g.UserError(f"Can't read the set {label!r}. Use e.g. \"10x12\", \"12 reps\", \"warm-up 40x12\" or \"30s\".")
    kg = float(m.group("kg").replace(",", ".")) if m.group("kg") else None
    n = int(m.group("n"))
    unit = (m.group("unit") or "").lower()
    if unit == "kg":
        if kg is not None:
            raise g.UserError(f"Can't read the set {label!r}.")
        return {"weight": float(n), "reps": None, "warmUp": bool(m.group("warm"))}
    return {"weight": kg, "reps": n, "warmUp": bool(m.group("warm"))}


def set_docs(ex_id, uid, labels, updated_at):
    """Ticked set documents for one person, warm-ups first (ordered as the app does)."""
    out, warm, work = [], 0, 0
    for label in labels or []:
        p = parse_set(label)
        if p["warmUp"]:
            order, warm = WARM_UP_ORDER + warm, warm + 1
        else:
            order, work = work, work + 1
        out.append({"id": new_id(), "exerciseId": ex_id, "uid": uid, "order": order, "weight": p["weight"],
                    "reps": p["reps"], "done": True, "updatedBy": uid, "updatedAt": updated_at, "warmUp": p["warmUp"]})
    return out


def label_of(s, unit=""):
    """unit: "s" for holds (reps are seconds), "m" for carries (reps are metres)."""
    wt, reps = s.get("weight"), s.get("reps")
    n = f"{reps}{unit}" if unit else reps
    lab = f"{wt:g}x{n}" if wt is not None and reps is not None else (f"{wt:g} kg" if wt is not None else (n if unit else f"{reps} reps"))
    return ("warm-up " if s.get("warmUp") else "") + lab + ("" if s.get("done") else " (not ticked)")


# ---------------------------------------------------------------- refinish (WeightMemory.refinish)

def weight_keys(name, gym_id, brand, one_side=False, grip=None, hold=False):
    gk = (grip or "").strip().lower() or None
    k = key(name) + ("~iso" if one_side else "") + ("~hold" if hold else "") + (f"~{gk}" if gk else "")
    return ([f"{k}@{gym_id}@{brand.strip().lower()}"] if brand is not None else []) + [f"{k}@{gym_id}"]


def ex_keys(w, ex, home):
    return weight_keys(ex.get("name", ""), ex.get("gymId") or w.get("gymId") or home, ex.get("brand"),
                       bool(ex.get("isometric")), ex.get("grip"), bool(ex.get("hold")))


def counts(s):
    return bool(s.get("done")) and not s.get("warmUp")


def best_of(p):
    if p.get("hold"):
        return float(p["topReps"]) if p.get("topReps") is not None else None
    return p.get("topWeight")


def top_set(sets, hold):
    if not sets:
        return None
    if hold:
        return max(sets, key=lambda s: (s.get("reps") if s.get("reps") is not None else -1,
                                        s.get("weight") if s.get("weight") is not None else -1.0))
    return max(sets, key=lambda s: (s.get("weight") if s.get("weight") is not None else -1.0,
                                    s.get("reps") if s.get("reps") is not None else -1))


def progress_points(w, sets, at, home):
    out = []
    for member in dict.fromkeys(s["uid"] for s in sets):
        for ex in w.get("exercises", []):
            if not key(ex.get("name")):
                continue
            counted = [s for s in sets if s["uid"] == member and s["exerciseId"] == ex["id"] and counts(s)]
            if not counted:
                continue
            gym_id = ex.get("gymId") or w.get("gymId") or home
            top = top_set(counted, bool(ex.get("hold")))
            out.append({
                "id": f"{w['id']}_{member}_{ex['id']}", "workoutId": w["id"], "uid": member,
                "exercise": ex["name"], "exerciseKey": key(ex["name"]), "setupKey": ex_keys(w, ex, home)[0],
                "gymId": gym_id, "brand": ex.get("brand"), "isometric": bool(ex.get("isometric")),
                "hold": bool(ex.get("hold")), "grip": ex.get("grip"), "at": at,
                "topWeight": top.get("weight") if top else None, "topReps": top.get("reps") if top else None,
                "volume": float(sum((s.get("weight") or 0.0) * (s.get("reps") or 0) for s in counted)),
                "sets": len(counted),
            })
    return out


def _perf(sets_, at):
    return {"sets": [{"weight": s.get("weight"), "reps": s.get("reps")} for s in sets_], "at": at}


def refinish(w, sets, all_progress, memory, home, links, own_equipment):
    """(memory changes by uid, progress upserts, progress ids to delete, prs): see WeightMemory.refinish."""
    at = w.get("finishedAt")
    if not at:
        return {}, [], [], w.get("prs") or {}
    points = progress_points(w, sets, at, home)
    others = [p for p in all_progress if p.get("workoutId") != w["id"]]
    old = [p for p in all_progress if p.get("workoutId") == w["id"]]
    new_ids = {p["id"] for p in points}
    delete_ids = [p["id"] for p in old if p["id"] not in new_ids]

    prs = {}
    for p in points:
        top = best_of(p)
        if top is None:
            continue
        # Linked machines and free weights count as one at every gym, as in the app.
        machine = g.machine_of(p, links, own_equipment, {})[0]
        prev = [best_of(o) for o in others if o.get("uid") == p["uid"] and o.get("at", 0) < at
                and g.machine_of(o, links, own_equipment, {})[0] == machine]
        prev = [x for x in prev if x is not None]
        if prev and top > max(prev):
            prs.setdefault(p["uid"], []).append(p["exercise"])

    changed = {}
    for member in dict.fromkeys([s["uid"] for s in sets] + [p["uid"] for p in old]):
        existing = memory.get(member) or {}
        weights = dict(existing.get("weights") or {})
        last = dict(existing.get("last") or {})
        best = dict(existing.get("best") or {})
        for setup in dict.fromkeys(p["setupKey"] for p in points + old if p["uid"] == member):
            vals = [best_of(p) for p in others + points if p.get("uid") == member and p.get("setupKey") == setup]
            vals = [v for v in vals if v is not None]
            if vals:
                best[setup] = max(vals)
            else:
                best.pop(setup, None)
        current = {k for ex in w.get("exercises", []) for k in ex_keys(w, ex, home)}
        for k in [k for k, v in last.items() if (v or {}).get("at") == at and k not in current]:
            before = [p for p in others if p.get("uid") == member and p.get("at", 0) < at and p.get("topWeight") is not None
                      and k in weight_keys(p.get("exercise", ""), p.get("gymId"), p.get("brand"), bool(p.get("isometric")),
                                           p.get("grip"), bool(p.get("hold")))]
            if before:
                b = max(before, key=lambda p: p.get("at", 0))
                weights[k] = b["topWeight"]
                last[k] = {"sets": [{"weight": b["topWeight"], "reps": b.get("topReps")}], "at": b["at"]}
            else:
                weights.pop(k, None)
                last.pop(k, None)
        for ex in w.get("exercises", []):
            if not key(ex.get("name")):
                continue
            counted = sorted([s for s in sets if s["uid"] == member and s["exerciseId"] == ex["id"] and counts(s)],
                             key=lambda s: s.get("order", 0))
            if not counted:
                continue
            for k in ex_keys(w, ex, home):
                if ((last.get(k) or {}).get("at") or float("-inf")) > at:
                    continue
                last[k] = _perf(counted, at)
                weighted = [s for s in counted if s.get("weight") is not None]
                if weighted:
                    weights[k] = weighted[-1]["weight"]
        updated = {"weights": weights, "last": last, "best": best}
        if _norm(updated) != _norm({"weights": existing.get("weights") or {}, "last": existing.get("last") or {},
                                    "best": existing.get("best") or {}}):
            changed[member] = updated
    return changed, points, delete_ids, prs


def _norm(x):
    """Compares stored and computed values alike (10 == 10.0, a missing hold == false)."""
    if isinstance(x, dict):
        return {k: _norm(v) for k, v in x.items()}
    if isinstance(x, list):
        return [_norm(v) for v in x]
    if isinstance(x, bool):
        return x
    if isinstance(x, (int, float)):
        return float(x)
    return x


POINT_DEFAULTS = {"brand": None, "grip": None, "isometric": False, "hold": False, "topWeight": None, "topReps": None,
                  "volume": 0.0, "sets": 0, "gymId": "", "setupKey": ""}


def _point_norm(p):
    """A progress record as the app reads it: fields older records lack take their defaults."""
    return _norm({**POINT_DEFAULTS, **p})


# ---------------------------------------------------------------- workout edits

FLAG_FIELDS = {"one_side": "isometric", "hold": "hold", "grip": "grip", "brand": "brand", "emom_seconds": "emomSeconds",
               "target_sets": "targetSets", "target_reps": "targetReps"}


class Edit:
    """A workout being changed in memory: its document, its sets, and what to write."""

    def __init__(self, wid, w, sets):
        self.wid, self.w, self.sets = wid, w, sets
        self.deleted_sets, self.labels, self.notes = [], {}, []
        self.home = (g.pair()[1].get("homeGymId") or "home")

    def people(self):
        members = list(g.names().keys())
        return [u for u in members if not self.w.get("people") or u in self.w["people"]]

    def uids_for(self, person_key):
        if key(person_key) in ("both", "all", "everyone"):
            return self.people()
        uid = g.person_uid(person_key)
        if uid not in self.people():
            raise g.UserError(f"{g.name_of(uid)} isn't in this workout.")
        return [uid]

    def find(self, ref):
        exs = self.w.get("exercises", [])
        if isinstance(ref, int) or (isinstance(ref, str) and ref.strip().isdigit()):
            i = int(ref) - 1
            if 0 <= i < len(exs):
                return exs[i]
            raise g.UserError(f"No exercise number {ref}; the workout has {len(exs)}.")
        hits = [e for e in exs if key(e.get("name")) == key(ref)] or [e for e in exs if key(ref) in key(e.get("name"))]
        if len(hits) == 1:
            return hits[0]
        if not hits:
            raise g.UserError(f"No exercise {ref!r} in this workout. It has: {', '.join(e['name'] for e in exs)}.")
        raise g.UserError(f"{ref!r} matches more than one exercise; give its number (1 = first) instead.")

    def place(self, ex, where):
        exs = [e for e in self.w["exercises"] if e is not ex]
        where = (where or "end").strip()
        if where == "end":
            i = len(exs)
        elif where == "start":
            i = 0
        elif where.startswith(("after:", "before:")):
            kind, ref = where.split(":", 1)
            self.w["exercises"] = exs
            other = self.find(ref.strip())
            i = exs.index(other) + (1 if kind == "after" else 0)
        else:
            raise g.UserError(f"Position {where!r}: use \"start\", \"end\", \"after:<exercise>\" or \"before:<exercise>\".")
        exs.insert(i, ex)
        self.w["exercises"] = exs

    def circuit(self, ex, value):
        if value in (None, False, "", "none"):
            ex["circuitId"] = None
            return
        value = str(value)
        if value.startswith("with:"):
            other = self.find(value[5:].strip())
            if not other.get("circuitId"):
                other["circuitId"] = new_id()
            ex["circuitId"] = other["circuitId"]
        else:
            ex["circuitId"] = self.labels.setdefault(value, new_id())

    def replace_sets(self, ex, sets_by_person, at):
        for person, labels in (sets_by_person or {}).items():
            for uid in self.uids_for(person):
                gone = [s for s in self.sets if s["exerciseId"] == ex["id"] and s["uid"] == uid]
                self.deleted_sets += [s["id"] for s in gone]
                self.sets = [s for s in self.sets if s not in gone] + set_docs(ex["id"], uid, labels, at)

    def apply(self, op):
        at = now_ms()
        if "add" in op:
            ex = {"id": new_id(), "name": known_name(op["add"]), "targetSets": None, "targetReps": None, "gymId": None,
                  "brand": None, "isometric": False, "hold": False, "grip": None, "emomSeconds": None, "circuitId": None}
            self.w.setdefault("exercises", [])
            self.place(ex, op.get("position", "end"))
            self.set_flags(ex, op)
            self.replace_sets(ex, op.get("sets"), at)
            if "circuit" in op:
                self.circuit(ex, op["circuit"])
            work = [s for s in self.sets if s["exerciseId"] == ex["id"] and not s["warmUp"]]
            per = [sum(1 for s in work if s["uid"] == u) for u in self.people()]
            defaults = g.pair()[1]
            if ex["targetSets"] is None:
                ex["targetSets"] = max(per) if work else defaults.get("defaultSets", 3)
            if ex["targetReps"] is None:
                ex["targetReps"] = next((s["reps"] for s in sorted(work, key=lambda s: s["order"]) if s["reps"]),
                                        defaults.get("defaultReps", 10))
            return
        if "exercise" in op:
            ex = self.find(op["exercise"])
            if op.get("remove"):
                self.w["exercises"] = [e for e in self.w["exercises"] if e is not ex]
                gone = [s for s in self.sets if s["exerciseId"] == ex["id"]]
                self.deleted_sets += [s["id"] for s in gone]
                self.sets = [s for s in self.sets if s not in gone]
                return
            if op.get("swap_to"):
                ex["name"] = known_name(op["swap_to"])
            self.set_flags(ex, op)
            if "sets" in op:
                self.replace_sets(ex, op["sets"], at)
            if "circuit" in op:
                self.circuit(ex, op["circuit"])
            if op.get("move"):
                self.place(ex, op["move"])
            return
        for part, field in (("warm_up", "warmUp"), ("cool_down", "mobility")):
            if part in op:
                self.cardio(field, op[part], op.get("rounds"))
                return
        raise g.UserError(f"Don't know what to do with {op!r}: each change needs \"add\", \"exercise\", "
                        "\"warm_up\" or \"cool_down\".")

    def set_flags(self, ex, op):
        for arg, field in FLAG_FIELDS.items():
            if arg in op:
                v = op[arg]
                if arg in ("one_side", "hold"):
                    v = bool(v)
                elif arg == "brand" or arg == "grip":
                    v = (v or "").strip() or None
                ex[field] = v
        if "gym" in op:
            ex["gymId"] = gym_id(op["gym"]) if op["gym"] else None
            if ex["gymId"] == (self.w.get("gymId") or self.home):
                ex["gymId"] = None

    def cardio(self, field, moves, rounds=None):
        c = self.w.get(field) or {}
        c = {"exercises": list(c.get("exercises") or []), "rounds": c.get("rounds") or 1,
             "minutes": dict(c.get("minutes") or {}), "health": dict(c.get("health") or {})}
        for name, minutes in (moves or {}).items():
            name_ = known_name(name)
            k = key(name_)
            if not minutes:
                c["exercises"] = [e for e in c["exercises"] if key(e) != k]
                c["minutes"].pop(k, None)
                c["health"].pop(k, None)
                continue
            if all(key(e) != k for e in c["exercises"]):
                c["exercises"].append(name_)
            if c["minutes"].get(k) != int(minutes):
                c["health"].pop(k, None)  # watch figures belonged to the old minutes
            c["minutes"][k] = int(minutes)
        if rounds:
            c["rounds"] = int(rounds)
        self.w[field] = c

    def tidy_circuits(self):
        """Circuit members sit together (where the first one is); a circuit of one is no circuit."""
        exs = self.w.get("exercises", [])
        out, seen = [], set()
        for e in exs:
            cid = e.get("circuitId")
            if not cid:
                out.append(e)
            elif cid not in seen:
                seen.add(cid)
                out += [x for x in exs if x.get("circuitId") == cid]
        for e in out:
            if e.get("circuitId") and sum(1 for x in out if x.get("circuitId") == e["circuitId"]) < 2:
                e["circuitId"] = None
        self.w["exercises"] = out


def gym_id(name):
    gs = g.gyms()
    for gid, n in gs.items():
        if key(n) == key(name) or gid == name:
            return gid
    hits = [gid for gid, n in gs.items() if key(name) in key(n)]
    if len(hits) == 1:
        return hits[0]
    raise g.UserError(f"No gym {name!r}. Gyms: {', '.join(gs.values())}.")


class Seen:
    """The version of everything an edit was worked out from, to check nothing changed before it's saved."""

    def __init__(self):
        self.docs, self.colls = {}, {}

    def doc(self, path):
        snap = g.db().document(path).get()
        self.docs[path] = snap.update_time if snap.exists else None
        return snap

    def coll(self, path):
        snaps = list(g.db().collection(path).stream())
        self.colls[path] = {d.id: d.update_time for d in snaps}
        return snaps

    def check(self, db, tx):
        for path, version in self.docs.items():
            snap = db.document(path).get(transaction=tx)
            if (snap.update_time if snap.exists else None) != version:
                raise g.UserError(CHANGED)
        for path, versions in self.colls.items():
            if {d.id: d.update_time for d in db.collection(path).stream(transaction=tx)} != versions:
                raise g.UserError(CHANGED)


CHANGED = ("The workout or the remembered weights changed in the app while this was being worked out, so nothing was "
           "saved. Look at the workout again (get_workout) and retry.")
MAX_WRITES = 500  # in one Firestore transaction


def load_workout(wid, seen):
    pid, _ = g.pair()
    doc = seen.doc(f"partnerships/{pid}/workouts/{wid}")
    if not doc.exists:
        raise g.UserError(f"No workout {wid!r}.")
    return doc.to_dict(), [s.to_dict() for s in seen.coll(f"partnerships/{pid}/workouts/{wid}/sets")]


def save(edit, before, before_sets, seen, dry_run):
    """
    Works out the progress records etc., then writes it all at once (or only reports it). [before] is the
    stored workout, None for a new one; only its changed fields are written. If the app changed any of what
    this was worked out from ([seen]), nothing is saved.
    """
    pid, _ = g.pair()
    w = edit.w
    edit.tidy_circuits()
    memory = {d.id: d.to_dict() or {} for d in seen.coll(f"partnerships/{pid}/lastWeights")}
    progress = [p for _, p in g.coll("progress")]
    own_equipment = {key(c.get("name")): c.get("equipment") for _, c in g.coll("exercises")}
    mem, points, delete_ids, prs = refinish(w, edit.sets, progress, memory, edit.home, g.machine_links(), own_equipment)
    old_points = {p["id"]: p for p in progress if p.get("workoutId") == w["id"]}
    upserts = [p for p in points if p["id"] not in old_points or _point_norm(old_points[p["id"]]) != _point_norm(p)]
    before_by_id = {s["id"]: s for s in before_sets}
    new_sets = [s for s in edit.sets if s["id"] not in before_by_id]
    if w.get("finishedAt"):
        w["prs"] = prs

    result = {"workout": summary(edit), "writes": {
        "new_sets": len(new_sets), "deleted_sets": len(edit.deleted_sets),
        "progress_records_saved": len(upserts), "progress_records_deleted": len(delete_ids),
        "remembered_weights_updated_for": [g.name_of(u) for u in mem]},
        "personal_bests": {g.name_of(u): v for u, v in prs.items()}}
    if dry_run:
        result["dry_run"] = "Nothing was written."
        return result

    db = wdb()
    base = f"partnerships/{pid}"
    wref = db.document(f"{base}/workouts/{w['id']}")
    ops = []
    if before is None:
        ops.append(lambda b: b.set(wref, w))
    else:
        fields = {k: w[k] for k in ("exercises", "warmUp", "mobility", "name", "prs") if k in w and w[k] != before.get(k)}
        if fields:
            ops.append(lambda b: b.update(wref, fields))
    for sid in edit.deleted_sets:
        ops.append(lambda b, sid=sid: b.delete(db.document(f"{base}/workouts/{w['id']}/sets/{sid}")))
    for s in new_sets:
        ops.append(lambda b, s=s: b.set(db.document(f"{base}/workouts/{w['id']}/sets/{s['id']}"), s))
    for p in upserts:
        ops.append(lambda b, p=p: b.set(db.document(f"{base}/progress/{p['id']}"), p))
    for i in delete_ids:
        ops.append(lambda b, i=i: b.delete(db.document(f"{base}/progress/{i}")))
    for uid, lw in mem.items():
        ops.append(lambda b, uid=uid, lw=lw: b.set(db.document(f"{base}/lastWeights/{uid}"), lw))
    if len(ops) > MAX_WRITES:
        raise g.UserError(f"That's {len(ops)} changes at once (at most {MAX_WRITES}); split it into smaller edits.")
    from google.cloud import firestore

    @firestore.transactional
    def commit(tx):
        seen.check(db, tx)
        for op in ops:
            op(tx)

    if ops:
        commit(db.transaction())
    result["saved"] = True
    return result


def summary(edit):
    w = edit.w
    out = {"id": w["id"], "name": w.get("name"), "date": g.stamp(w.get("startedAt")),
           "warm_up": g.circuit(w.get("warmUp")), "cool_down": g.circuit(w.get("mobility")), "exercises": []}
    for e in w.get("exercises", []):
        item = {"name": e["name"], "target": f"{e.get('targetSets')}x{e.get('targetReps')}"}
        for arg, field in FLAG_FIELDS.items():
            if field not in ("targetSets", "targetReps") and e.get(field):
                item[arg] = e[field]
        if e.get("circuitId"):
            item["circuit"] = e["circuitId"][:6]
        sets = sorted([s for s in edit.sets if s["exerciseId"] == e["id"]], key=lambda s: s.get("order", 0))
        unit = "s" if e.get("hold") else ("m" if g.is_carry(e.get("name")) else "")
        item["sets"] = {g.name_of(u): [label_of(s, unit) for s in sets if s["uid"] == u] for u in edit.people()
                        if any(s["uid"] == u for s in sets)}
        out["exercises"].append(item)
    return out


# ---------------------------------------------------------------- tools

def t_edit_workout(args):
    wid = args.get("id")
    if not wid:
        raise g.UserError("Give a workout id (from list_workouts).")
    seen = Seen()
    w, sets = load_workout(wid, seen)
    before = copy.deepcopy(w)
    edit = Edit(wid, w, list(sets))
    if args.get("name"):
        w["name"] = args["name"].strip()
    for op in args.get("changes") or []:
        edit.apply(op)
    return save(edit, before, sets, seen, bool(args.get("dry_run")))


def parse_when(s):
    for fmt in ("%Y-%m-%d %H:%M", "%Y-%m-%dT%H:%M", "%Y-%m-%d"):
        try:
            return int(datetime.strptime(s.strip(), fmt).replace(tzinfo=g.TZ).timestamp() * 1000)
        except (ValueError, AttributeError):
            pass
    raise g.UserError(f"Start {s!r}: use \"YYYY-MM-DD HH:MM\".")


def t_log_workout(args):
    if not args.get("name") or not args.get("start"):
        raise g.UserError("A new workout needs a name and a start (\"YYYY-MM-DD HH:MM\").")
    start = parse_when(args["start"])
    minutes = int(args.get("minutes") or 60)
    _, p = g.pair()
    people = []
    if args.get("person"):
        people = [g.person_uid(args["person"])]
    empty = {"exercises": [], "rounds": 1, "minutes": {}, "health": {}}
    wid = new_id()
    w = {"id": wid, "planId": None, "name": args["name"].strip(),
         "gymId": gym_id(args["gym"]) if args.get("gym") else (p.get("homeGymId") or "home"),
         "exercises": [], "startedAt": start, "finishedAt": start + minutes * 60000, "prs": {},
         "warmUp": dict(empty), "mobility": dict(empty), "people": people, "health": {}}
    edit = Edit(wid, w, [])
    for op in args.get("changes") or []:
        edit.apply(op)
    return save(edit, None, [], Seen(), bool(args.get("dry_run")))


def plan_exercise(item, labels):
    ex = {"id": new_id(), "name": known_name(item.get("name")), "sets": int(item.get("sets") or 3),
          "reps": int(item.get("reps") or 10), "brand": (item.get("brand") or "").strip() or None,
          "isometric": bool(item.get("one_side")), "hold": bool(item.get("hold")),
          "grip": (item.get("grip") or "").strip() or None, "emomSeconds": item.get("emom_seconds"), "circuitId": None}
    if item.get("circuit"):
        ex["circuitId"] = labels.setdefault(str(item["circuit"]), new_id())
    return ex


def t_save_plan(args):
    name = (args.get("name") or "").strip()
    if not name or not args.get("exercises"):
        raise g.UserError("A plan needs a name and exercises.")
    existing = [(pid_, pl) for pid_, pl in g.coll("plans") if key(pl.get("name")) == key(name)]
    if existing and not args.get("replace"):
        raise g.UserError(f"There's already a plan called {existing[0][1].get('name')!r}. Pass replace: true to overwrite it.")
    labels = {}
    exercises = [plan_exercise(i, labels) for i in args["exercises"]]
    edit_like = Edit("", {"exercises": [{"circuitId": e["circuitId"]} for e in exercises]}, [])
    # A circuit's exercises sit together, as in workouts.
    order = {id(x): e for x, e in zip(edit_like.w["exercises"], exercises)}
    edit_like.tidy_circuits()
    exercises = [dict(order[id(x)], circuitId=x["circuitId"]) for x in edit_like.w["exercises"]]

    def cardio(moves):
        c = {"exercises": [], "rounds": 1, "minutes": {}, "health": {}}
        for m in moves or []:
            if isinstance(m, dict):
                n = known_name(m.get("name"))
                c["exercises"].append(n)
                if m.get("minutes"):
                    c["minutes"][key(n)] = int(m["minutes"])
            else:
                c["exercises"].append(known_name(m))
        return c

    plan_id = existing[0][0] if existing else new_id()
    plan = {"id": plan_id, "name": name, "exercises": exercises, "updatedAt": now_ms(),
            "warmUp": cardio(args.get("warm_up")), "mobility": cardio(args.get("cool_down"))}
    out = {"plan": {"name": name, "replaces_existing": bool(existing),
                    "warm_up": plan["warmUp"]["exercises"], "cool_down": plan["mobility"]["exercises"],
                    "exercises": [f"{e['name']} {e['sets']}x{e['reps']}"
                                  + "".join(f", {k}" for k, f in (("one side", "isometric"), ("hold", "hold")) if e[f])
                                  + (f", {e['grip']}" if e["grip"] else "") + (f", {e['brand']}" if e["brand"] else "")
                                  + (f", EMOM {e['emomSeconds']} s" if e["emomSeconds"] else "")
                                  + (f", circuit {e['circuitId'][:6]}" if e["circuitId"] else "") for e in exercises]}}
    if args.get("dry_run"):
        out["dry_run"] = "Nothing was written."
        return out
    pid, _ = g.pair()
    wdb().document(f"partnerships/{pid}/plans/{plan_id}").set(plan)
    out["saved"] = True
    return out


SETS = {"type": "object", "description": "Sets per person: {\"Chris\": [\"10x12\", ...], \"Graciela\": [...]} or "
        "{\"both\": [...]}. A set is \"kg x reps\" (\"2.5x12\"), \"12 reps\" (no weight), \"warm-up 40x12\", or for "
        "holds seconds (\"30s\", \"10x30s\"), for carries metres (\"20x40m\"). All are saved ticked. Replaces that "
        "person's sets for the exercise.",
        "additionalProperties": {"type": "array", "items": {"type": "string"}}}
EX_FLAGS = {
    "one_side": {"type": "boolean", "description": "One arm or leg at a time (sets are per side)"},
    "hold": {"type": "boolean", "description": "A timed hold: reps are seconds"},
    "grip": {"type": "string", "description": "e.g. \"Single handle\", \"Rope\", \"V-handle\", \"Wide grip\"; empty clears"},
    "brand": {"type": "string", "description": "Machine brand, e.g. \"Technogym\", \"gym80\"; empty clears"},
    "emom_seconds": {"type": ["integer", "null"], "description": "EMOM interval; null turns it off"},
    "gym": {"type": "string", "description": "Only when this exercise was done at another gym"},
    "target_sets": {"type": "integer"}, "target_reps": {"type": "integer"},
    "circuit": {"type": ["string", "null"], "description": "A label: exercises given the same label in this call form one "
                "circuit/superset. \"with:<exercise>\" joins that exercise's circuit. null or \"none\" takes it out."},
}
CHANGES = {"type": "array", "description": "Applied in order. Each item is one of: "
           "{\"add\": <catalogue name>, \"sets\": ..., \"position\": \"end\"|\"start\"|\"after:<exercise>\"|\"before:<exercise>\", ...flags}; "
           "{\"exercise\": <name or 1-based number>, \"sets\": ..., \"move\": <position>, \"swap_to\": <name>, \"remove\": true, ...flags}; "
           "{\"warm_up\": {<move>: minutes, ...}, \"rounds\": n} or {\"cool_down\": {...}} (0 or null removes a move).",
           "items": {"type": "object", "properties": {
               "add": {"type": "string"}, "exercise": {"type": ["string", "integer"]}, "sets": SETS,
               "position": {"type": "string"}, "move": {"type": "string"}, "swap_to": {"type": "string"},
               "remove": {"type": "boolean"}, "warm_up": {"type": "object"}, "cool_down": {"type": "object"},
               "rounds": {"type": "integer"}, **EX_FLAGS}}}
DRY = {"type": "boolean", "description": "Only report what would change; write nothing"}

TOOLS = [
    ("edit_workout", "WRITES. Change a logged workout: add exercises with their sets, replace someone's sets, change an "
     "exercise's setup (one side, grip, brand, hold, EMOM, gym), move, swap or remove exercises, link circuits/supersets, "
     "set warm-up or cool-down minutes, rename it. Then saves progress records, personal bests and remembered weights "
     "again as the app does after a fix in History. Exercise names must be in the catalogue or your own exercises. "
     "Returns the workout as it now is.",
     {"id": {"type": "string", "description": "Workout id from list_workouts"}, "name": {"type": "string"},
      "changes": CHANGES, "dry_run": DRY}, t_edit_workout),
    ("log_workout", "WRITES. Log a whole finished workout that wasn't recorded in the app, with the same changes list as "
     "edit_workout (mostly \"add\" items). Both people unless person is given.",
     {"name": {"type": "string"}, "start": {"type": "string", "description": "YYYY-MM-DD HH:MM, local time"},
      "minutes": {"type": "integer", "description": "Length, default 60"},
      "gym": {"type": "string", "description": "Gym name; default the home gym"},
      "person": {"type": "string", "description": "Just this person (a \"Just me\" workout)"},
      "changes": CHANGES, "dry_run": DRY}, t_log_workout),
    ("save_plan", "WRITES. Create a plan (or replace one with the same name, with replace: true).",
     {"name": {"type": "string"}, "replace": {"type": "boolean"},
      "exercises": {"type": "array", "items": {"type": "object", "properties": {
          "name": {"type": "string"}, "sets": {"type": "integer"}, "reps": {"type": "integer"},
          **{k: v for k, v in EX_FLAGS.items() if k not in ("gym", "target_sets", "target_reps")}}}},
      "warm_up": {"type": "array", "description": "Moves: names or {\"name\", \"minutes\"}", "items": {}},
      "cool_down": {"type": "array", "items": {}}, "dry_run": DRY}, t_save_plan),
]
