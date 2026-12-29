# What the scripts here share: the repository, on this machine and on GitHub, and where they keep things
root=$(git -C "$(dirname "${BASH_SOURCE[0]}")" rev-parse --show-toplevel)
remote=${REMOTE:-$(git -C "$root" remote | head -1)}
repo=$(git -C "$root" remote get-url "$remote" | sed -E 's#^(https://[^/]*/|git@[^:]*:)##; s#\.git$##')
kept=${KEPT:-/tmp/tryouts}
mkdir -p "$kept"
cd "$root" || exit 1

# The run of commit $1 on branch $2, as "id status conclusion"
run_of() {
  gh api "repos/$repo/actions/runs?branch=$2&per_page=50" -q ".workflow_runs[]|select(.head_sha==\"$1\")|\"\(.id) \(.status) \(.conclusion)\""
}

# Pushes the working tree as it is, or $BASE, to branch $1 with only the workflow $2. Extra files
# to put in it follow as pairs: where they are, and where they go
push_tree() {
  local branch=$1 workflow=$2 tree commit; shift 2
  export GIT_INDEX_FILE=$kept/index.$$
  if [ -n "$BASE" ]; then git read-tree "$BASE"; else cp .git/index "$GIT_INDEX_FILE"; git add -A; fi
  git ls-files .github/workflows | xargs git update-index --force-remove
  # The tests as they are now, also with an older app
  [ -n "$BASE" ] && git add -f tryout
  set -- "$workflow" .github/workflows/tryout.yaml "$@"
  while [ $# -gt 0 ]; do
    git update-index --add --cacheinfo "100644,$(git hash-object -w "$1"),$2"; shift 2
  done
  tree=$(git write-tree); rm -f "$GIT_INDEX_FILE"; unset GIT_INDEX_FILE
  commit=$(git commit-tree "$tree" -p HEAD -m "Try-out")
  git push -qf "$remote" "$commit:refs/heads/$branch" && echo "$commit"
}

# The log of run $1 in $kept/$2.txt, and its pictures in $kept/$2/
fetch_log() {
  gh run view "$1" -R "$repo" --log | cut -f3- | sed -E 's/^\xEF?\xBB?\xBF?[0-9T:.-]+Z //' > "$kept/$2.log"
  python3 "$root/tryout/pictures.py" "$kept/$2.log" "$kept/$2"
  grep -v "SHOT " "$kept/$2.log" > "$kept/$2.txt"; rm "$kept/$2.log"
}
