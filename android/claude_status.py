"""Claude Code의 statusLine에서 한도만 추려 지정한 파일에 기록한다. Python 3.9 이상, POSIX용."""

import fcntl
import json
import os
from pathlib import Path
import stat
import sys
import time


WINDOWS = (("five_hour", "5시간", 5 * 3600), ("seven_day", "주간", 7 * 86400))
MAX_INPUT = 1024 * 1024


def snapshot(document, now):
    # 세션 ID, 작업 경로, 모델 이름 등 상태줄의 다른 필드는 복사하지 않는다.
    source = document.get("rate_limits") if isinstance(document, dict) else None
    if not isinstance(source, dict):
        return None
    limits = {}
    for key, _, period in WINDOWS:
        item = source.get(key)
        if not isinstance(item, dict):
            continue
        used, reset = item.get("used_percentage"), item.get("resets_at")
        if type(used) not in (int, float) or not 0 <= used <= 100:
            continue
        if type(reset) is not int or not now < reset <= now + period + 300:
            continue
        limits[key] = {"used_percentage": used, "resets_at": reset}
    return {"as_of": now, "rate_limits": limits} if limits else None


def status(data):
    parts = []
    for key, label, _ in WINDOWS:
        item = data["rate_limits"].get(key)
        if item:
            left = 100 - item["used_percentage"]
            value = "<1" if 0 < left < 1 else ">99" if 99 < left < 100 else str(int(left + 0.5))
            parts.append(f"{label} {value}%")
    return " · ".join(parts) + " 남음"


def open_output(path):
    # 각 디렉터리도 링크를 따라가지 않고 열어 다른 파일로 경로가 바뀌는 일을 막는다.
    target = Path(path)
    if not target.name or ".." in target.parts:
        raise ValueError()
    directory = os.open(target.anchor or ".", os.O_RDONLY | os.O_DIRECTORY)
    try:
        for part in target.parent.parts:
            if part == target.anchor:
                continue
            child = os.open(part, os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW, dir_fd=directory)
            os.close(directory)
            directory = child
        flags = os.O_RDWR | os.O_NOFOLLOW | os.O_NONBLOCK
        try:
            fd = os.open(target.name, flags | os.O_CREAT | os.O_EXCL, 0o600, dir_fd=directory)
            created = True
        except FileExistsError:
            if not stat.S_ISREG(os.stat(target.name, dir_fd=directory, follow_symlinks=False).st_mode):
                raise ValueError()
            fd = os.open(target.name, flags, dir_fd=directory)
            created = False
        return os.fdopen(fd, "r+b", buffering=0), created
    finally:
        os.close(directory)


def encode(data):
    return (json.dumps(data, separators=(",", ":"), allow_nan=False) + "\n").encode("ascii")


def save(path, data):
    stream, created = open_output(path)
    with stream:
        fcntl.flock(stream, fcntl.LOCK_EX)
        info = os.fstat(stream.fileno())
        if not stat.S_ISREG(info.st_mode) or info.st_nlink != 1 or info.st_size > 4096:
            raise ValueError()
        if not created:
            # 임의 파일과 빈 파일은 덮어쓰지 않는다. 이 도구의 이전 출력 형식만 갱신한다.
            raw = stream.read(4097)
            prior = json.loads(raw)
            stamp = prior.get("as_of") if isinstance(prior, dict) else None
            if type(stamp) is not int or stamp <= 0 or encode(snapshot(prior, stamp)) != raw:
                raise ValueError()
            if stamp > data["as_of"]:
                return
        # Android 문서 선택기가 연결한 파일을 교체하지 않고 같은 파일에 쓴다.
        stream.seek(0)
        raw = encode(data)
        if stream.write(raw) != len(raw):
            raise OSError()
        stream.truncate()


def main():
    if len(sys.argv) != 2:
        print("Orbit 한도 파일 경로를 하나 지정하세요.")
        return 1
    try:
        raw = sys.stdin.buffer.read(MAX_INPUT + 1)
        if len(raw) > MAX_INPUT:
            raise ValueError()
        data = snapshot(json.loads(raw), int(time.time()))
        if not data:
            print("Claude · 한도 정보 없음")
            return 0
        save(sys.argv[1], data)
        print(status(data))
        return 0
    except (OSError, ValueError, RecursionError, OverflowError):
        # 예외 메시지와 원문에는 개인 경로나 계정 정보가 있을 수 있다.
        print("Orbit · 한도 파일 저장 실패")
        return 1


if __name__ == "__main__":
    sys.exit(main())
