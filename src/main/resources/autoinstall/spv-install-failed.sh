#!/bin/sh
# Installer error report (E4-1-c-5 subiquity error-commands, HF56 kickstart %onerror). Sends the tail of
# the given installer logs once so that the server can close the install step as failed without waiting for the timeout.
# $1 = report URL, $2 = guest token, $3 = installer stage name, $4... = log files to read. Never fails the caller.
URL=$1
TOKEN=$2
STAGE=$3
shift 3
LOG=""
for f in "$@"; do
  if [ -r "$f" ]; then
    LOG="$LOG $(tail -n 20 "$f" 2>/dev/null)"
  fi
done
# Keep the end: the newest lines of the last log are the ones nearest to the failure.
TAIL=$(printf '%s' "$LOG" | tr -cd '[:print:]\n' | tr -d '\\"' | tr '\n' ' ' | tail -c 3900)
BODY=$(printf '{"stage":"%s","logTail":"%s"}' "$STAGE" "$TAIL")
if command -v curl > /dev/null 2>&1; then
  curl -sS -m 20 -X POST -H "X-Guest-Token: $TOKEN" -H "Content-Type: application/json" --data "$BODY" "$URL"
elif command -v wget > /dev/null 2>&1; then
  wget -q -O- --header="X-Guest-Token: $TOKEN" --header="Content-Type: application/json" --post-data="$BODY" "$URL"
fi
exit 0
