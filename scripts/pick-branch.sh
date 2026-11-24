#!/usr/bin/env bash
# Shows every branch on GitHub, newest first, switches to the one you pick, then offers to build it.
source "$(dirname "$0")/lib.sh"
command -v git >/dev/null || die "git is required"
echo "Fetching branches from GitHub..."
git fetch --prune origin

current=$(git rev-parse --abbrev-ref HEAD)
rows=()  # no mapfile: macOS still ships bash 3.2
while IFS= read -r line; do rows+=("$line"); done < <(git for-each-ref --sort=-committerdate \
  --format='%(refname:short)|%(committerdate:format:%Y-%m-%d %H:%M)|%(subject)' refs/remotes/origin |
  grep -Ev '^origin(/HEAD)?\|' || true)
[ ${#rows[@]} -gt 0 ] || die "No branches found on origin."

echo
for i in "${!rows[@]}"; do
  IFS='|' read -r ref date subject <<<"${rows[$i]}"
  tag=""
  [ "$i" -eq 0 ] && tag="  <-- NEWEST"
  [ "${ref#origin/}" = "$current" ] && tag="$tag  (checked out now)"
  printf '[%d] %s%s\n     %s  %s\n' $((i + 1)) "${ref#origin/}" "$tag" "$date" "$subject"
done

echo
read -rp "Number to build [Enter = 1, the newest]: " answer
answer=${answer:-1}
[[ "$answer" =~ ^[0-9]+$ ]] && [ "$answer" -ge 1 ] && [ "$answer" -le ${#rows[@]} ] || die "Not a valid number: $answer"
ref=${rows[$((answer - 1))]%%|*}
branch=${ref#origin/}

[ -z "$(git status --porcelain --untracked-files=no)" ] || die "You have uncommitted changes. Commit or stash them first, then run this again."
[ "$branch" = "$current" ] || git checkout "$branch"
git pull --ff-only origin "$branch"
echo
echo "Now on: $branch"

read -rp "Build now?  [D]ebug (quick)  /  [R]elease (signed)  /  [N]o  (Enter = debug): " mode
case "$mode" in
  [nN]*) exit 0 ;;
  [rR]*) exec "$ROOT/scripts/build-release.sh" ;;
  *) exec "$ROOT/scripts/build-debug.sh" ;;
esac
