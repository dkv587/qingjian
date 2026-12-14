#!/usr/bin/env bash
# 仅发布到私人站点。上传中断后用 publish.sh --publish 续传，不要重新构建。
set -euo pipefail
cd "$(dirname "$0")"
./release.sh
./publish.sh --publish
