#!/usr/bin/env bash
# 默认仅本地验证。明确选择 --publish 才创建独立版 Release。
set -euo pipefail
cd "$(dirname "$0")/../../.."
scripts=apps/android/scripts
out=target/android/release
repo=dkv587/qingjian
version="$(sed -n 's/^version=//p' "$scripts/release.sh")"
tag="fork-android-v$version"
asset="qingjian-$version-arm64.apk"
if [[ $# -eq 0 ]]; then
  python3 "$scripts/update_index.py" verify "$out" "$version"
  echo "本地检查通过，未发布。目标 $repo $tag"
  exit 0
fi
[[ $# -eq 1 && "$1" == --publish ]] || { echo "用法：$0 [--publish]" >&2; exit 2; }
[[ -z "$(git status --porcelain)" ]] || { echo "先提交待发布的代码" >&2; exit 1; }
commit="$(git rev-parse HEAD)"
[[ "$(gh api "repos/$repo/commits/main" --jq .sha)" == "$commit" ]] || { echo "远端 main 与当前提交不同" >&2; exit 1; }
# 已存在的标签不能复用，以免安装包与源码不一致。
existing="$(git ls-remote --tags "https://github.com/$repo.git" "refs/tags/$tag")"
[[ -z "$existing" ]] || { echo "标签 $tag 已存在" >&2; exit 1; }
"$scripts/release.sh"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
cp "$out/青简输入法.apk" "$tmp/$asset"
(cd "$tmp" && shasum -a 256 "$asset" > "$asset.sha256")
gh release create "$tag" --repo "$repo" --draft --target "$commit" --title "青简输入法 $version" \
  --notes-file "$scripts/update-notes.txt" "$tmp/$asset" "$tmp/$asset.sha256" \
  "$out/android-update.json" "$out/android-update.json.sig"
gh release edit "$tag" --repo "$repo" --draft=false --latest
base="https://github.com/$repo/releases"
for name in android-update.json android-update.json.sig; do
  curl -fsSL --retry 3 --proto '=https' "$base/latest/download/$name" -o "$tmp/$name"
  cmp "$out/$name" "$tmp/$name"
done
curl -fsSL --retry 3 --proto '=https' "$base/download/$tag/$asset" -o "$tmp/青简输入法.apk"
python3 "$scripts/update_index.py" verify "$tmp" "$version"
