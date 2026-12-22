#!/bin/bash
# Tags the next version and pushes the tag, which makes GitHub Actions build and publish the release.
#
#   scripts/bump.sh            1.2.3 -> 1.2.4
#   scripts/bump.sh minor      1.2.3 -> 1.3.0
#   scripts/bump.sh major      1.2.3 -> 2.0.0
#   scripts/bump.sh 1.5.0      exactly this version
#   scripts/bump.sh minor -y   doesn't ask before pushing
#
# The tag is the only place the version is stored. The first release is 1.0.0.
set -euo pipefail
cd "$(dirname "$0")/.."

die() { echo "error: $*" >&2; exit 1; }

level=
yes=false
for arg in "$@"; do
  case $arg in
    -y | --yes) yes=true ;;
    -h | --help) sed -n '2,/^set /{/^#/s/^# \{0,1\}//p;}' "$0"; exit ;;
    *) [[ -z $level ]] || die "give one version or level, not \"$level\" and \"$arg\""; level=$arg ;;
  esac
done
level=${level:-patch}

git rev-parse --verify --quiet HEAD >/dev/null || die "there is no commit to tag yet"
git remote get-url origin >/dev/null 2>&1 || die "there is no \"origin\" remote to push to"
[[ -z $(git status --porcelain) ]] || die "commit or stash your changes first"
git fetch --quiet --tags origin
[[ -n $(git branch --remotes --contains HEAD --list 'origin/*') ]] || die "push this commit first, so the release matches a branch on GitHub"

latest=$(git tag --list 'v*' --sort=-version:refname | grep -E '^v[0-9]+\.[0-9]+\.[0-9]+$' | head -n 1 || true)
IFS=. read -r major minor patch <<< "${latest#v}"
case $level in
  major | minor | patch)
    if [[ -z $latest ]]; then next=1.0.0
    elif [[ $level == major ]]; then next=$((major + 1)).0.0
    elif [[ $level == minor ]]; then next=$major.$((minor + 1)).0
    else next=$major.$minor.$((patch + 1)); fi ;;
  *)
    next=${level#v}
    [[ $next =~ ^[1-9][0-9]*\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]] || die "\"$level\" isn't major, minor, patch or a version from 1.0.0 up"
    if [[ -n $latest && $(printf '%s\n' "${latest#v}" "$next" | sort -V | tail -n 1) != "$next" || v$next == "$latest" ]]; then
      die "$next isn't newer than ${latest#v}"
    fi ;;
esac

echo "${latest:-no release yet} -> v$next at $(git log -1 --format='%h %s')"
if ! $yes; then
  read -r -p "Push the tag and publish this release? [y/N] " answer
  [[ $answer == [yY]* ]] || die "nothing was tagged"
fi
git tag --annotate "v$next" --message "Skil $next"
if ! git push origin "refs/tags/v$next"; then
  git tag --delete "v$next" >/dev/null
  die "the tag couldn't be pushed, so it was removed again"
fi
