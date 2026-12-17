#!/usr/bin/env bash
# 从 Windows 版仓库同步引擎和码表源到 core/。用法：scripts/sync-core.sh [wubi 仓库路径]
# 引擎 bug 修在 wubi 仓库，这里只同步，不直接改 core/ 下的引擎代码。
set -euo pipefail
SRC="${1:-../wubi}"
DST="$(cd "$(dirname "$0")/.." && pwd)/core"
# 注意：9 键解码 engine/{include/wubi/t9.h,src/t9.cpp} 及 engine.cpp/engine.h/tests 里的 9 键部分只在安卓端，
# 同步后要合回来（或者用 git diff 上游两个提交之间的差异 + git apply --3way --directory=core）
rm -rf "$DST/engine" "$DST/data" "$DST/tests" "$DST/third_party/puff"
cp -r "$SRC/engine" "$SRC/data" "$SRC/tests" "$DST/"
mkdir -p "$DST/third_party" && cp -r "$SRC/third_party/puff" "$DST/third_party/"
cp "$SRC/tools/wubi_cli.cpp" "$SRC/tools/update_core.h" "$DST/tools/"
find "$DST" -name "__pycache__" -prune -exec rm -rf {} +
echo "BenjaminHernandez9794/wubi@$(git -C "$SRC" rev-parse HEAD)" > "$DST/UPSTREAM"
echo "synced: $(cat "$DST/UPSTREAM")"
