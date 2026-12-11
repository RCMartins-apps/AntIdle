"""Check portable executable launching for the local developer tools."""
import importlib.util
import os
import subprocess
from tempfile import TemporaryDirectory
from pathlib import Path
import unittest


spec = importlib.util.spec_from_file_location(
    "balance", Path(__file__).resolve().parents[1] / "scripts/balance.py"
)
balance = importlib.util.module_from_spec(spec)
spec.loader.exec_module(balance)


class ExecutableCommand(unittest.TestCase):
    def test_windows_batch_launcher_uses_command_processor(self):
        found = {
            "sbt": r"C:\Program Files (x86)\sbt\bin\sbt.BAT",
            "cmd.exe": r"C:\Windows\System32\cmd.exe",
        }
        command = balance.executable_command(
            "sbt", "set ThisBuild / offline := true", "balance/fastOptJS",
            platform="nt", finder=found.get, command_processor=found["cmd.exe"],
        )
        self.assertEqual(
            command,
            r'C:\Windows\System32\cmd.exe /d /v:off /s /c '
            r'""C:\Program Files (x86)\sbt\bin\sbt.BAT" '
            '"set ThisBuild / offline := true" "balance/fastOptJS""',
        )

    @unittest.skipUnless(os.name == "nt", "requires Windows cmd.exe")
    def test_windows_batch_receives_each_sbt_argument(self):
        with TemporaryDirectory(prefix="Ant Idle (sbt) ") as directory:
            launcher = Path(directory) / "sbt.BAT"
            launcher.write_text("@echo off\necho %~1\necho %~2\n", encoding="ascii")
            output = subprocess.check_output(
                balance.executable_command(
                    str(launcher), "set ThisBuild / offline := true", "balance/fastOptJS"
                ),
                text=True,
            )
        self.assertEqual(output.splitlines(), ["set ThisBuild / offline := true", "balance/fastOptJS"])

    def test_native_and_unix_launchers_run_directly(self):
        command = balance.executable_command(
            "sbt", "balance/fastOptJS", platform="posix",
            finder=lambda _: "/usr/local/bin/sbt",
        )
        self.assertEqual(command, [os.path.abspath("/usr/local/bin/sbt"), "balance/fastOptJS"])

    def test_relative_launcher_is_resolved_before_changing_directory(self):
        command = balance.executable_command(
            "./tools/sbt", "fastOptJS", platform="posix",
            finder=lambda executable: executable,
        )
        self.assertEqual(command, [str(Path("tools/sbt").absolute()), "fastOptJS"])

    def test_missing_launcher_has_actionable_error(self):
        with self.assertRaisesRegex(FileNotFoundError, "add it to PATH"):
            balance.executable_command(
                "definitely-missing-antidle-sbt",
                platform="nt",
                finder=lambda _: None,
            )


if __name__ == "__main__":
    unittest.main()
