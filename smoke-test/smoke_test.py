#!/usr/bin/env python3
"""Boot a real Minecraft server with a Donation Store plugin and check that it works.

The test runs the server three times against a fake webstore API:

1. Fresh install: no config file. Runs /ds, /ds help, /ds status, /ds connect and /ds currency from the console, and
   replaces the key.
2. Restart: the saved connection must be reused, and the purchase queue must run. The webstore refuses to confirm
   that the command was run, and then the server is killed.
3. Restart: the command must be confirmed without running again.

Only the standard library is used. Example:

    python3 smoke-test/smoke_test.py bukkit --server paper-1.21.11.jar \
        --plugin bukkit/target/donation-store-bukkit-2.3.jar --java /path/to/jdk21/bin/java --accept-eula
"""
import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

OLD_SECRET = "smoke-old-secret"
SECRET = "smoke-secret"
# Donation Store 2.6 uses UUIDs. The unit tests also cover the numbers of 2.5.
COMMAND_ID = "9820478a-65da-47e4-8761-41993399408{}"
PACKAGE_ID = "75c598d2-a01b-4c4f-b6b3-8a88f21e4428"
OFFLINE_UUID = "28408e37-5b7d-4c6d-b723-b7a845418dcd"
HELP_LINE = "/ds help : Runs the help command"

# ready: log line printed when the server accepts commands
# marker: console command the fake webstore sells, and the log text which proves that it ran
PLATFORMS = {
    "bukkit": dict(plugins="plugins", config="plugins/Donation-Store-Bukkit/config.yml", ready=r"Done \(.*\)!",
                   stop="stop", marker=("say smoke-{username}", "smoke-Buyer"), delay=(r"queue_delay: \d+", "queue_delay: 5")),
    "bungeecord": dict(plugins="plugins", config="plugins/Donation-Store-BungeeCord/config.yml", ready=r"Listening on",
                       stop="end", marker=("ds help", HELP_LINE), delay=(r"queue_delay: \d+", "queue_delay: 5")),
    "velocity": dict(plugins="plugins", config="plugins/donationstore/config.conf", ready=r"Done \(.*\)!",
                     stop="shutdown", marker=("ds help", HELP_LINE), delay=(r"queue-delay=\d+", "queue-delay=5")),
    "sponge": dict(plugins="mods", config="config/donationstore/config.conf", ready=r"Done \(.*\)!",
                   stop="stop", marker=("say smoke-{username}", "smoke-Buyer"), delay=(r"queue-delay=\d+", "queue-delay=5")),
}

# Any of these in the log means that the plugin, or a library inside it, does not fit the server.
FATAL = re.compile(r"NoClassDefFoundError|NoSuchMethodError|NoSuchFieldError|ClassNotFoundException|"
                   r"UnsupportedClassVersionError|AbstractMethodError|IncompatibleClassChangeError|LinkageError|"
                   r"Could not load '?plugins|Error occurred while enabling|Can't create plugin|Error loading plugin|"
                   r"Legacy plugin|does not specify an api-version")


