#!/bin/bash
# push.sh <test>...: runs each of them on an emulator at GitHub, with the app as it is in the working tree.
#   API=36       on another Android than 34
#   BASE=<rev>   with an older app
#   AS=<name>    under another name, to run one twice
#   LENGTH=, EXTRA="KIND=audio STILLS=1"   instead of what tests.txt has
source "$(dirname "$0")/common.sh"
for test in "$@"; do
  read -r _ seconds extra < <(grep "^$test " tryout/tests.txt)
  name=${AS:-$test}
  cat > "$kept/run.sh" <<R
export LENGTH=${LENGTH:-${seconds:-60}} ${EXTRA:-$extra}
mkdir -p /tmp/mock
python3 tryout/servers.py /tmp/mock > /tmp/mock.out 2>&1 &
for i in \$(seq 90); do grep -q ready /tmp/mock.out && break; sleep 1; done
cat /tmp/mock.out
MOCK=/tmp/mock SHOTS=shots python3 tryout/$test.py apk/app.apk
code=\$?
tail -40 /tmp/mock/requests.log | cut -c1-160
exit \$code
R
  sed "s/api-level: 34/api-level: ${API:-34}/" tryout/workflow.yaml > "$kept/workflow.yaml"
  commit=$(push_tree try-out "$kept/workflow.yaml" "$kept/run.sh" tryout/run.sh) || exit 1
  echo "try-out $commit" > "$kept/$name.run"; echo "$name $commit"
  sleep 2
done
