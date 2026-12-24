"""Publish the built Android APK to the update server.

Two channels (draft by default — the official channel must NOT receive
work-in-progress builds; publish there only on the user's explicit go-ahead):

  official  /var/www/BACKUP/HondaDiagnosticTool/        -> /android/
            auto-update manifest + download page; archives the previous
            official APK in versions/.
  draft     /var/www/BACKUP/HondaDiagnosticTool/draft/  -> /android/draft/
            test builds; never touches the official link/manifest/page.

Public URLs (nginx `location /android/`):
  http://88.156.223.110/android/            (official)
  http://88.156.223.110/android/draft/      (draft / test builds)
  http://88.156.223.110/android/manifest.json  (official updates)

Usage (from C:\\HVFR, after building the APK):
  .venv\\Scripts\\python.exe tools\\publish_android.py --apk <path>            (draft)
  .venv\\Scripts\\python.exe tools\\publish_android.py --channel official --apk <path>   (only when approved)
  .venv\\Scripts\\python.exe tools\\publish_android.py --apk <path> --notes "..." --notes-en "..."

The APK itself carries its update channel (BuildConfig.UPDATE_CHANNEL): draft
builds (gradle default) check /android/draft/manifest.json first and then
/android/manifest.json; official builds (gradle -PupdateChannel=official)
check only /android/manifest.json. The script refuses to publish an APK whose
channel does not match --channel.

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
import subprocess
import sys
import time
import zipfile
from datetime import datetime, timezone
from pathlib import Path

import paramiko

ROOT = Path(__file__).resolve().parent.parent
REMOTE_ROOT = "/var/www/BACKUP/HondaDiagnosticTool"
REMOTE_DRAFT = "draft"
REMOTE_APK = "HondaDiagnosticTool.apk"
HTTP_BASE = "http://88.156.223.110/android"
DEFAULT_HOST = os.environ.get("HVFR_SSH_HOST", "88.156.223.110")
DEFAULT_USER = os.environ.get("HVFR_SSH_USER", "polcraft")
DEFAULT_KEY = os.environ.get("HVFR_SSH_KEY", os.path.expanduser("~/.ssh/hvfr_update_ed25519"))
# ~/.android/debug.keystore used by every published build (0.9.36-0.9.72); a different
# debug key produces "package conflicts with an existing package" on update.
EXPECTED_SIGNER = "949d8fc0a85f456873bd2648682924b46631d56deb048563fd4d3249b46228bb"


def read_gradle() -> tuple[str, int]:
    g = ROOT / "android" / "app" / "build.gradle.kts"
    text = g.read_text(encoding="utf-8")
    vm = re.search(r'versionName\s*=\s*"([^"]+)"', text)
    vc = re.search(r"versionCode\s*=\s*(\d+)", text)
    if not vm or not vc:
        raise SystemExit(f"cannot read versionName/versionCode from {g}")
    return vm.group(1), int(vc.group(1))


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for chunk in iter(lambda: fh.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def apk_update_channel(apk: Path) -> str | None:
    """Read the HVFR update-channel marker baked into BuildConfig (search dex strings)."""
    markers = {
        b"HVFR-UPDATE-CHANNEL:draft": "draft",
        b"HVFR-UPDATE-CHANNEL:official": "official",
    }
    found: set[str] = set()
    try:
        with zipfile.ZipFile(apk) as z:
            for name in z.namelist():
                if name.startswith("classes") and name.endswith(".dex"):
                    data = z.read(name)
                    for marker, channel in markers.items():
                        if marker in data:
                            found.add(channel)
    except (OSError, zipfile.BadZipFile):
        return None
    return found.pop() if len(found) == 1 else None


def verify_apk_signer(apk: Path, expected: str) -> tuple[bool | None, str]:
    """Check the APK certificate with apksigner (prevents signing-key drift)."""
    sdk = Path(os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or r"C:\androidenv\sdk")
    exe = None
    bt = sdk / "build-tools"
    if bt.is_dir():
        cands = sorted(list(bt.glob("*/apksigner.bat")) + list(bt.glob("*/apksigner")), reverse=True)
        exe = next((p for p in cands if p.is_file()), None)
    if exe is None:
        return None, f"apksigner not found under {bt}"
    env = os.environ.copy()
    if not env.get("JAVA_HOME"):
        jdk = Path(r"C:\androidenv\jdk17")
        if jdk.is_dir():
            env["JAVA_HOME"] = str(jdk)
    try:
        res = subprocess.run(
            [str(exe), "verify", "--print-certs", str(apk)],
            capture_output=True, text=True, timeout=120, env=env,
        )
    except Exception as exc:  # noqa: BLE001
        return None, f"apksigner failed: {exc}"
    text = (res.stdout or "") + (res.stderr or "")
    m = re.search(r"Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F]{64})", text)
    if not m:
        return False, "cannot parse apksigner output: " + " ".join(text.split())[:200]
    digest = m.group(1).lower()
    return digest == expected.lower(), digest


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


def build_index(version: str, code: int, date: str, size: int, sha: str, notes_pl: str, notes_en: str,
                draft: bool = False) -> str:
    esc = html.escape
    mb = size / 1048576
    pl_html = esc(notes_pl).replace("\n", "<br>")
    en_html = esc(notes_en).replace("\n", "<br>")
    draft_title = "wersja robocza / test build - " if draft else ""
    draft_banner = (
        '\n  <div class="card" style="border-color:#9a6700;background:#2b2100">'
        '<b>WERSJA TESTOWA (robocza)</b> &mdash; to nie jest oficjalne wydanie. '
        'Oficjalna wersja: <a href="../">/android/</a>.</div>'
    ) if draft else ""
    return f"""<!DOCTYPE html>
