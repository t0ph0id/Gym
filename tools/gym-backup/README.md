# Daily backup

`backup.py` saves everything in the pair (workouts and sets, plans, gyms, progress, remembered
weights, machine notes, own exercises, recipes) and both profiles to
`~/Documents/Gym backups/gym-backup-YYYY-MM-DD.json`, keeping the newest 14 and one a week for 12 weeks. It uses the gym MCP
server's read-only service account and venv, so it can't change anything in Firestore.

It runs every day at 20:00 through launchd (`local.gym.backup.plist`, a copy of
`~/Library/LaunchAgents/local.gym.backup.plist`); if the Mac was asleep, at the next wake.
Output goes to `~/Library/Logs/gym-backup.log`.

```bash
# run now
launchctl kickstart gui/$(id -u)/local.gym.backup
# install / remove
launchctl bootstrap gui/$(id -u) ~/Library/LaunchAgents/local.gym.backup.plist
launchctl bootout gui/$(id -u)/local.gym.backup
```

A run takes about 3 minutes (one read per document). Test which files are kept: `../gym-mcp/.venv/bin/python -m unittest test_backup` in this folder.
