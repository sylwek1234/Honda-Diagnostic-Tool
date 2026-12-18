"""Publish the built EXE to the update server (nginx on the static-IP host).

Usage (from the repo root, inside the project venv)::

    python tools/publish_update.py
    python tools/publish_update.py --notes "Nowe funkcje..." --notes-en "New features..."
    python tools/publish_update.py --notes-file RELEASE-NOTES.txt --exe dist/HondaDiagnosticTool.exe

The script uploads over SFTP (key ~/.ssh/hvfr_update_ed25519, no password):
  /var/www/honda-diagnostic/HondaDiagnosticTool.exe   (latest)
  /var/www/honda-diagnostic/manifest.json             (update manifest)
  /var/www/honda-diagnostic/index.html                (download page)
  /var/www/honda-diagnostic/versions/<old>.exe        (archive)

After uploading it verifies http://88.156.223.110/manifest.json and the EXE
size over HTTP.

SPDX-License-Identifier: GPL-3.0-or-later
"""

from __future__ import annotations

import argparse
import hashlib
import html
import json
import os
import re
import shlex
import sys
import time
from datetime import datetime, timezone
from pathlib import Path

import paramiko

ROOT = Path(__file__).resolve().parent.parent
REMOTE_ROOT = "/var/www/honda-diagnostic"
REMOTE_EXE = "HondaDiagnosticTool.exe"
HTTP_BASE = "http://88.156.223.110"
DEFAULT_HOST = os.environ.get("HVFR_SSH_HOST", "88.156.223.110")
DEFAULT_USER = os.environ.get("HVFR_SSH_USER", "polcraft")
DEFAULT_KEY = os.environ.get("HVFR_SSH_KEY", os.path.expanduser("~/.ssh/hvfr_update_ed25519"))


def read_version() -> str:
    init = ROOT / "src" / "honda_vfr800f_diagnostic" / "__init__.py"
    m = re.search(r'__version__\s*=\s*"([^"]+)"', init.read_text(encoding="utf-8"))
    if not m:
        raise SystemExit(f"cannot read __version__ from {init}")
    return m.group(1)


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def connect(host: str, user: str, key: str) -> paramiko.SSHClient:
    c = paramiko.SSHClient()
    c.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    kwargs = {"username": user, "timeout": 20}
    if key and Path(key).is_file():
        kwargs["key_filename"] = str(Path(key).expanduser())
    elif os.environ.get("HVFR_SSH_PASS"):
        kwargs["password"] = os.environ["HVFR_SSH_PASS"]
    else:
        raise SystemExit(f"no SSH key at {key} and HVFR_SSH_PASS not set")
    c.connect(host, **kwargs)
    return c


def sftp_exists(sftp: paramiko.SFTPClient, path: str) -> bool:
    try:
        sftp.stat(path)
        return True
    except OSError:
        return False


def upload_bytes(sftp: paramiko.SFTPClient, data: bytes, remote: str) -> None:
    tmp = remote + ".tmp"
    with sftp.open(tmp, "wb") as fh:
        fh.write(data)
    sftp.chmod(tmp, 0o644)
    try:
        sftp.posix_rename(tmp, remote)
    except OSError:
        if sftp_exists(sftp, remote):
            sftp.remove(remote)
        sftp.rename(tmp, remote)


