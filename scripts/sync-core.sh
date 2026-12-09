#!/usr/bin/env bash
# 从 Windows 版仓库同步引擎和码表源到 core/。用法：scripts/sync-core.sh [wubi 仓库路径]
# 引擎 bug 修在 wubi 仓库，这里只同步，不直接改 core/ 下的引擎代码。
set -euo pipefail
SRC="${1:-../wubi}"
DST="$(cd "$(dirname "$0")/.." && pwd)/core"
rm -rf "$DST/engine" "$DST/data" "$DST/tests"
cp -r "$SRC/engine" "$SRC/data" "$SRC/tests" "$DST/"
cp "$SRC/tools/wubi_cli.cpp" "$DST/tools/"
find "$DST" -name "__pycache__" -prune -exec rm -rf {} +
echo "BenjaminHernandez9794/wubi@$(git -C "$SRC" rev-parse HEAD)" > "$DST/UPSTREAM"
echo "synced: $(cat "$DST/UPSTREAM")"
