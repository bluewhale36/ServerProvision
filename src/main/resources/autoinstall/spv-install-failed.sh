#!/bin/sh
# E4-1-c-5 subiquity error-commands. Sends the tail of the installer logs once so that the server can close the
# install step as failed without waiting for the timeout. $1 = report URL, $2 = guest token. Never fails the caller.
URL=$1
TOKEN=$2
LOG=""
for f in /var/log/installer/subiquity-server-debug.log /var/log/installer/curtin-install.log; do
  if [ -r "$f" ]; then
    LOG="$LOG $(tail -n 20 "$f" 2>/dev/null)"
  fi
done
TAIL=$(printf '%s' "$LOG" | tr -cd '[:print:]\n' | tr -d '\\"' | tr '\n' ' ' | cut -c1-3900)
BODY=$(printf '{"stage":"autoinstall","logTail":"%s"}' "$TAIL")
if command -v curl > /dev/null 2>&1; then
  curl -sS -m 20 -X POST -H "X-Guest-Token: $TOKEN" -H "Content-Type: application/json" --data "$BODY" "$URL"
elif command -v wget > /dev/null 2>&1; then
  wget -q -O- --header="X-Guest-Token: $TOKEN" --header="Content-Type: application/json" --post-data="$BODY" "$URL"
fi
exit 0
