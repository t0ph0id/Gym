"""Offline tests for writer.py's recalculation (no Firestore, no keys needed to pass).

Run: .venv/bin/python -m unittest test_writer
The same cases as WeightMemoryTest.editingKeepsBestsAgainstOtherGyms in the app: keep in sync.
"""
import unittest

import server  # noqa: F401 - writer needs its helpers
import writer


def bests(name, earlier_weight, links=None):
    """Bests after recalculating an 80 kg set at "home", with an earlier session at "other"."""
    w = {"id": "w1", "gymId": "home", "startedAt": 1, "finishedAt": 100, "exercises": [{"id": "e1", "name": name}]}
    sets = [{"id": "s1", "exerciseId": "e1", "uid": "me", "order": 0, "weight": 80.0, "reps": 5, "done": True}]
    earlier = {"id": "w0_me_e1", "workoutId": "w0", "uid": "me", "exercise": name, "at": 50,
               "setupKey": f"{name.lower()}@other", "gymId": "other", "topWeight": earlier_weight, "topReps": 5}
    return writer.refinish(w, sets, [earlier], {}, "home", links or {}, {})[3]


class RefinishBests(unittest.TestCase):
    links = {"leg press@home": "leg press@home", "leg press@other": "leg press@home"}

    def test_free_weight_beaten_at_another_gym(self):
        self.assertEqual(bests("Deadlift", 70.0), {"me": ["Deadlift"]})

    def test_free_weight_heavier_at_another_gym(self):
        self.assertEqual(bests("Deadlift", 90.0), {})

    def test_linked_machine(self):
        self.assertEqual(bests("Leg press", 70.0, self.links), {"me": ["Leg press"]})

    def test_unlinked_machine_is_not_compared(self):
        self.assertEqual(bests("Leg press", 70.0), {})


if __name__ == "__main__":
    unittest.main()
