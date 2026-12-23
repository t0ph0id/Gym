# Gym MCP server

Questions about the Gym app's data (Firestore) from Claude: workouts, one exercise's history,
training balance per muscle group, plans. And, with a second key, logging or fixing workouts and
saving plans, so nothing has to be typed in on the phone.

Read tools: `gym_overview`, `list_workouts`, `get_workout`, `exercise_history`, `training_balance`.

Write tools (`writer.py`): `edit_workout` (add exercises with their sets, replace sets, change setup,
move, swap, remove, link circuits, warm-up minutes), `log_workout` (a whole workout that wasn't
recorded) and `save_plan`. Each takes `dry_run` to see what would change without writing. After a
workout changes they save its progress records, personal bests and remembered weights again exactly as
the app does after a fix in History (`writer.refinish` is a copy of `WeightMemory.refinish`: keep
the two in sync).

## Set-up

1. A read-only key: Google Cloud console → project `gym-cdgmp` → IAM & Admin → Service accounts →
   Create service account (e.g. `gym-reader`) with the role **Cloud Datastore Viewer** → its Keys tab →
   Add key → JSON. Save it as `~/.config/gym-mcp/service-account.json` (never in this repo).
2. For the write tools, a second key: the same steps with another service account (e.g.
   `gym-writer`) and the role **Cloud Datastore User**, saved as `~/.config/gym-mcp/writer.json`.
   Without it the write tools only work with `dry_run`.
3. Python environment (macOS's own Python 3.9 is enough):
   ```bash
   /usr/bin/python3 -m venv tools/gym-mcp/.venv
   tools/gym-mcp/.venv/bin/pip install -r tools/gym-mcp/requirements.txt
   ```
4. Claude Code: user-level server `gym` in `~/.claude.json` (`mcpServers`), command
   `tools/gym-mcp/.venv/bin/python tools/gym-mcp/server.py` (absolute paths). New sessions pick it up.

Try a tool without Claude:

```bash
tools/gym-mcp/.venv/bin/python tools/gym-mcp/server.py --try training_balance '{"person":"Chris"}'
```

Settings: `GYM_MCP_KEY` (key path), `GYM_MCP_WRITE_KEY` (write key path), `GYM_PARTNERSHIP` (if there's more than one pair),
`GYM_MCP_TZ` (default Europe/Zurich).

An edit is saved in one transaction: if the app changed the workout, its sets or the remembered weights
while the edit was being worked out, nothing is saved and the tool says so.

**Tests:** `.venv/bin/python -m unittest test_writer`, on the local Firestore emulator that
`tools/rules_test.py` uses (needs Java 25+); no key used.