<html lang="pl">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Honda Diagnostic Tool Android v{esc(version)} {draft_title}- pobierz</title>
<style>
  :root {{ color-scheme: dark; }}
  body {{ margin: 0; font-family: Segoe UI, Roboto, Arial, sans-serif;
         background: #10151c; color: #e6edf3; line-height: 1.55; }}
  main {{ max-width: 760px; margin: 0 auto; padding: 36px 18px 60px; }}
  h1 {{ font-size: 1.9rem; margin: 0 0 4px; }}
  .ver {{ color: #58a6ff; font-weight: 600; }}
  .card {{ background: #161d27; border: 1px solid #2a3442; border-radius: 12px;
           padding: 20px 22px; margin: 18px 0; }}
  .btn {{ display: inline-block; background: #1f6feb; color: #fff; text-decoration: none;
          padding: 14px 26px; border-radius: 9px; font-weight: 700; font-size: 1.08rem; }}
  .btn:hover {{ background: #388bfd; }}
  code {{ background: #0b0f14; padding: 2px 6px; border-radius: 4px; font-size: .86em;
          word-break: break-all; }}
  .muted {{ color: #8b949e; font-size: .9rem; }}
  h2 {{ font-size: 1.02rem; color: #8b949e; text-transform: uppercase;
        letter-spacing: .06em; margin: 0 0 10px; }}
  a {{ color: #58a6ff; }}
</style>
</head>
<body>
<main>
  <h1>Honda Diagnostic Tool <span style="font-size:.6em;opacity:.8">Android</span></h1>
  <div class="ver">wersja {esc(version)} (versionCode {code}) &middot; {esc(date)} &middot; {mb:.1f} MB</div>{draft_banner}

  <div class="card">
    <a class="btn" href="{REMOTE_APK}">&#11015; Pobierz HondaDiagnosticTool.apk</a>
    <p class="muted">Android 7.0+ &middot; KKL FTDI przez USB-OTG albo wbudowany SYMULATOR (bez kabla i ECU) &middot; GPL-3.0-or-later</p>
  </div>

  <div class="card">
    <h2>Automatyczna aktualizacja / Automatic updates</h2>
    <p>Aplikacja sprawdza ten manifest przy starcie (oraz przyciskiem
       <b>Sprawdź aktualizacje</b> w zakładce Połączenie). Gdy jest nowsza wersja:
       pobiera APK, weryfikuje SHA-256 i uruchamia systemowy instalator
       (Android poprosi o zgodę na instalację nieznanej aplikacji).</p>
    <p class="muted">Manifest: <a href="manifest.json">manifest.json</a></p>
  </div>

  <div class="card">
    <h2>Co nowego (PL)</h2>
    <p>{pl_html}</p>
    <h2 style="margin-top:16px">What's new (EN)</h2>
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
    ap = argparse.ArgumentParser(description="Publish Honda Diagnostic Tool Android APK")
    ap.add_argument("--apk", default=str(ROOT / "android" / "app" / "build" / "outputs" / "apk" / "debug" / "app-debug.apk"))
    ap.add_argument("--channel", choices=("draft", "official"), default="draft",
                    help="draft (default): publish to /android/draft/ only (work-in-progress test builds, "
                         "never touches the official link/manifest); official: publish to /android/ "
                         "(only on the user's explicit go-ahead)")
    ap.add_argument("--notes", default="", help="Polish release notes")
    ap.add_argument("--notes-en", default="", help="English release notes")
    ap.add_argument("--notes-file", default=str(ROOT / "RELEASE-NOTES-android.txt"))
    ap.add_argument("--host", default=DEFAULT_HOST)
    ap.add_argument("--user", default=DEFAULT_USER)
    ap.add_argument("--key", default=DEFAULT_KEY)
    ap.add_argument("--http-base", default=HTTP_BASE)
    ap.add_argument("--expected-signer", default=EXPECTED_SIGNER,
                    help="Pinned APK signer certificate SHA-256 (default: project debug.keystore)")
    ap.add_argument("--skip-signer-check", action="store_true",
                    help="Do not abort when the APK signer does not match --expected-signer")
    args = ap.parse_args(argv)

    apk = Path(args.apk)
    if not apk.is_file():
        print(f"ERROR: APK not found: {apk}")
        return 2
    version, version_code = read_gradle()
    notes_pl = args.notes
    if not notes_pl:
        nf = Path(args.notes_file)
        notes_pl = nf.read_text(encoding="utf-8").strip() if nf.is_file() else ""
    if not notes_pl:
        notes_pl = f"Aktualizacja Androida do wersji {version}."
    notes_en = args.notes_en or notes_pl

    size = apk.stat().st_size
    sha = sha256_file(apk)
    date = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    draft = args.channel == "draft"
    remote_dir = f"{REMOTE_ROOT}/{REMOTE_DRAFT}" if draft else REMOTE_ROOT
    print(f"Publishing Android v{version} ({version_code}) [{args.channel}]: {apk} ({size / 1048576:.1f} MB)")
    print(f"SHA-256: {sha}")

    signer_ok, signer = verify_apk_signer(apk, args.expected_signer)
    if signer_ok is None:
        print(f"WARNING: signer check unavailable: {signer}")
        if not args.skip_signer_check:
            print("ERROR: refusing to publish without signer verification (use --skip-signer-check to override)")
            return 5
    elif not signer_ok:
        print(f"ERROR: APK signer {signer} != expected {args.expected_signer}")
        print("       (wrong debug.keystore -> 'package conflicts with an existing package' on update)")
        if not args.skip_signer_check:
            return 5
        print("WARNING: signer mismatch ignored (--skip-signer-check)")
    else:
        print(f"Signer: {signer} (matches pinned certificate)")

    apk_channel = apk_update_channel(apk)
    if apk_channel != args.channel:
        print(f"ERROR: APK update channel is '{apk_channel or 'unknown'}', but publishing to '{args.channel}'.")
        print("       draft build:    gradle -p android test assembleDebug")
        print("       official build: gradle -p android -PupdateChannel=official test assembleDebug")
        print("       (test builds must check /android/draft/manifest.json; official only /android/manifest.json)")
        return 6
    print(f"Update channel in APK: {apk_channel} (matches publish channel)")

    client = connect(args.host, args.user, args.key)
    try:
        sftp = client.open_sftp()
        if not sftp_exists(sftp, REMOTE_ROOT):
            sftp.mkdir(REMOTE_ROOT)
        if draft:
            if not sftp_exists(sftp, remote_dir):
                sftp.mkdir(remote_dir)
        elif not sftp_exists(sftp, f"{REMOTE_ROOT}/versions"):
            sftp.mkdir(f"{REMOTE_ROOT}/versions")

        old_apk = f"{remote_dir}/{REMOTE_APK}"
        if not draft:
            # archive the previous official build (draft publishes never touch official files)
            old_manifest = f"{REMOTE_ROOT}/manifest.json"
            old_version = ""
            if sftp_exists(sftp, old_manifest):
                try:
                    with sftp.open(old_manifest, "rb") as fh:
                        old_version = str(json.loads(fh.read().decode("utf-8")).get("version", ""))
                except (ValueError, OSError):
                    old_version = ""
            if old_version and sftp_exists(sftp, old_apk) and old_version != version:
                arc = f"{REMOTE_ROOT}/versions/HondaDiagnosticTool-v{old_version}.apk"
                cmd = f"cp -f -- {shlex.quote(old_apk)} {shlex.quote(arc)} && chmod 644 {shlex.quote(arc)}"
                _, stdout, stderr = client.exec_command(cmd, timeout=120)
                code = stdout.channel.recv_exit_status()
                print(f"Archive previous v{old_version}: {'ok' if code == 0 else stderr.read().decode(errors='replace')}")

        tmp_remote = f"{remote_dir}/{REMOTE_APK}.uploading"
        last = [-1]

        def cb(done: int, total: int) -> None:
            pct = int(done * 100 / total) if total else 0
            if pct // 20 != last[0]:
                last[0] = pct // 20
                print(f"  uploading APK... {pct}%", flush=True)

        sftp.put(str(apk), tmp_remote, callback=cb, confirm=True)
        sftp.chmod(tmp_remote, 0o644)
        try:
            sftp.posix_rename(tmp_remote, old_apk)
        except OSError:
            if sftp_exists(sftp, old_apk):
                sftp.remove(old_apk)
            sftp.rename(tmp_remote, old_apk)

        manifest = {
            "app": "Honda Diagnostic Tool (Android)",
            "version": version,
            "versionCode": version_code,
            "file": REMOTE_APK,
            "sha256": sha,
            "size": size,
            "date": date,
            "notes_pl": notes_pl,
            "notes_en": notes_en,
        }
        if draft:
            manifest["channel"] = "draft"
        upload_bytes(sftp, (json.dumps(manifest, ensure_ascii=False, indent=2) + "\n").encode("utf-8"),
                     f"{remote_dir}/manifest.json")
        upload_bytes(sftp, build_index(version, version_code, date, size, sha, notes_pl, notes_en, draft=draft).encode("utf-8"),
                     f"{remote_dir}/index.html")
        sftp.close()
    finally:
        client.close()

    from urllib.request import Request, urlopen

    base = args.http_base.rstrip("/")
    if draft:
        base = base + "/" + REMOTE_DRAFT
    try:
        with urlopen(Request(base + "/manifest.json?t=" + str(int(time.time())),
                             headers={"Cache-Control": "no-cache"}), timeout=15) as r:
            remote = json.loads(r.read().decode("utf-8"))
        with urlopen(Request(base + "/" + REMOTE_APK, method="HEAD"), timeout=15) as r:
            remote_size = int(r.headers.get("Content-Length") or 0)
    except Exception as exc:
        print(f"ERROR: HTTP verification failed: {exc}")
        return 3
    ok = (remote.get("version") == version and remote.get("versionCode") == version_code
          and remote.get("sha256") == sha)
    print(f"HTTP check: manifest v{remote.get('version')} ({remote.get('versionCode')}) "
          f"sha {'OK' if remote.get('sha256') == sha else 'MISMATCH'}, "
          f"APK {remote_size / 1048576:.1f} MB {'OK' if remote_size == size else 'SIZE MISMATCH'}")
    if not ok or remote_size != size:
        return 4
    print(f"Published [{args.channel}]: {base}/  (page)  |  {base}/manifest.json  (updates)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
