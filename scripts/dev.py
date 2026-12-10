"""Start the local game and diagnose developer tool setup."""

import argparse
from functools import partial
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
import os
from pathlib import Path
import shutil
import signal
import subprocess
import sys

from balance import ROOT, executable_command


def start(command):
    group = {"creationflags": subprocess.CREATE_NEW_PROCESS_GROUP} if os.name == "nt" else {
        "start_new_session": True
    }
    return subprocess.Popen(command, cwd=ROOT, **group)


def stop(process):
    if process.poll() is not None:
        return
    if os.name == "nt":
        subprocess.run(["taskkill", "/pid", str(process.pid), "/t", "/f"],
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=False)
    else:
        os.killpg(process.pid, signal.SIGTERM)
    try:
        process.wait(timeout=5)
    except subprocess.TimeoutExpired:
        if os.name == "nt":
            process.kill()
        else:
            os.killpg(process.pid, signal.SIGKILL)
        process.wait()


def game(args):
    build = executable_command(args.sbt, "fastOptJS")
    handler = partial(SimpleHTTPRequestHandler, directory=ROOT)
    try:
        server = ThreadingHTTPServer(("127.0.0.1", args.port), handler)
    except OSError as error:
        raise RuntimeError(f"Cannot bind game port {args.port}. Choose another with --port. {error}") from error

    with server:
        server.timeout = 0.25
        process = start(build)
        try:
            if process.wait():
                raise RuntimeError("The initial game build failed. Run `python scripts/dev.py doctor` to check your setup.")
        finally:
            stop(process)
        watcher = start(executable_command(args.sbt, "~fastOptJS")) if args.watch else None
        try:
            print(f"Open http://127.0.0.1:{server.server_port}/ (Ctrl+C to stop)", flush=True)
            while watcher is None or watcher.poll() is None:
                server.handle_request()
            raise RuntimeError("The sbt watch process stopped.")
        finally:
            if watcher is not None:
                stop(watcher)


def tool_version(name, executable, version_args, needed_for, help_text):
    path = shutil.which(executable)
    if path is None and Path(executable).is_file():
        path = str(Path(executable).resolve())
    if path is None:
        print(f"{name} missing ({needed_for}). {help_text}")
        return
    try:
        result = subprocess.run(executable_command(path, *version_args), cwd=ROOT,
                                capture_output=True, text=True, timeout=10)
        lines = (result.stdout + result.stderr).strip().splitlines()
        version = lines[0] if lines and result.returncode == 0 else "version check unavailable"
    except (OSError, subprocess.TimeoutExpired):
        version = "version check unavailable"
    print(f"{name}: {path} ({version}, {needed_for})")


def doctor(args):
    print(f"Python: {sys.executable} ({sys.version.split()[0]}, all local scripts)")
    tool_version("Java", "java", ["-version"], "game, Workshop and balance builds",
                 "Install a JDK and add its bin directory to PATH.")
    tool_version("sbt", args.sbt, ["--script-version"], "game, Workshop and balance builds",
                 "Install sbt and add it to PATH, or pass --sbt PATH.")
    tool_version("Node", "node", ["--version"], "Workshop and balance tools",
                 "Install Node.js and add it to PATH.")
    browser = os.environ.get("CHROMIUM_PATH") or shutil.which("chromium") or shutil.which("chromium-browser")
    if browser is None:
        try:
            from playwright.sync_api import sync_playwright
            with sync_playwright() as playwright:
                candidate = playwright.chromium.executable_path
                if Path(candidate).is_file():
                    browser = candidate
        except (ImportError, OSError):
            pass
    tool_version("Chromium", browser or "chromium", ["--version"], "Chromium browser checks",
                 "Install tests/requirements-browser.txt, then run `python -m playwright install chromium` or set CHROMIUM_PATH.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    launch = commands.add_parser("game", help="Build and serve the game")
    launch.add_argument("--port", type=int, default=8000)
    launch.add_argument("--watch", action="store_true", help="Rebuild when sources change")
    diagnose = commands.add_parser("doctor", help="Show tools found on this machine")
    for command in (launch, diagnose):
        command.add_argument("--sbt", default="sbt", metavar="PATH")
    args = parser.parse_args()
    try:
        if args.command == "game":
            game(args)
        else:
            doctor(args)
    except KeyboardInterrupt:
        return 0
    except (OSError, RuntimeError, OverflowError) as error:
        print(error, file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
