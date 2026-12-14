#!/usr/bin/env python3
"""生成并校验独立版的更新清单。私钥在仓库外，签名密码只从标准输入读取。"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess

HERE = Path(__file__).resolve().parent
OPENSSL = os.environ.get("OPENSSL", "/opt/homebrew/opt/openssl@3/bin/openssl")
PUBLIC = HERE / "update-public.pem"
PRIVATE = Path.home() / ".android/qingjian-dkv587/update-ed25519.pem"
INDEX = "android-update.json"
APK = "青简输入法.apk"


def metadata(directory, version):
    if not re.fullmatch(r"[0-9]{1,5}\.[0-9]{1,2}\.[0-9]{1,2}", version):
        raise ValueError("不支持这个版本号")
    major, minor, patch = map(int, version.split("."))
    apk = directory / APK
    digest = hashlib.sha256()
    with apk.open("rb") as source:
        for data in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(data)
    return {
        "schema": 1, "package": "io.github.dkv587.qingjian", "version": version,
        "versionCode": major * 10000 + minor * 100 + patch,
        "abi": "arm64-v8a", "minSdk": 26,
        "file": f"qingjian-{version}-arm64.apk", "bytes": apk.stat().st_size,
        "sha256": digest.hexdigest(), "notes": (HERE / "update-notes.txt").read_text().strip(),
    }


def verify(directory, version):
    index = directory / INDEX
    subprocess.run([OPENSSL, "pkeyutl", "-verify", "-rawin", "-pubin", "-inkey", PUBLIC,
                    "-in", index, "-sigfile", directory / (INDEX + ".sig")], check=True)
    meta = metadata(directory, version)
    if json.loads(index.read_bytes()) != meta:
        raise ValueError("更新清单与安装包或发版说明不符")
    return meta


def sign(directory, version):
    index = directory / INDEX
    data = metadata(directory, version)
    raw = json.dumps(data, ensure_ascii=False, indent=2).encode() + b"\n"
    if not data["notes"] or len(raw) > 16384 or not 0 < data["bytes"] <= 512 * 1024**2:
        raise ValueError("更新说明或 APK 大小不符合客户端限制")
    index.write_bytes(raw)
    subprocess.run([OPENSSL, "pkeyutl", "-sign", "-rawin", "-inkey", PRIVATE, "-passin", "stdin",
                    "-in", index, "-out", directory / (INDEX + ".sig")], check=True)
    verify(directory, version)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["sign", "verify"])
    parser.add_argument("directory", type=Path)
    parser.add_argument("version")
    args = parser.parse_args()
    (sign if args.action == "sign" else verify)(args.directory, args.version)
