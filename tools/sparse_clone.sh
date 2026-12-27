#!/usr/bin/env bash
# sparse_clone.sh <owner/repo> <branch> <dest> <sparse-paths...>
# Sparse-clones a GitHub repo so only the requested paths are downloaded.
set -euo pipefail
repo="$1"; branch="$2"; dest="$3"; shift 3
mkdir -p "$dest"
cd "$dest"
if [ ! -d .git ]; then
  git init -q .
  git remote add origin "https://github.com/$repo.git"
fi
git config core.sparseCheckout true
git config remote.origin.promisor true
git config remote.origin.partialclonefilter blob:none
: > .git/info/sparse-checkout
for p in "$@"; do printf '%s\n' "$p" >> .git/info/sparse-checkout; done
echo ">>> fetching $repo@$branch ..."
git fetch --depth 1 --filter=blob:none origin "$branch"
git checkout -q "FETCH_HEAD"
echo ">>> done: $dest"
du -sh "$dest" 2>/dev/null | tail -1
