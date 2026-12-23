"""Which backups are kept. Run in this folder: ../gym-mcp/.venv/bin/python -m unittest test_backup"""
import datetime as dt
import unittest

from backup import to_remove


def names(first, count, step=1):
    d = dt.date.fromisoformat(first)
    return [f"gym-backup-{d - dt.timedelta(days=i * step)}.json" for i in range(count)]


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
