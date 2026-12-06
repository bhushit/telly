#!/bin/zsh
# Installs Telly clips on this Mac: a private yt-dlp, a job that refreshes the feed every 6 hours, and a small
# web server on the home network that the TV pulls the feed from. Run again to update; uninstall.sh removes it.
set -e
HERE="${0:A:h}"
DATA="$HOME/Library/Application Support/telly-clips"
AGENTS="$HOME/Library/LaunchAgents"
mkdir -p "$DATA/feed" "$AGENTS"
[ -x "$DATA/venv/bin/yt-dlp" ] || python3 -m venv "$DATA/venv"
"$DATA/venv/bin/pip" -q install --upgrade yt-dlp

cat > "$AGENTS/dev.telly.clips.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>Label</key><string>dev.telly.clips</string>
  <key>ProgramArguments</key><array>
    <string>/bin/zsh</string><string>-c</string>
    <string>"$DATA/venv/bin/pip" -q install --upgrade yt-dlp; /opt/homebrew/bin/python3 -I "$HERE/clips.py"</string>
  </array>
  <key>StartInterval</key><integer>21600</integer>
  <key>RunAtLoad</key><true/>
  <key>StandardOutPath</key><string>$DATA/clips.log</string>
  <key>StandardErrorPath</key><string>$DATA/clips.log</string>
</dict></plist>
PLIST

cat > "$AGENTS/dev.telly.clips-serve.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
  <key>Label</key><string>dev.telly.clips-serve</string>
  <key>ProgramArguments</key><array>
    <string>/opt/homebrew/bin/python3</string><string>-I</string><string>-m</string><string>http.server</string>
    <string>8787</string><string>--directory</string><string>$DATA/feed</string>
  </array>
  <key>KeepAlive</key><true/>
  <key>RunAtLoad</key><true/>
  <key>StandardErrorPath</key><string>$DATA/serve.log</string>
</dict></plist>
PLIST

for job in dev.telly.clips-serve dev.telly.clips; do
  launchctl bootout "gui/$(id -u)/$job" 2>/dev/null || true
  launchctl bootstrap "gui/$(id -u)" "$AGENTS/$job.plist"
done
echo "Installed. Feed: http://$(scutil --get LocalHostName).local:8787/clips.json  Log: $DATA/clips.log"
