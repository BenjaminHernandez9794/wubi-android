#!/usr/bin/env bash
# 编译码表到指定目录（默认 app/build/generated/dicts）
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="${1:-$ROOT/app/build/generated/dicts}"
mkdir -p "$OUT"
python3 "$ROOT/core/data/compile_dict.py" wubi "$ROOT/core/data/src/wubi86_jidian.dict.yaml" "$OUT/wubi86.bin"
python3 "$ROOT/core/data/compile_dict.py" pinyin "$ROOT/core/data/src/pinyin_simp.dict.yaml" "$OUT/pinyin.bin"
python3 "$ROOT/core/data/compile_s2t.py" "$ROOT/core/data/src/STCharacters.txt" "$ROOT/core/data/src/STPhrases.txt" "$OUT/s2t.bin"
