#!/bin/bash
# results.sh <test>...: waits for them, at most 9 minutes, and says how each went. Their logs and pictures are in /tmp/tryouts.
source "$(dirname "$0")/common.sh"
for i in $(seq 27); do
  left=
  for test in "$@"; do
    read -r branch commit < "$kept/$test.run"
    run_of "$commit" "$branch" | grep -q completed || left="$left $test"
  done
  [ -z "$left" ] && break; sleep 20
done
for test in "$@"; do
  read -r branch commit < "$kept/$test.run"
  read -r id status _ < <(run_of "$commit" "$branch")
  echo "=== $test"
  [ "$status" = completed ] || { echo "still running"; continue; }
  fetch_log "$id" "$test"
  echo "ok: $(grep -c 'RESULT ok' "$kept/$test.txt")"
  grep -E "RESULT BAD|MISSING|^problems|Traceback|FATAL|the app closed|on screen:" "$kept/$test.txt" | cut -c1-500
done
