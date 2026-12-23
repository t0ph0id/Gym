"""Tests for writer.py: the recalculation, and every write tool against Google's local Firestore emulator.

Run: .venv/bin/python -m unittest test_writer
Never touches the real database: the key paths are pointed at nothing and both clients at the emulator
(the jar tools/rules_test.py uses). RefinishBests has the same cases as
WeightMemoryTest.editingKeepsBestsAgainstOtherGyms in the app: keep in sync.
"""
import os
import sys
import unittest
from pathlib import Path

os.environ["GYM_MCP_KEY"] = os.environ["GYM_MCP_WRITE_KEY"] = "/nonexistent/no-key-in-tests.json"
sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import rules_test  # noqa: E402 - starts the emulator
import server  # noqa: E402
import writer  # noqa: E402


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


HOUR = 3_600_000
PAIR = "partnerships/p1"


class Tools(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.proc, port = rules_test.start_emulator()
        os.environ["FIRESTORE_EMULATOR_HOST"] = f"127.0.0.1:{port}"
        from google.auth.credentials import AnonymousCredentials
        from google.cloud import firestore
        cls.db = firestore.Client(project=rules_test.PROJECT, credentials=AnonymousCredentials())
        server._db = writer._wdb = cls.db

    @classmethod
    def tearDownClass(cls):
        cls.proc.kill()
        cls.proc.wait()
        os.environ.pop("FIRESTORE_EMULATOR_HOST", None)
        server._db = writer._wdb = None

    def setUp(self):
        for name in ("workouts", "plans", "progress", "lastWeights", "gyms", "exercises"):
            for d in self.db.collection(f"{PAIR}/{name}").list_documents():
                self.db.recursive_delete(d)
        server._pair = None
        self.put(PAIR, {"members": ["u1", "u2"], "names": {"u1": "Tester", "u2": "Partner"}, "homeGymId": "home"})
        self.put(f"{PAIR}/gyms/home", {"name": "Home gym"})
        # An earlier session, then the one the tests edit, both saved through the tool itself.
        self.log("Earlier", "2026-01-01 10:00", "70x5")
        self.wid = self.log("Test day", "2026-01-08 10:00", "80x5")

    def put(self, path, data):
        self.db.document(path).set(data)

    def get(self, path):
        return self.db.document(f"{PAIR}/{path}").get().to_dict()

    def all(self, name):
        return [d.to_dict() for d in self.db.collection(f"{PAIR}/{name}").stream()]

    def log(self, name, start, *sets):
        r = writer.t_log_workout({"name": name, "start": start, "person": "Tester",
                                  "changes": [{"add": "deadlift", "sets": {"Tester": list(sets)}}]})
        self.assertTrue(r["saved"])
        return r["workout"]["id"]

    def edit(self, *changes, **more):
        return writer.t_edit_workout({"id": self.wid, "changes": list(changes), **more})

    def test_log_saves_everything_finishing_does(self):
        w = self.get(f"workouts/{self.wid}")
        self.assertEqual((w["finishedAt"] - w["startedAt"], w["people"], w["prs"]), (HOUR, ["u1"], {"u1": ["Deadlift"]}))
        self.assertEqual([(s["weight"], s["reps"], s["done"]) for s in self.all(f"workouts/{self.wid}/sets")], [(80.0, 5, True)])
        lw = self.get("lastWeights/u1")
        self.assertEqual((lw["weights"]["deadlift@home"], lw["best"]["deadlift@home"]), (80.0, 80.0))
        self.assertEqual(sorted(p["topWeight"] for p in self.all("progress")), [70.0, 80.0])

    def test_edit_replaces_sets_and_works_everything_out_again(self):
        self.edit({"exercise": "Deadlift", "sets": {"Tester": ["warm-up 40x5", "60x5", "65x5"]}})
        sets = sorted(self.all(f"workouts/{self.wid}/sets"), key=lambda s: s["order"])
        self.assertEqual([(s["weight"], s["warmUp"]) for s in sets], [(40.0, True), (60.0, False), (65.0, False)])
        self.assertEqual(self.get(f"workouts/{self.wid}")["prs"], {}, "65 is no best after 70")
        lw = self.get("lastWeights/u1")
        self.assertEqual((lw["weights"]["deadlift@home"], lw["best"]["deadlift@home"]), (65.0, 70.0))

    def test_removing_an_exercise_goes_back_to_the_session_before(self):
        self.edit({"exercise": "Deadlift", "remove": True})
        self.assertEqual(self.all(f"workouts/{self.wid}/sets"), [])
        self.assertEqual([p["topWeight"] for p in self.all("progress")], [70.0])
        self.assertEqual(self.get("lastWeights/u1")["weights"]["deadlift@home"], 70.0)

    def test_dry_run_writes_nothing(self):
        before = (self.get(f"workouts/{self.wid}"), self.all("progress"), self.get("lastWeights/u1"))
        r = self.edit({"exercise": "Deadlift", "sets": {"Tester": ["100x5"]}}, dry_run=True)
        self.assertNotIn("saved", r)
        self.assertEqual(before, (self.get(f"workouts/{self.wid}"), self.all("progress"), self.get("lastWeights/u1")))

    def test_only_changed_fields_are_written(self):
        ref = self.db.document(f"{PAIR}/workouts/{self.wid}")
        from google.cloud import firestore
        ref.update({"warmUp": firestore.DELETE_FIELD, "somethingNew": 1})
        self.edit(name="Renamed")
        w = ref.get().to_dict()
        self.assertEqual((w["name"], w["somethingNew"]), ("Renamed", 1))
        self.assertNotIn("warmUp", w, "a missing field isn't stored as null")

    def change_while_editing(self, path, data):
        """The app changes something after the edit read it and before it's saved."""
        real = writer.refinish

        def meanwhile(*a):
            self.db.document(f"{PAIR}/{path}").update(data)
            return real(*a)
        writer.refinish = meanwhile
        try:
            with self.assertRaisesRegex(server.UserError, "nothing was saved"):
                self.edit({"exercise": "Deadlift", "sets": {"Tester": ["100x5"]}})
        finally:
            writer.refinish = real

    def test_a_change_in_the_app_meanwhile_is_kept(self):
        set_id = self.all(f"workouts/{self.wid}/sets")[0]["id"]
        for path, data in ((f"workouts/{self.wid}", {"name": "From the phone"}),
                           (f"workouts/{self.wid}/sets/{set_id}", {"reps": 6}),
                           ("lastWeights/u1", {"weights": {"squat@home": 50.0}})):
            with self.subTest(path):
                self.change_while_editing(path, data)
                stored = self.get(path)
                for k, v in data.items():
                    self.assertEqual(stored[k], v)
                self.assertEqual([s["weight"] for s in self.all(f"workouts/{self.wid}/sets")], [80.0])

    def test_errors_save_nothing(self):
        for change in ({"add": "Not an exercise"}, {"exercise": "Leg press"}, {"exercise": "Deadlift", "sets": {"Tester": ["heavy"]}}):
            with self.subTest(change), self.assertRaises(server.UserError):
                self.edit(change)
        self.assertEqual([s["weight"] for s in self.all(f"workouts/{self.wid}/sets")], [80.0])

    def test_save_plan(self):
        plan = {"name": "Pull", "exercises": [{"name": "deadlift", "sets": 10, "reps": 2, "emom_seconds": 60},
                                              {"name": "lat pulldown", "circuit": "a"}, {"name": "cable curl", "one_side": True, "circuit": "a"}]}
        writer.t_save_plan(plan)
        with self.assertRaisesRegex(server.UserError, "already a plan"):
            writer.t_save_plan(plan)
        writer.t_save_plan({**plan, "replace": True, "exercises": plan["exercises"][:1]})
        (stored,) = self.all("plans")
        self.assertEqual([(e["name"], e["sets"], e["emomSeconds"]) for e in stored["exercises"]], [("Deadlift", 10, 60)])


if __name__ == "__main__":
    unittest.main()