def build_index(version: str, date: str, size: int, sha: str, notes_pl: str, notes_en: str) -> str:
    esc = html.escape
    mb = size / 1048576
    pl_html = esc(notes_pl).replace("\n", "<br>")
    en_html = esc(notes_en).replace("\n", "<br>")
    return f"""<!DOCTYPE html>
<html lang="pl">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Honda Diagnostic Tool v{esc(version)} - pobierz</title>
<style>
  :root {{ color-scheme: dark; }}
  body {{ margin: 0; font-family: Segoe UI, Roboto, Arial, sans-serif;
         background: #10151c; color: #e6edf3; line-height: 1.55; }}
  main {{ max-width: 760px; margin: 0 auto; padding: 40px 20px 60px; }}
  h1 {{ font-size: 2rem; margin: 0 0 4px; }}
  .ver {{ color: #58a6ff; font-weight: 600; }}
  .card {{ background: #161d27; border: 1px solid #2a3442; border-radius: 12px;
           padding: 22px 24px; margin: 20px 0; }}
  .btn {{ display: inline-block; background: #1f6feb; color: #fff; text-decoration: none;
          padding: 14px 26px; border-radius: 9px; font-weight: 700; font-size: 1.1rem; }}
  .btn:hover {{ background: #388bfd; }}
  code {{ background: #0b0f14; padding: 2px 6px; border-radius: 4px; font-size: .86em;
          word-break: break-all; }}
  .muted {{ color: #8b949e; font-size: .9rem; }}
  h2 {{ font-size: 1.05rem; color: #8b949e; text-transform: uppercase;
        letter-spacing: .06em; margin: 0 0 10px; }}
  a {{ color: #58a6ff; }}
</style>
</head>
<body>
<main>
  <h1>Honda Diagnostic Tool</h1>
  <div class="ver">wersja {esc(version)} &middot; {esc(date)} &middot; {mb:.1f} MB</div>

  <div class="card">
    <a class="btn" href="{REMOTE_EXE}">&#11015; Pobierz HondaDiagnosticTool.exe</a>
    <p class="muted">Windows 10/11 x64 &middot; nie wymaga Pythona &middot; GPL-3.0-or-later</p>
  </div>

  <div class="card">
    <h2>Automatyczna aktualizacja / Automatic updates</h2>
    <p>Aplikacja (wersja EXE) sama sprawdza ten serwer przy starcie i po wybraniu
       <b>Aktualizacje &rarr; Sprawdź aktualizacje</b>. Gdy pojawi się nowa wersja,
       pokaże okno z opisem zmian, pobierze plik, zweryfikuje SHA-256, podmieni EXE
       i uruchomi się ponownie.</p>
    <p>The EXE checks this server on startup and can update itself: it verifies SHA-256,
       swaps the EXE and restarts.</p>
    <p class="muted">Manifest: <a href="manifest.json">manifest.json</a></p>
  </div>

  <div class="card">
    <h2>Co nowego (PL)</h2>
    <p>{pl_html}</p>
    <h2 style="margin-top:18px">What's new (EN)</h2>
    <p>{en_html}</p>
  </div>

  <div class="card">
    <h2>Suma kontrolna SHA-256</h2>
    <code>{esc(sha)}</code>
  </div>
</main>
</body>
</html>
"""


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="Publish Honda Diagnostic Tool to the update server")
    ap.add_argument("--exe", default=str(ROOT / "dist" / "HondaDiagnosticTool.exe"))
    ap.add_argument("--version", default="", help="default: read from src/.../__init__.py")
    ap.add_argument("--notes", default="", help="Polish release notes (PL)")
    ap.add_argument("--notes-en", default="", help="English release notes (EN)")
    ap.add_argument("--notes-file", default=str(ROOT / "RELEASE-NOTES.txt"),
                    help="fallback Polish notes file")
    ap.add_argument("--host", default=DEFAULT_HOST)
    ap.add_argument("--user", default=DEFAULT_USER)
    ap.add_argument("--key", default=DEFAULT_KEY)
    ap.add_argument("--http-base", default=HTTP_BASE)
    args = ap.parse_args(argv)

    exe = Path(args.exe)
    if not exe.is_file():
        print(f"ERROR: EXE not found: {exe}")
        return 2
    version = args.version or read_version()
    notes_pl = args.notes
    if not notes_pl:
        nf = Path(args.notes_file)
        notes_pl = nf.read_text(encoding="utf-8").strip() if nf.is_file() else ""
    if not notes_pl:
        notes_pl = f"Aktualizacja do wersji {version}."
    notes_en = args.notes_en or notes_pl

    size = exe.stat().st_size
    sha = sha256_file(exe)
    date = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    print(f"Publishing v{version}: {exe} ({size / 1048576:.1f} MB)")
    print(f"SHA-256: {sha}")

    client = connect(args.host, args.user, args.key)
    try:
        sftp = client.open_sftp()
        if not sftp_exists(sftp, REMOTE_ROOT):
            sftp.mkdir(REMOTE_ROOT)
        if not sftp_exists(sftp, f"{REMOTE_ROOT}/versions"):
            sftp.mkdir(f"{REMOTE_ROOT}/versions")

        # archive the previous version before overwriting
        old_manifest = f"{REMOTE_ROOT}/manifest.json"
        old_version = ""
        if sftp_exists(sftp, old_manifest):
            try:
                with sftp.open(old_manifest, "rb") as fh:
                    old_version = str(json.loads(fh.read().decode("utf-8")).get("version", ""))
            except (ValueError, OSError):
                old_version = ""
        old_exe = f"{REMOTE_ROOT}/{REMOTE_EXE}"
        if old_version and sftp_exists(sftp, old_exe) and old_version != version:
            arc = f"{REMOTE_ROOT}/versions/HondaDiagnosticTool-v{old_version}.exe"
            cmd = f"cp -f -- {shlex.quote(old_exe)} {shlex.quote(arc)} && chmod 644 {shlex.quote(arc)}"
            _, stdout, stderr = client.exec_command(cmd, timeout=120)
            code = stdout.channel.recv_exit_status()
            print(f"Archive previous v{old_version}: {'ok' if code == 0 else stderr.read().decode(errors='replace')}")

        # upload EXE (to a temp name, then atomic rename)
        tmp_remote = f"{REMOTE_ROOT}/{REMOTE_EXE}.uploading"
        last = [-1]

        def cb(done: int, total: int) -> None:
            pct = int(done * 100 / total) if total else 0
            if pct // 10 != last[0]:
                last[0] = pct // 10
                print(f"  uploading EXE... {pct}%", flush=True)

        sftp.put(str(exe), tmp_remote, callback=cb, confirm=True)
        sftp.chmod(tmp_remote, 0o644)
        try:
            sftp.posix_rename(tmp_remote, old_exe)
        except OSError:
            if sftp_exists(sftp, old_exe):
                sftp.remove(old_exe)
            sftp.rename(tmp_remote, old_exe)

        manifest = {
            "app": "Honda Diagnostic Tool",
            "version": version,
            "file": REMOTE_EXE,
            "sha256": sha,
            "size": size,
            "date": date,
            "notes_pl": notes_pl,
            "notes_en": notes_en,
        }
        upload_bytes(sftp, (json.dumps(manifest, ensure_ascii=False, indent=2) + "\n").encode("utf-8"),
                     f"{REMOTE_ROOT}/manifest.json")
        upload_bytes(sftp, build_index(version, date, size, sha, notes_pl, notes_en).encode("utf-8"),
                     f"{REMOTE_ROOT}/index.html")
        sftp.close()
    finally:
        client.close()

    # verify over HTTP exactly as the app will see it
    from urllib.request import Request, urlopen

    base = args.http_base.rstrip("/")
    try:
        with urlopen(Request(base + "/manifest.json?t=" + str(int(time.time())),
                             headers={"Cache-Control": "no-cache"}), timeout=15) as r:
            remote = json.loads(r.read().decode("utf-8"))
        head = Request(base + "/" + REMOTE_EXE, method="HEAD")
        with urlopen(head, timeout=15) as r:
            remote_size = int(r.headers.get("Content-Length") or 0)
    except Exception as exc:
        print(f"ERROR: HTTP verification failed: {exc}")
        return 3
    ok = remote.get("version") == version and remote.get("sha256") == sha
    print(f"HTTP check: manifest v{remote.get('version')} sha {'OK' if remote.get('sha256') == sha else 'MISMATCH'}, "
          f"EXE {remote_size / 1048576:.1f} MB {'OK' if remote_size == size else 'SIZE MISMATCH'}")
    if not ok or remote_size != size:
        return 4
    print(f"Published: {base}/  (page)  |  {base}/manifest.json  (updates)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
