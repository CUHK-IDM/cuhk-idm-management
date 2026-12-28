#!/usr/bin/env python3
"""Server-installed receiver for a verified edge layout. No remote command arguments."""
import fcntl
import hashlib
import json
import os
from pathlib import Path
import re
import signal
import shutil
import subprocess
import sys
import tarfile
import tempfile
import time

DOMAIN = "management.cuhkidm.com"
LIMIT = 512 * 1024 * 1024
SLOTS = {"blue": ("api", 18988), "green": ("api_green", 18987)}


def require(ok, message):
    if not ok:
        raise RuntimeError(message)


def unpack(stream, directory, first_line=None):
    header = re.fullmatch(rb"([0-9a-f]{40}) ([0-9a-f]{64})\n", stream.readline(108) if first_line is None else first_line)
    require(header, "Invalid release header")
    revision, expected = (value.decode() for value in header.groups())
    digest = hashlib.sha256()
    with tempfile.TemporaryFile(dir=directory) as archive:
        while chunk := stream.read(1024 * 1024):
            require(archive.tell() + len(chunk) <= LIMIT, "Archive too large")
            digest.update(chunk)
            archive.write(chunk)
        require(digest.hexdigest() == expected, "Checksum mismatch")
        archive.seek(0)
        total = 0
        with tarfile.open(fileobj=archive, mode="r|gz") as bundle:
            for count, item in enumerate(bundle, 1):
                parts = item.name.split("/")
                require(count <= 50000 and all(p not in ("", ".", "..") for p in parts),
                        "Invalid archive path")
                require((parts[0] == "web" or item.name in ("REVISION", "app.jar"))
                        and (item.isfile() or item.isdir()), "Unexpected archive entry")
                total += item.size
                require(total <= 3 * LIMIT, "Expanded archive too large")
                target = directory.joinpath(*parts)
                if item.isdir():
                    target.mkdir(parents=True, exist_ok=True)
                else:
                    target.parent.mkdir(parents=True, exist_ok=True)
                    with bundle.extractfile(item) as source, target.open("xb") as output:
                        shutil.copyfileobj(source, output)
    for name in ("app.jar", "web/index.html", "web/admin/index.html", "REVISION"):
        path = directory / name
        require(path.is_file() and path.stat().st_size, "Missing release file")
    require((directory / "REVISION").read_text().strip() == revision, "Wrong revision")
    return revision


def compose(runtime, *args, env_file=".env"):
    return subprocess.check_output(
        ["docker", "compose", "--env-file", str(env_file), "-f", "compose.yml", *args],
        cwd=runtime, stdin=subprocess.DEVNULL, timeout=150, text=True
    ).strip()


def fetch(path):
    return subprocess.check_output(
        ["curl", "-fsS", "--noproxy", "*", "--max-time", "5",
         "--resolve", f"{DOMAIN}:443:127.0.0.1", f"https://{DOMAIN}{path}"],
        stdin=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=8
    )


def warm(port):
    for _ in range(45):
        try:
            ready = subprocess.check_output(
                ["curl", "-fsS", "--noproxy", "*", "--max-time", "2",
                 "-H", f"Host: {DOMAIN}", "-H", "X-Forwarded-Proto: https",
                 f"http://127.0.0.1:{port}/health"],
                stdin=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=4)
            if ready.strip() == b"true":
                return
        except subprocess.SubprocessError:
            pass
        time.sleep(2)
    raise RuntimeError("API health check failed")


def switch(site, target, name="current"):
    with tempfile.TemporaryDirectory(dir=site) as tmp:
        link = Path(tmp) / "current"
        link.symlink_to(target)
        link.replace(site / name)


def atomic_file(path, data, mode=0o600):
    with tempfile.TemporaryDirectory(dir=path.parent) as tmp:
        candidate = Path(tmp) / "data"
        candidate.write_bytes(data)
        candidate.chmod(mode)
        candidate.replace(path)


def set_owner(runtime, revision):
    directory = runtime / "private/schedule"
    directory.mkdir(parents=True, exist_ok=True)
    directory.chmod(0o755)
    atomic_file(directory / "active", (revision + "\n").encode(), 0o644)


def candidate_up(runtime, settings, slot):
    service, port = SLOTS[slot]
    with tempfile.NamedTemporaryFile(dir=runtime) as config:
        config.write(settings)
        config.flush()
        compose(runtime, "up", "-d", "--no-deps", "--force-recreate", "--pull", "never",
                service, env_file=config.name)
    warm(port)


def stop_slot(runtime, slot):
    compose(runtime, "--profile", slot, "stop", "-t", "20", SLOTS[slot][0])


def require_capacity():
    available = int(re.search(r"MemAvailable:\s+(\d+)", Path("/proc/meminfo").read_text())[1])
    require(available >= 900 * 1024, "Insufficient memory for a second API. Live version untouched.")


