"""실제 세션이나 사용자 파일을 읽지 않고 상태줄 도구를 검증한다."""

import json
from pathlib import Path
import subprocess
import sys
import tempfile
import time
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import claude_status as tool


NOW = 2000000000


def window(used, reset):
    return {"used_percentage": used, "resets_at": reset}


def sample(now=NOW):
    return {"rate_limits": {"five_hour": window(25, now + 3600),
                            "seven_day": window(60.5, now + 86400)}}


class StatusTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.folder = Path(directory.name).resolve()
        self.file = self.folder / "orbit-claude.json"

    def cli(self, raw, code=0):
        result = subprocess.run([sys.executable, "-B", tool.__file__, str(self.file)],
                                input=raw, text=True, capture_output=True, timeout=5)
        self.assertEqual(result.returncode, code)
        self.assertEqual(result.stderr, "")
        self.assertNotIn("비공개", result.stdout)
        self.assertNotIn(str(self.folder), result.stdout)
        return result.stdout.strip()

    def test_only_quota_fields(self):
        source = sample(int(time.time()))
        expected = json.loads(json.dumps(source["rate_limits"]))
        source.update(session_id="비공개", workspace={"current_dir": "비공개"})
        source["rate_limits"]["spend_limit"] = {"used_usd": 20}
        source["rate_limits"]["five_hour"]["other"] = "비공개"
        self.assertEqual(self.cli(json.dumps(source)), "5시간 75% · 주간 40% 남음")
        saved = json.loads(self.file.read_bytes())
        self.assertEqual(set(saved), {"as_of", "rate_limits"})
        self.assertIs(type(saved["as_of"]), int)
        self.assertEqual(saved["rate_limits"], expected)
        self.assertEqual(self.file.stat().st_mode & 0o077, 0)

    def test_invalid_window_is_independent(self):
        for key, duration in [("five_hour", 18000), ("seven_day", 604800)]:
            source = sample()
            limits = source["rate_limits"]
            for item in [None, 3, {}, window(-1, NOW + 5), window(101, NOW + 5),
                         window("5", NOW + 5), window(True, NOW + 5), window(float("nan"), NOW + 5),
                         window(0, NOW), window(1, NOW - 1), window(3, NOW + duration + 301),
                         window(3, str(NOW + 1)), window(3, (NOW + 10) * 1000)]:
                limits[key] = item
                saved = tool.snapshot(source, NOW)["rate_limits"]
                self.assertEqual(len(saved), 1)
                self.assertNotIn(key, saved)
            limits[key] = window(0, NOW + duration + 300)
            self.assertEqual(tool.snapshot(source, NOW)["rate_limits"], limits)

    def test_remaining(self):
        for used, expected in [(0, "100%"), (.4, ">99%"), (99.9, "<1%"), (100, "0%")]:
            data = tool.snapshot({"rate_limits": {"seven_day": window(used, NOW + 1)}}, NOW)
            self.assertEqual(tool.status(data), f"주간 {expected} 남음")

    def test_keep_last_valid_file(self):
        tool.save(self.file, tool.snapshot(sample(), NOW))
        original = self.file.read_bytes()
        for raw in ["{}", "null", "[]", '{"rate_limits":null}', '{"rate_limits":{"five_hour":{}}}']:
            self.assertEqual(self.cli(raw), "Claude · 한도 정보 없음")
        self.cli("비공개", code=1)
        self.cli(" " * (tool.MAX_INPUT + 1), code=1)
        older = tool.snapshot(sample(), NOW - 1)
        tool.save(self.file, older)
        self.assertEqual(self.file.read_bytes(), original)

    def test_same_file_and_shorter_data(self):
        tool.save(self.file, tool.snapshot(sample(), NOW))
        identity = self.file.stat().st_ino
        update = tool.snapshot({"rate_limits": {"five_hour": window(30, NOW + 100)}}, NOW + 1)
        tool.save(self.file, update)
        self.assertEqual(identity, self.file.stat().st_ino)
        self.assertEqual(json.loads(self.file.read_bytes()), update)

    def test_refuse_unrelated_files(self):
        source = sample(int(time.time()))
        for content in ["", "비공개", "{}", json.dumps(dict(source, as_of=NOW, other="비공개"))]:
            self.file.write_text(content)
            self.cli(json.dumps(source), code=1)
            self.assertEqual(self.file.read_text(), content)

    def test_refuse_links(self):
        data = tool.snapshot(sample(), NOW)
        tool.save(self.file, data)
        original = self.file.read_bytes()
        sub = self.folder / "alias"
        sub.symlink_to(self.folder, target_is_directory=True)
        symbolic = self.folder / "symbolic"
        symbolic.symlink_to(self.file)
        hard = self.folder / "hard"
        for path in [sub / self.file.name, symbolic, hard]:
            if path == hard:
                import os
                os.link(self.file, hard)
            with self.assertRaises((OSError, ValueError)):
                tool.save(path, tool.snapshot(sample(), NOW + 1))
            self.assertEqual(self.file.read_bytes(), original)


if __name__ == "__main__":
    unittest.main()
