#!/bin/bash
# All boards from the generators:   build.sh <out dir>
# Pictures (needs Playwright):      node render.js <out dir> <png dir> 2 v2-ios-chat.dc.html ...
# docs/ue/index.html:               python3 index.py docs/ue
# The overview of every state:      python3 overview.py docs/ue docs/ue/PocketIon-v2-canvas.png
# Not made here: the eight old v2-motion-* boards (v2_motion.py) and canvas.json (the canvas itself).
set -e
mkdir -p "$1"; out=$(cd "$1" && pwd); cd "$(dirname "$0")"; names=$(mktemp -d)
for f in $(ls v2_*.py | grep -vE "v2_(motion|layout|dsl|flow|plan_marks)\.py") v2_steps_levels.py v2_flow.py; do
  OUT="$out" NAMES_DIR="$names" PYTHONDONTWRITEBYTECODE=1 python3 "$f" > /dev/null
done
ls "$out" | wc -l
