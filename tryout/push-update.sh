#!/bin/bash
# push-update.sh: updates the app as branch custom has it to the one in the working tree, as release builds.
source "$(dirname "$0")/common.sh"
commit=$(push_tree try-update tryout/workflow-update.yaml) || exit 1
echo "try-update $commit" > "$kept/update.run"; echo "update $commit"