class FakeWebstore:
    """Serves the endpoints the plugins use, and drops commands from the queue once they are acknowledged."""

    def __init__(self, marker_command):
        self.requests = []
        self.executed = []
        self.selling = False
        self.confirming = False
        self.delay = 0
        self.secret = OLD_SECRET
        self.commands = [
            self.command(1, marker_command, False),
            self.command(2, "ds smoke-must-not-run", True),
            self.command(3, "ds-smoke-unknown-command", False),
        ]
        store = self

        class Handler(BaseHTTPRequestHandler):
            def do_GET(self):
                store.handle(self, None)

            def do_POST(self):
                store.handle(self, json.loads(self.rfile.read(int(self.headers["Content-Length"]))))

            def log_message(self, *args):
                pass

        self.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.url = f"http://127.0.0.1:{self.server.server_port}/api"
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    @staticmethod
    def command(command_id, command, require_online):
        return {"id": COMMAND_ID.format(command_id), "command": command, "uuid": OFFLINE_UUID, "username": "Buyer",
                "require_online": require_online, "server": "smoke", "amount": "1",
                "package": {"id": PACKAGE_ID, "price": "1.00", "name": "Smoke"}}

    def handle(self, request, body):
        path = request.path.removeprefix("/api/")
        self.requests.append(path)
        status, response = 200, {}
        if request.headers.get("Secret-Key") != self.secret:
            status, response = 401, {"error": {"message": "Invalid secret key"}}
        elif path == "information":
            response = {"webstore": {"name": "Smoke Store"}, "server": {"name": "smoke"}}
        elif path == "queue":
            pending = [c for c in self.commands if self.selling and c["id"] not in self.executed]
            response = {"webstore": {"type": "ON"}, "payments": [
                {"meta": {"transaction_id": "tx"}, "commands": pending, "variables": []}]}
        elif path == "commands/execute" and not self.confirming:
            status, response = 500, {"error": {"message": "Smoke outage"}}
        elif path == "commands/execute":
            self.executed.extend(body["commands"])
            response = {"message": "ok"}
        elif path == "currency/give":
            time.sleep(self.delay)
            response = {"message": f"{body['amount']} {body['currency_code']} given to {body['username']}"}
        payload = json.dumps(response).encode()
        request.send_response(status)
        request.send_header("Content-Type", "application/json")
        request.send_header("Content-Length", str(len(payload)))
        request.end_headers()
        request.wfile.write(payload)


