#!/usr/bin/env bash
# ============================================================
#  RIME 配置同步 · Android（同文输入法 Trime）
#
#  前提：装 Termux，首次运行先执行 termux-setup-storage 授权存储
#
#  用法：
#    bash sync.sh           拉取云端配置到手机
#    bash sync.sh --push    把手机上的配置上传到云端
#
#  只改下面两行
# ============================================================

BASE_URL="https://你的-worker-地址.workers.dev"
TOKEN="你的同步密码"

# ============================================================
# 若你的 Trime 用户目录不是 /sdcard/rime，
# 打开同文输入法设置里的「用户目录」照着填
RIME_DIR="/sdcard/rime"
# ============================================================

PUSH=0
[ "${1:-}" = "--push" ] && PUSH=1
BASE_URL="${BASE_URL%/}"

if [[ "$BASE_URL" != https://* ]]; then
  echo "同步仅允许 HTTPS Worker 地址。" >&2
  exit 1
fi
if [[ -z "$TOKEN" || "${#TOKEN}" -lt 32 || "$TOKEN" == "你的同步密码" ]]; then
  echo "请先配置至少 32 个字符的 SYNC_TOKEN；不要使用免密模式。" >&2
  exit 1
fi

hash_of() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1" | cut -c1-16
  else
    shasum -a 256 "$1" | cut -c1-16
  fi
}

api() {
  local path="$1"; shift
  curl -fsS --max-time 30 -H "Authorization: Bearer $TOKEN" "$BASE_URL$path" "$@"
}

if [ ! -d "$RIME_DIR" ]; then
  echo "找不到 $RIME_DIR" >&2
  echo "1) 先运行 termux-setup-storage 并允许访问文件" >&2
  echo "2) 打开一次同文输入法，让它自动创建用户目录" >&2
  echo "3) 如果目录在别处，改本脚本顶部的 RIME_DIR" >&2
  exit 1
fi

if [ ! -w "$RIME_DIR" ]; then
  echo "$RIME_DIR 不可写，请先运行 termux-setup-storage 授权。" >&2
  exit 1
fi

# ---------- 上传模式 ----------
if [ "$PUSH" = "1" ]; then
  echo "=== 上传手机配置到云端 ==="
  n=0
  for f in "$RIME_DIR"/*.yaml "$RIME_DIR"/*.txt; do
    [ -f "$f" ] || continue
    bn="$(basename "$f")"
    [ "$bn" = "installation.yaml" ] && continue
    out="$(curl -fsS --max-time 30 -X PUT \
      -H "Authorization: Bearer $TOKEN" \
      -H "Content-Type: text/plain;charset=utf-8" \
      --data-binary "@$f" "$BASE_URL/api/files/$bn" 2>&1)"
    rc=$?
    if [ "$rc" -ne 0 ]; then
      echo "  失败    $bn"
    elif echo "$out" | grep -q '"changed":true'; then
      echo "  已上传  $bn"
      n=$((n + 1))
    else
      echo "  未变化  $bn"
    fi
    sleep 0.15
  done
  echo ""
  echo "上传完成，共 $n 个文件有变化。"
  exit 0
fi

# ---------- 拉取模式 ----------
echo "=== 从云端同步到手机 ==="

manifest="$(api /api/manifest.txt)" || {
  echo "连不上云端，手机上的配置保持不变，不影响打字。" >&2
  exit 1
}

changed=0; skipped=0; failed=0
stamp="$(date +%Y%m%d_%H%M%S)"
backup="$RIME_DIR/_backup/$stamp"

while IFS=$'\t' read -r name rhash; do
  [ -z "$name" ] && continue
  [ -z "$rhash" ] && continue
  target="$RIME_DIR/$name"

  if [ -f "$target" ] && [ "$(hash_of "$target")" = "$rhash" ]; then
    skipped=$((skipped + 1))
    continue
  fi

  if [ -f "$target" ]; then
    mkdir -p "$backup"
    cp "$target" "$backup/$name"
  fi

  tmp="$target.synctmp"
  if api "/api/files/$name" -o "$tmp"; then
    mv "$tmp" "$target"
    echo "  已更新  $name"
    changed=$((changed + 1))
  else
    rm -f "$tmp"
    echo "  下载失败 $name，保留本地版本"
    failed=$((failed + 1))
  fi
done <<< "$manifest"

echo ""
echo "完成：更新 $changed 个，已是最新 $skipped 个，失败 $failed 个"
[ -d "$backup" ] && echo "旧版本已备份到 $backup"

if [ "$changed" -gt 0 ]; then
  echo ""
  echo "注意：手机端没有命令行部署接口，需要手动点一下——"
  echo "  打开同文输入法设置 → 部署"
fi
