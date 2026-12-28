#!/bin/bash
# All boards from the generators:   bash build.sh <out dir>
# canvas.json and docs/ue/index.html: python3 layout.py docs/ue
# Pictures (needs Playwright):      node render.js <out dir> <png dir> 2 v2-ios-chat.dc.html ...
# What changed since a version:     python3 scripts/ue-diff.py <commit>
set -e
mkdir -p "$1"; out=$(cd "$1" && pwd); cd "$(dirname "$0")"; names=$(mktemp -d)
for f in $(ls v2_*.py | grep -vE "v2_(dsl|flow|overview|plan_marks)\.py") v2_flow.py v2_overview.py; do   # the last two show boards made before them
  OUT="$out" NAMES_DIR="$names" PYTHONDONTWRITEBYTECODE=1 python3 "$f" > /dev/null
done
ls "$out" | wc -l
