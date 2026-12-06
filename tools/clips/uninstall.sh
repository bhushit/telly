#!/bin/zsh
# Removes the Telly clips jobs. Keeps the data folder (state and feed) unless --all is given.
for job in dev.telly.clips dev.telly.clips-serve; do
  launchctl bootout "gui/$(id -u)/$job" 2>/dev/null || true
  rm -f "$HOME/Library/LaunchAgents/$job.plist"
done
[ "$1" = "--all" ] && rm -rf "$HOME/Library/Application Support/telly-clips"
echo "Removed."
