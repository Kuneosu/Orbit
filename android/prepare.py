"""개인용 Android 빌드에 필요한 원본 실행 파일을 준비한다. Python 3.9 이상."""

import argparse
from dataclasses import dataclass
import hashlib
from http.client import HTTPException
import os
from pathlib import Path
import shutil
import sys
import tarfile
import tempfile
import zipfile
from urllib.request import urlopen


RUNTIME = Path(__file__).resolve().parents[1] / "runtime"


@dataclass(frozen=True)
class Package:
    name: str
    target: str
    url: str
    archive_size: int
    archive_hash: str
    member: str
    size: int
    sha256: str


PACKAGES = (
    Package(
        "Antigravity 1.5.30 (Android ARM64)", "libagy.so",
        "https://storage.googleapis.com/antigravity-public/antigravity-cli/"
        "1.5.30-6546581994995712/android-arm/cli_android_arm64.tar.gz",
        77605753,
        "sha512:162242a1f2d05f1c63f062e4f37530266683826c5339976a65fb01ee609c0356"
        "eb4eaf7a45c9e8417a1efb73fc1bed2b3e07684cdf601d955b8b1b2e4411a720",
        "antigravity", 259063952,
        "c96432e54e52b25f84d797f59e7b82ea3c2ed7a1aa21418eb7702ba354c1a8f4",
    ),
    Package(
        "Codex app-server 0.177.4 (ARM64 musl)", "libcodex.so",
        "https://github.com/openai/codex/releases/download/rust-v0.177.4/"
        "codex-app-server-aarch64-unknown-linux-musl.tar.gz",
        93233391,
        "sha256:63b0edf7e360f4a5beb4f20fd9046a80cabbe5f64a947b83dc8022a20342875d",
        "codex-app-server-aarch64-unknown-linux-musl", 229441984,
        "542d11b3384e9aabd4301bbd95abcd03b6b574634de8fb7e2391db2b9ed1815b",
    ),
)


def verify(path, package):
    if not path.is_file() or path.stat().st_size != package.size:
        raise ValueError(f"{path} 파일이 없거나 원본 크기와 다릅니다.")
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(block)
    if digest.hexdigest() != package.sha256:
        raise ValueError(f"{path} 파일의 SHA-256이 공식 배포본의 실행 파일과 다릅니다.")


def download(path, package):
    algorithm, expected = package.archive_hash.split(":")
    digest = hashlib.new(algorithm)
    with urlopen(package.url, timeout=90) as source, path.open("xb") as output:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            if output.tell() + len(block) > package.archive_size:
                raise ValueError("다운로드 크기가 원본 배포본보다 큽니다.")
            output.write(block)
            digest.update(block)
        if output.tell() != package.archive_size or digest.hexdigest() != expected:
            raise ValueError("공식 배포본의 크기 또는 해시 검증에 실패했습니다.")


def prepare(package, check):
    target = RUNTIME / package.target
    # 정상 링크는 그대로 사용하고 끊어진 링크도 덮어쓰지 않는다.
    if check or os.path.lexists(target):
        verify(target, package)
        print(f"{package.name} 실행 파일 SHA-256 일치")
        return
    print(f"{package.name} 공식 배포본을 받습니다.", flush=True)
    RUNTIME.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=RUNTIME) as temp:
        archive = Path(temp) / "release.tar.gz"
        binary = Path(temp) / "binary"
        download(archive, package)
        with tarfile.open(archive, "r:gz") as tar:
            # 아카이브의 경로나 권한 정보를 적용하지 않고 지정한 일반 파일만 읽는다.
            member = tar.next()
            if (member is None or member.name != package.member or not member.isfile()
                    or member.size != package.size):
                raise ValueError("배포본에 지정된 실행 파일을 찾을 수 없습니다.")
            with tar.extractfile(member) as source, binary.open("xb") as output:
                shutil.copyfileobj(source, output)
        verify(binary, package)
        binary.chmod(0o755)
        # 다운로드 도중 같은 이름의 파일이 생겼다면 덮어쓰지 않고 실패한다.
        os.link(binary, target)
    print(f"{package.name} 검증 및 준비 완료")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="다운로드 없이 기존 파일만 검증")
    parser.add_argument("--check-zip", type=Path, help="APK 런타임 압축 캐시를 검증")
    args = parser.parse_args()
    if args.check_zip:
        with zipfile.ZipFile(args.check_zip) as z:
            if sorted(z.namelist()) != sorted("lib/arm64-v8a/" + p.target for p in PACKAGES):
                sys.exit("예상하지 못한 압축 파일 항목입니다.")
            for p in PACKAGES:
                info = z.getinfo("lib/arm64-v8a/" + p.target)
                if info.file_size != p.size:
                    sys.exit("압축한 런타임 크기가 올바르지 않습니다.")
                digest = hashlib.sha256()
                with z.open(info) as source:
                    for block in iter(lambda: source.read(1024 * 1024), b""):
                        digest.update(block)
                if digest.hexdigest() != p.sha256:
                    sys.exit("압축한 런타임 SHA-256이 일치하지 않습니다.")
        return
    for package in PACKAGES:
        try:
            prepare(package, args.check)
        except (OSError, ValueError, HTTPException, tarfile.TarError) as error:
            sys.exit(f"{package.name} 준비 실패 — {error}")


if __name__ == "__main__":
    main()
