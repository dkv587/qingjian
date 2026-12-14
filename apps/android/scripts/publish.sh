#!/usr/bin/env bash
# 未指定参数时保持离线。只有显式请求才上传到私人站点。
set -euo pipefail
cd "$(dirname "$0")/../../.."
scripts=apps/android/scripts
out=target/android/release
version="$(sed -n 's/^version=//p' "$scripts/release.sh")"
case "${1:-}" in
  "") ;;
  --publish|--verify-online) [[ $# == 1 ]] || exit 2 ;;
  *) echo "用法：$0 [--publish|--verify-online]" >&2; exit 2 ;;
esac
python3 "$scripts/update_index.py" verify "$out" "$version"
if [[ $# == 0 ]]; then
  echo "本地检查通过，未发布。"
else
  python3 "$scripts/private_release.py" "$1" "$out" "$version"
fi
