#!/usr/bin/env bash
# 下载手写模型（Tegaki 0.3 发布包里的 Zinnia 简体中文模型，LGPL-2.1）到指定目录，校验 SHA-256。
# 用法：fetch-hw-model.sh <输出目录> [light|full]   默认见 HW_MODEL 变量
set -euo pipefail
OUT="${1:?输出目录}"
KIND="${2:-${HW_MODEL:-light}}"
case "$KIND" in
  full)  NAME=tegaki-zinnia-simplified-chinese-0.3
         ZIP_SHA=45bb61a9a5e1ff571de9ac0711c316f29a064260feea6f5db6979ecd980498a3 ;;
  light) NAME=tegaki-zinnia-simplified-chinese-light-0.3
         ZIP_SHA=598787133a4d59fcf3a2fbc5654c68eaf35a8e422274efcea2035cc081f3446c ;;
  *) echo "未知模型 $KIND" >&2; exit 1 ;;
esac
mkdir -p "$OUT"
if [ -f "$OUT/handwriting-zh_CN.model" ] && [ -f "$OUT/.kind" ] && [ "$(cat "$OUT/.kind")" = "$KIND" ]; then exit 0; fi
CACHE="${HW_MODEL_CACHE:-${TMPDIR:-/tmp}/wubi-hw-cache}"
mkdir -p "$CACHE"
ZIP="$CACHE/$NAME.zip"
if [ ! -f "$ZIP" ]; then
  curl -fL --retry 3 -o "$ZIP.part" "https://github.com/tegaki/tegaki/releases/download/v0.3/$NAME.zip"
  mv "$ZIP.part" "$ZIP"
fi
if [ -n "$ZIP_SHA" ]; then echo "$ZIP_SHA  $ZIP" | sha256sum -c - >/dev/null; fi
TMP="$(mktemp -d)"
unzip -q -o "$ZIP" "$NAME/handwriting-zh_CN.model" "$NAME/COPYING" -d "$TMP"
cp "$TMP/$NAME/handwriting-zh_CN.model" "$OUT/"
cp "$TMP/$NAME/COPYING" "$OUT/LICENSE.handwriting-model"
echo "$KIND" > "$OUT/.kind"
rm -rf "$TMP"
