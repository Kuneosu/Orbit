"""모의 데이터로만 위젯과 상세 화면을 그려 PNG 형식과 크기를 검증한다."""
import base64
from pathlib import Path
import re
import struct
import subprocess

here = Path(__file__).resolve().parents[1] / "build"
# 입력은 dp, 생성하는 PNG는 2배 해상도다. 지정한 이름으로만 저장한다.
expected = {
    "example-350": (350, 180),
    "example-268": (268, 133),
    "example-475": (475, 205),
    "example-220": (220, 110),
    "example-365": (365, 220),
    "example-570": (570, 155),
    "minimum": (200, 104),
    "zero": (364, 217),
    "fractions": (364, 217),
    "example-detail": (392, 840),
    "small-detail": (328, 920),
    "example-one": (365, 220),
    "example-three": (365, 220),
    "example-three-bar": (365, 220),
    "example-three-268": (268, 133),
    "example-three-200": (200, 104),
    "example-three-detail": (392, 1200),
    "example-three-detail-bar": (392, 1200),
    "on-white": (364, 217),
    "on-black": (364, 217),
    "logged-out": (364, 217),
    "loading": (364, 217),
    "high": (364, 217),
}
data = {}
r = subprocess.run(["adb", "shell", "am", "instrument", "-w", "-r", "-e", "mode", "render",
                    "dev.orbitmeter.app.checks/dev.orbitmeter.app.Check"], check=True,
                   text=True, stdout=subprocess.PIPE, timeout=90)
for line in r.stdout.splitlines():
    match = re.fullmatch(r"INSTRUMENTATION_STATUS: png=([a-z0-9-]+) ([a-zA-Z0-9+/=]+)", line)
    if match and match[1] in expected:
        data.setdefault(match[1], []).append(match[2])
    elif "png=" not in line and "STATUS_CODE" not in line:
        print(line[:160])

if not re.search(r"^INSTRUMENTATION_CODE: -1\s*$", r.stdout, re.MULTILINE):
    raise SystemExit("렌더링 검사가 정상적으로 끝나지 않았습니다.")
missing = expected.keys() - data.keys()
if missing:
    raise SystemExit("렌더링 결과 누락 — " + ", ".join(sorted(missing)))
images = {}
for name, (w, h) in expected.items():
    image = base64.b64decode("".join(data[name]), validate=True)
    if (not image.startswith(b"\x89PNG\r\n\x1a\n") or len(image) < 24
            or struct.unpack(">II", image[16:24]) != (2 * w, 2 * h)
            or not image.endswith(b"IEND\xaeB\x60\x82")):
        raise SystemExit(f"{name} 이미지 형식 또는 크기가 올바르지 않습니다.")
    images[name] = image

here.mkdir(exist_ok=True)
for name, image in images.items():
    (here / (name + ".png")).write_bytes(image)
print(f"렌더링 이미지 {len(images)}종 형식과 크기 확인 완료")
