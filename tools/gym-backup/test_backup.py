"""What a backup holds and which ones are kept. Run in this folder: ../gym-mcp/.venv/bin/python -m unittest test_backup"""
import datetime as dt
import unittest

from backup import dump, to_remove


def names(first, count, step=1):
    d = dt.date.fromisoformat(first)
    return [f"gym-backup-{d - dt.timedelta(days=i * step)}.json" for i in range(count)]


class Doc:
    """A stand-in for a Firestore document: its data (None = only holds collections) and collections."""

    def __init__(self, id, data, **collections):
        self.id, self.data, self.subs = id, data, collections

    def get(self):
        if self.data == "fails":
            raise OSError("no connection")
        return type("Snap", (), {"exists": self.data is not None, "to_dict": lambda _: self.data})()

    def collections(self):
        return [type("Coll", (), {"id": k, "list_documents": lambda _, v=v: v})() for k, v in self.subs.items()]


class Dumped(unittest.TestCase):
    def test_every_level_in_order(self):
        sets = [Doc(f"s{i}", {"weight": i}) for i in range(50)]
        pair = Doc("pair", {"a": 1}, workouts=[Doc("w1", {"name": "Legs"}, sets=sets), Doc("w2", None, sets=[Doc("x", {})])], plans=[])
        self.assertEqual(dump(pair), {
            "id": "pair", "data": {"a": 1}, "collections": {
                "workouts": [
                    {"id": "w1", "data": {"name": "Legs"}, "collections": {"sets": [{"id": f"s{i}", "data": {"weight": i}} for i in range(50)]}},
                    {"id": "w2", "data": None, "collections": {"sets": [{"id": "x", "data": {}}]}},
                ],
                "plans": [],
            },
        })

    def test_a_failed_read_stops_the_backup(self):
        with self.assertRaises(OSError):
            dump(Doc("pair", {}, sets=[Doc("ok", {}), Doc("bad", "fails")]))


class Kept(unittest.TestCase):
    def test_two_weeks_daily_then_one_a_week(self):
        all_ = names("2026-12-23", 200)
        gone = to_remove(all_, 14, 12)
        kept = [n for n in all_ if n not in gone]
        self.assertEqual(kept[:14], all_[:14])
        older = [dt.date.fromisoformat(n[11:21]) for n in kept[14:]]
        self.assertTrue(older and all(d.isoweekday() == 7 for d in older), older)
        self.assertEqual(len({n[11:21] for n in kept}), len(kept))
        self.assertEqual(len({dt.date.fromisoformat(n[11:21]).isocalendar()[:2] for n in kept}), 12)

    def test_the_first_ones_all_stay_and_other_files_are_left_alone(self):
        few = names("2026-12-23", 3, step=2) + ["gym-backup-before-move.json"]
        self.assertEqual(to_remove(few, 14, 12), [])


if __name__ == "__main__":
    unittest.main()