class Server:
    def __init__(self, args, directory):
        self.lines = []
        self.process = subprocess.Popen(
            [args.java, "-Xmx1536M", "-Ddonationstore.allow-insecure-http=true", "-jar", str(Path(args.server).resolve()), *args.server_args.split()],
            cwd=directory, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
            errors="replace")
        threading.Thread(target=self.read, daemon=True).start()

    def read(self):
        for line in self.process.stdout:
            self.lines.append(line.rstrip())

    def send(self, command):
        self.process.stdin.write(command + "\n")
        self.process.stdin.flush()

    def wait_for(self, pattern, timeout, start=0):
        deadline = time.time() + timeout
        while time.time() < deadline:
            if any(re.search(pattern, line) for line in self.lines[start:]):
                return True
            if self.process.poll() is not None:
                time.sleep(0.5)
                return any(re.search(pattern, line) for line in self.lines[start:])
            time.sleep(0.2)
        return False

    def stop(self, command):
        if self.process.poll() is not None:
            return False
        self.send(command)
        try:
            return self.process.wait(60) == 0
        except subprocess.TimeoutExpired:
            self.process.kill()
            return False


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("platform", choices=PLATFORMS)
    parser.add_argument("--server", required=True, help="server jar")
    parser.add_argument("--plugin", required=True, help="shaded plugin jar")
    parser.add_argument("--java", default="java", help="java binary to run the server with")
    parser.add_argument("--server-args", default="", help="arguments for the server, such as 'nogui'")
    parser.add_argument("--port", type=int, default=25599, help="for bukkit and sponge, the proxies use their default port")
    parser.add_argument("--log", help="write the full server log to this file")
    parser.add_argument("--accept-eula", action="store_true", help="accept https://aka.ms/MinecraftEULA")
    args = parser.parse_args()
    if not args.accept_eula and args.platform in ("bukkit", "sponge"):
        parser.error("--accept-eula is needed to run a Minecraft server")

    platform = PLATFORMS[args.platform]
    marker_command, marker_text = platform["marker"]
    store = FakeWebstore(marker_command)
    directory = Path(tempfile.mkdtemp(prefix="ds-smoke-"))
    (directory / platform["plugins"]).mkdir()
    shutil.copy(args.plugin, directory / platform["plugins"])
    (directory / "eula.txt").write_text("eula=true\n")
    (directory / "server.properties").write_text(
        f"online-mode=false\nserver-port={args.port}\nserver-ip=127.0.0.1\nlevel-type=flat\nview-distance=2\n")

    results = []
    log = []

    def check(name, passed):
        results.append(passed)
        print(f"{'PASS' if passed else 'FAIL'}  {name}", flush=True)

    server = None
    try:
        server = Server(args, directory)
        started = server.wait_for(platform["ready"], 420)
        check("server starts", started)
        if not started:
            print("\n".join("      " + line[:300] for line in server.lines[-15:]))
            return 1
        for command, expected in [
            ("ds", "Type /ds help for command information"),
            ("ds help", re.escape(HELP_LINE)),
            ("ds currency Buyer gold 5", "has not yet been setup"),
            ("ds status", "Webstore: not connected"),
            ("ds connect wrong-key " + store.url, "Invalid secret key"),
            (f"ds connect {OLD_SECRET} {store.url}", "Connected to webstore Smoke Store"),
            ("ds help", re.escape(HELP_LINE)),
            (f"ds connect {SECRET} {store.url}", "Connected to webstore Smoke Store"),
            ("ds connect wrong-key " + store.url, "Invalid secret key"),
            ("ds reload", "The configuration is reloaded"),
            ("ds status", "Last poll: .*succeeded"),
        ]:
            if SECRET in command:
                store.secret = SECRET
            if command == "ds status":
                time.sleep(3)
            start = len(server.lines)
            server.send(command)
            check(f"/{command.split(' http')[0]}", server.wait_for(expected, 20, start))
        store.delay = 6
        start = len(server.lines)
        server.send("ds currency Buyer gold 5")
        server.send("ds help")
        check("commands run while the webstore is slow", server.wait_for(re.escape(HELP_LINE), 3, start)
              and not server.wait_for("gold given", 0.5, start))
        check("/ds currency", server.wait_for("5 gold given to Buyer", 20, start))
        check("server stops", server.stop(platform["stop"]))
        log += server.lines

        config = directory / platform["config"]
        text = config.read_text() if config.exists() else ""
        check("connection is saved", SECRET in text and store.url in text and "wrong-key" not in text and OLD_SECRET not in text)
        if os.name == "posix":
            check("config file is only readable by its owner", config.exists() and config.stat().st_mode & 0o077 == 0)
        text, replaced = re.subn(*platform["delay"], text)
        check("default queue delay is saved", replaced == 1)
        if text:
            config.write_text(text)

        store.requests.clear()
        store.selling = True
        server = Server(args, directory)
        check("server restarts", server.wait_for(platform["ready"], 240))
        check("purchased command runs", server.wait_for(re.escape(marker_text), 60))
        check("failed confirmation is logged", server.wait_for("Smoke outage", 20))
        time.sleep(6)
        check("purchased command runs once", sum(marker_text in line for line in server.lines) == 1)
        server.process.kill()
        server.process.wait()
        log += server.lines

        store.requests.clear()
        store.confirming = True
        server = Server(args, directory)
        check("server restarts after a crash", server.wait_for(platform["ready"], 240))
        check("purchased command is confirmed", server.wait_for(r"The webstore confirmed purchased commands \[" + COMMAND_ID.format(1) + r"\]", 60))
        time.sleep(12)
        check("purchased command does not run again", not any(marker_text in line for line in server.lines))
        check("offline player and unknown command are not acknowledged", store.executed == [COMMAND_ID.format(1)])
        check("queue is polled again after the purchase", store.requests[:3] == ["queue", "commands/execute", "queue"])
        check("nothing is sent when there is nothing to confirm", store.requests.count("commands/execute") == 1)
        check("server stops again", server.stop(platform["stop"]))
        log += server.lines

        fatal = [line for line in log if FATAL.search(line)]
        check("no linkage or plugin load errors", not fatal)
        for line in fatal[:10]:
            print("      " + line[:300])
    finally:
        if server and server.process.poll() is None:
            server.process.kill()
        if args.log:
            Path(args.log).write_text("\n".join(log if log else server.lines if server else []))
        shutil.rmtree(directory, ignore_errors=True)

    return 0 if all(results) else 1


if __name__ == "__main__":
    sys.exit(main())
