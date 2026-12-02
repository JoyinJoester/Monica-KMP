"""Exercise the packaged desktop access service and MCP client using a new synthetic profile only."""
import argparse
import json
import os
from pathlib import Path
import queue
import secrets
import socket
import subprocess
import tempfile
import threading
import time


def verify(resources, work, probe, java, binary=None):
    binary = binary or resources / "client-access" / ("monica-desktop-access.exe" if os.name == "nt" else "monica-desktop-access")
    assert binary.is_file() and resources.is_absolute()
    # No live config, portable marker, upstream service or operating-system credentials.
    assert not (resources / "credential-gateway").exists()
    assert not any(p.name in {"monica-pass", "monica-pass.exe"} for p in resources.rglob("*"))
    work.mkdir()
    env = {**os.environ, "LOCALAPPDATA": str(work), "XDG_STATE_HOME": str(work), "HOME": str(work)}
    password = "Synthetic-Desktop-Interop-64!"
    token = "synthetic-" + secrets.token_hex(16)
    config = work / "issues" / "config.json"
    vault = config.with_name("gateway.mdbx")
    def cli(args, values=None, success=True):
        result = subprocess.run([str(binary), "--config", str(config), "--json", *(["--secrets-stdin"] if values else []), *args],
                                input=json.dumps(values or {}).encode() + b"\n", capture_output=True, timeout=40, env=env)
        assert token.encode() not in result.stdout + result.stderr and password.encode() not in result.stdout + result.stderr
        assert (result.returncode == 0) == success, (args[0], result.returncode)
        return json.loads(result.stdout or result.stderr)
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    # This profile is created by the service. Assign a free test port before
    # signing the grant used by the client so its endpoint matches that port.
    cli(["add", "connection", "--provider", "github", "--repo", "example/fixture"],
        {"password": password, "token": token})
    data = json.loads(config.read_bytes())
    data["listen"] = f"127.0.0.1:{port}"
    config.write_text(json.dumps(data), encoding="utf-8")
    for name in ["desktop-reader", "other-reader"]:
        cli(["grant", name, "--connection", "connection", "--repo", "example/fixture"], {"password":password})
    for forbidden in [["tui"], ["--json", "status"], ["init"], ["commands"]]:
        assert subprocess.run([str(binary), *forbidden], capture_output=True, env=env).returncode != 0
    settings = cli(["mcp-config", "desktop-reader", "--preview-repository"])["data"]["mcp"]
    entry = settings["mcpServers"]["desktop-reader"]
    assert set(entry) == {"command", "args"} and Path(entry["command"]).resolve() == binary.resolve()
    args = entry["args"]
    assert args[:2] == ["mcp", "--client"] and args[3:] == ["--repository-only"]
    if probe:
        subprocess.run([java, "-Djava.awt.headless=true", "-cp", probe,
                        "com.monicapass.kmp.platform.DesktopProviderCliProbeKt", str(binary), str(work / "provider-fixture")],
                       env=env, check=True, timeout=140)
        subprocess.run([java, "-Dcompose.application.resources.dir=" + str(resources), "-cp", probe,
                        "com.monicapass.kmp.platform.DesktopGatewayVaultProbeKt", str(vault)],
                       env=env, check=True, timeout=60)
    broker = subprocess.Popen([str(binary), "--config", str(config), "--json", "--secrets-stdin", "serve", "--grant", "desktop-reader"], env=env,
                              stdin=subprocess.PIPE, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    bridge = None
    try:
        broker.stdin.write(json.dumps({"password": password}).encode() + b"\n"); broker.stdin.flush()
        until = time.monotonic() + 20
        while time.monotonic() < until and broker.poll() is None:
            try:
                with socket.create_connection(("127.0.0.1", port), timeout=.3):
                    break
            except OSError:
                time.sleep(.15)
        else:
            raise ValueError("Isolated broker did not start")
        import urllib.request, urllib.error
        other = json.loads((config.parent / "clients/other-reader.client.json").read_bytes())
        req = urllib.request.Request(f"http://127.0.0.1:{port}/v1/repository/tools", headers={"Authorization":"Bearer "+other["capability"]})
        try:
            urllib.request.build_opener(urllib.request.ProxyHandler({})).open(req, timeout=3).close()
            raise AssertionError("unselected grant admitted")
        except urllib.error.HTTPError as err:
            assert err.code in (401,403)
        bridge = subprocess.Popen([entry["command"], *args], env=env, stdin=subprocess.PIPE,
                                  stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
        replies = queue.Queue()
        def reader():
            try:
                for line in bridge.stdout:
                    assert token.encode() not in line and password.encode() not in line
                    replies.put(json.loads(line))
            except Exception as exc:
                replies.put(exc)
        threading.Thread(target=reader, daemon=True).start()
        def send(method, params, ident=None):
            msg = dict(jsonrpc="2.0", method=method, params=params)
            if ident is not None: msg["id"] = ident
            bridge.stdin.write(json.dumps(msg).encode() + b"\n"); bridge.stdin.flush()
            if ident is not None:
                res = replies.get(timeout=12)
                assert isinstance(res, dict) and res.get("id") == ident, method
                return res
        hello = send("initialize", {"protocolVersion": "2025-11-25", "capabilities": {},
                     "clientInfo": {"name": "desktop-fixture", "version": "1"}}, 1)
        assert hello["result"]["serverInfo"]["name"] == "monica-repository"
        send("notifications/initialized", {})
        names = {t["name"] for t in send("tools/list", {}, 2)["result"]["tools"]}
        assert names == {"monica_list_connections", "github_list_issues", "github_get_issue"}
        cat = send("tools/call", {"name": "monica_list_connections", "arguments": {}}, 3)
        assert cat["result"]["structuredContent"]["connections"][0]["repositories"] == ["example/fixture"]
        refused = send("tools/call", {"name": "github_get_issue", "arguments": {"repository":"example/other","number":1}}, 4)
        assert refused["result"]["isError"]
        assert refused["result"]["structuredContent"]["error"]["code"] == "permission_denied"
        # Change only this process-created profile. A client with a cached tool list
        # must not keep using a now service-wide capability on the desktop endpoint.
        original = config.read_bytes()
        changed = json.loads(original)
        grant = next(g for g in changed["grants"] if g["name"] == "desktop-reader")
        grant.update(repositories=["*"], operations=["api_read"])
        try:
            config.write_text(json.dumps(changed), encoding="utf-8")
            cli(["mcp-config", "desktop-reader", "--preview-repository"], success=False)
            refused = send("tools/call", {"name":"monica_list_connections","arguments":{}}, 6)
            assert refused["result"]["isError"]
        finally:
            config.write_bytes(original)
        # The desktop process disappearing closes its writer without sending a lock command.
        broker.stdin.close()
        assert broker.wait(timeout=4) == 0
        blocked = send("tools/call", {"name":"monica_list_connections","arguments":{}}, 5)
        assert blocked["result"]["isError"]
        print("Packaged access service, scoped MCP, cross-repository and unselected-grant refusal, and owner disconnect passed")
    finally:
        if bridge is not None:
            bridge.stdin.close()
            try: bridge.wait(timeout=4)
            except subprocess.TimeoutExpired: bridge.kill(); bridge.wait()
        if broker.poll() is None:
            try: cli(["lock"]); broker.wait(timeout=4)
            except Exception: broker.terminate(); broker.wait(timeout=5)


if __name__ == "__main__":
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--resources", type=Path, required=True)
    ap.add_argument("--work", type=Path, help="a new isolated directory; must not exist")
    ap.add_argument("--probe-classpath", help="desktop test classes and packaged app JARs")
    ap.add_argument("--java", default="java")
    a = ap.parse_args()
    if a.work:
        verify(a.resources.resolve(), a.work.resolve(), a.probe_classpath, a.java)
    else:
        with tempfile.TemporaryDirectory() as tmp:
            verify(a.resources.resolve(), Path(tmp) / "profile", a.probe_classpath, a.java)