def verify_site(web):
    for url, name in (("/login", "index.html"), ("/admin/", "admin/index.html")):
        require(fetch(url) == (web / name).read_bytes(), "Unexpected static version")
    require(fetch("/api/health").strip() == b"true", "Public API failed")
    expected = b"green" if (web / ".green").is_file() else b"blue"
    headers = subprocess.check_output([
        "curl", "-fsS", "--noproxy", "*", "--max-time", "5", "-D", "-", "-o", "/dev/null",
        "--resolve", f"{DOMAIN}:443:127.0.0.1", f"https://{DOMAIN}/api/health"
    ], timeout=8)
    require(b"x-management-slot: " + expected in headers.lower().splitlines(), "Incorrect live API slot")


def deploy(runtime, site, stream):
    first_line = stream.readline(108)
    require(first_line == b"CHECK\n" or re.fullmatch(rb"[0-9a-f]{40} [0-9a-f]{64}\n", first_line),
            "Expected a check or release header")
    current = site / "current"
    require(current.is_symlink() and current.is_dir(), "Missing active static site")
    old_link = os.readlink(current)
    config = runtime / ".env"
    require(config.is_file() and not config.is_symlink(), "Missing local config")
    previous = config.read_bytes()
    pattern = rb"(?m)^RELEASE=([A-Za-z0-9_-][A-Za-z0-9._-]*)$"
    versions = re.findall(pattern, previous)
    require(len(versions) == 1, "Expected a single RELEASE assignment")
    old = versions[0].decode()
    old_jar = runtime / "releases" / old / "app.jar"
    require(old_jar.is_file(), "Previous JAR unavailable")
    slot = "green" if (current / ".green").is_file() else "blue"
    profile = rb"(?m)^COMPOSE_PROFILES=(blue|green)$"
    require(re.findall(profile, previous) == [slot.encode()], "API slot differs from static site")
    active = compose(runtime, "ps", "-q", SLOTS[slot][0])
    require(re.fullmatch("[a-f0-9]{12,64}", active), "Expected one running API")
    mounts = json.loads(subprocess.check_output(
        ["docker", "inspect", "--format", "{{json .Mounts}}", active], timeout=15))
    require(any(m["Destination"] == "/srv/app.jar" and m["Source"] == str(old_jar)
                and not m["RW"] for m in mounts), "API runtime differs from template")
    require(current.resolve() == (site / "releases" / old).resolve(), "Frontend and API revisions differ")
    if first_line == b"CHECK\n":
        compose(runtime, "config", "--quiet")
        verify_site(current)
        print(f"READY {old}")
        return
    target = "green" if slot == "blue" else "blue"
    require_capacity()
    with tempfile.TemporaryDirectory(dir=runtime) as tmp:
        stage = Path(tmp)
        revision = unpack(stream, stage, first_line)
        api = runtime / "releases" / revision
        web = site / "releases" / revision
        require(not api.exists() and not web.exists(), "Release already exists")
        require((site / "releases").is_dir(), "Missing static releases directory")
        api.mkdir(mode=0o755)
        for name in ("app.jar", "REVISION"):
            (stage / name).replace(api / name)
            (api / name).chmod(0o644)
        shutil.copytree(stage / "web", web)
        require(not (web / ".green").exists(), "Unexpected slot marker")
        if target == "green":
            (web / ".green").touch()
        for folder, _, files in os.walk(web):
            Path(folder).chmod(0o755)
            for name in files:
                (Path(folder) / name).chmod(0o644)
    settings = re.sub(pattern, b"RELEASE=" + revision.encode(), previous)
    settings = re.sub(profile, b"COMPOSE_PROFILES=" + target.encode(), settings)
    fallback = site / "previous"
    former = os.readlink(fallback) if fallback.is_symlink() else None
    try:
        set_owner(runtime, old)
        candidate_up(runtime, settings, target)
        switch(site, old_link, "previous")
        atomic_file(config, settings)
        # OpenResty checks .green under current. Both assets and API change in one rename.
        switch(site, f"releases/{revision}")
        verify_site(web)
        set_owner(runtime, revision)
    except BaseException:
        print("Deployment failed, preserving previous API", file=sys.stderr)
        switch(site, old_link)
        atomic_file(config, previous)
        set_owner(runtime, old)
        if former is not None:
            switch(site, former, "previous")
        else:
            fallback.unlink(missing_ok=True)
        stop_slot(runtime, target)
        raise
    # Do not point traffic back at a stopped process if cleanup itself fails.
    stop_slot(runtime, slot)
    print(f"Published {revision}, previous API {old}")


if __name__ == "__main__":
    signal.signal(signal.SIGHUP, signal.SIG_IGN)
    os.umask(0o077)
    os.chdir("/")
    os.environ.clear()
    os.environ["PATH"] = "/usr/sbin:/usr/bin:/sbin:/bin"
    settings = json.loads(Path("/etc/management-release.json").read_text())
    runtime, site = (Path(settings[k]).resolve(strict=True) for k in ("runtime", "site"))
    require(runtime != site and not runtime.is_relative_to(site) and not site.is_relative_to(runtime),
            "Runtime and static site must be separate")
    with (runtime / ".release.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        deploy(runtime, site, sys.stdin.buffer)
