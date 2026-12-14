#!/usr/bin/env bash
# 只打包更新服务。签名私钥和访问码原文均不进入部署包。
set -euo pipefail
umask 077
cd "$(dirname "$0")"
out=../../../target/android-local
mkdir -p "$out"
tmp="$(mktemp -d "$out/q48-stage.XXXXXX")"
trap 'rm -rf "$tmp"' EXIT
go test ./...
CGO_ENABLED=0 GOOS=linux GOARCH=amd64 go build -trimpath -ldflags '-s -w' -o "$tmp/server" .
cp ../scripts/update-public.pem qingjian-update.service "$tmp/"
python3 - "$tmp" <<'PY'
from pathlib import Path
import hashlib, secrets, sys
keys=Path.home()/".android/qingjian-dkv587"
keys.mkdir(mode=0o700, parents=True, exist_ok=True)
with (Path(sys.argv[1])/"auth.env").open("w") as env:
    for role, name in [("READ","update-access.txt"),("WRITE","update-publish.txt")]:
        path=keys/name
        if not path.exists():
            value="".join(secrets.choice("abcdefghjkmnpqrstuvwxyz23456789") for _ in range(20)) if role=="READ" else secrets.token_hex(32)
            with path.open("x") as f:
                print(value,file=f)
        secret=path.read_text().strip()
        if len(secret)!=(20 if role=="READ" else 64):
            raise ValueError("访问码长度错误")
        print(role+"_SHA256="+hashlib.sha256(secret.encode()).hexdigest(),file=env)
PY
COPYFILE_DISABLE=1 tar -czf "$out/q48-bundle.tgz" -C "$tmp" auth.env server update-public.pem qingjian-update.service
shasum -a 256 "$out/q48-bundle.tgz"
