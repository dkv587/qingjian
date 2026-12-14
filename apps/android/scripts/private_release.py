"""向独立更新站续传签名版本，检查匿名拒绝、在线签名和 APK 完整性。"""
import argparse
import base64
from pathlib import Path
import subprocess
import tempfile
import time

from update_index import APK, INDEX, verify

SITE = "https://qingjian.dkv587.de"
KEYS = Path.home() / ".android/qingjian-dkv587"
CHUNK = 2 * 1024 * 1024


def request(route, role=None, headers=(), upload=None, output=None, expected=200):
    # 凭据只经 stdin 交给 curl，禁止读取个人 curl 配置或跟随重定向。
    args = ["curl", "-q", "-sS", "--connect-timeout", "12", "--max-time", "110",
            "--proto", "=https", "--config", "-", "--write-out", "%{http_code}",
            "--output", str(output or "/dev/null")]
    auth = ""
    if role:
        secret = (KEYS / ("update-publish.txt" if role == "publish" else "update-access.txt")).read_text().strip()
        value = base64.b64encode(f"{role}:{secret}".encode()).decode()
        auth = f'header = "Authorization: Basic {value}"\n'
    for h in headers:
        args.extend(["-H", h])
    if upload:
        args.extend(["--upload-file", str(upload)])
    result = subprocess.run(args + [SITE + route], input=auth, text=True, stdout=subprocess.PIPE)
    if result.returncode or result.stdout != str(expected):
        raise OSError(f"更新站请求失败 HTTP {result.stdout}，curl {result.returncode}")


def upload(directory, meta, tmp):
    headers = []
    for key, file in [("X-Index", INDEX), ("X-Signature", INDEX + ".sig")]:
        headers.append(key + ": " + base64.b64encode((directory / file).read_bytes()).decode())
    offset = None
    failures = 0
    answer, chunk = tmp / "offset", tmp / "part"
    with (directory / APK).open("rb") as apk:
        while offset != meta["bytes"]:
            try:
                if offset is None:
                    request("/publish", "publish", headers, output=answer)
                    offset = int(answer.read_text())
                    if not 0 <= offset <= meta["bytes"]:
                        raise ValueError("服务器返回的续传位置无效")
                    continue
                apk.seek(offset)
                data = apk.read(CHUNK)
                if not data:
                    raise ValueError("安装包在上传过程中发生了变化")
                chunk.write_bytes(data)
                request(f"/publish?offset={offset}", "publish", headers, chunk, answer)
                if int(answer.read_text()) != offset + len(data):
                    raise OSError("分块位置不符")
                offset += len(data)
                failures = 0
                print(f'上传进度 {offset * 100 // meta["bytes"]}%  {offset}/{meta["bytes"]}', flush=True)
            except OSError as exc:
                failures += 1
                if failures > 4:
                    raise
                print(f"{exc}，重新确认上传进度", flush=True)
                time.sleep(failures * 2)
                offset = None


def check_online(directory, meta, tmp):
    for file in [INDEX, INDEX + ".sig", meta["file"]]:
        request("/" + file, expected=401)
    for file in [INDEX, INDEX + ".sig"]:
        request("/" + file, "qj", output=tmp / file)
        if (tmp / file).read_bytes() != (directory / file).read_bytes():
            raise ValueError("线上清单或签名与本地不符")
    print("匿名访问已拒绝，清单和签名与本地一致。正在回读安装包…", flush=True)
    target = tmp / APK
    with target.open("wb") as f:
        for start in range(0, meta["bytes"], CHUNK * 2):
            end = min(start + CHUNK * 2, meta["bytes"]) - 1
            for count in range(4):
                try:
                    request("/" + meta["file"], "qj", [f"Range: bytes={start}-{end}"],
                            output=tmp / "download", expected=206)
                    data = (tmp / "download").read_bytes()
                    if len(data) != end - start + 1:
                        raise OSError("分块下载长度不符")
                    f.write(data)
                    break
                except OSError:
                    if count == 3:
                        raise
                    time.sleep(2)
    verify(tmp, meta["version"])
    print(f'私人站点 {meta["version"]} 验证通过，SHA-256 {meta["sha256"]}')


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    mode = p.add_mutually_exclusive_group(required=True)
    mode.add_argument("--publish", action="store_true")
    mode.add_argument("--verify-online", action="store_true")
    p.add_argument("directory", type=Path)
    p.add_argument("version")
    args = p.parse_args()
    info = verify(args.directory, args.version)
    with tempfile.TemporaryDirectory() as work:
        if args.publish:
            upload(args.directory, info, Path(work))
        check_online(args.directory, info, Path(work))
