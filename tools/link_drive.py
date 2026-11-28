#!/usr/bin/env python3
"""Link Drive Player on an Android 2.3 phone to Google Drive.

Android 2.3 can't show Google's current sign-in page, so this script does the sign-in on
the Mac (in your normal browser) and hands the resulting permission to the phone over adb.

Usage:
    python3 tools/link_drive.py                      # uses ~/Downloads/client_secret_*.json
    python3 tools/link_drive.py --client path/to/client_secret.json

Needs: adb (brew install android-platform-tools), the phone connected by USB with
USB debugging on, and Drive Player installed. Standard library only.
"""
import argparse
import base64
import glob
import hashlib
import http.server
import json
import os
import secrets
import shutil
import subprocess
import sys
import threading
import urllib.parse
import urllib.request
import webbrowser

SCOPES = "openid email https://www.googleapis.com/auth/drive.readonly"
AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"
TOKEN_URL = "https://oauth2.googleapis.com/token"
ACTIVITY = "app.oursblanc.driveplayer/.LinkActivity"


def find_client(path):
    if path:
        return path
    found = sorted(glob.glob(os.path.expanduser("~/Downloads/client_secret_*.json")), key=os.path.getmtime)
    if not found:
        sys.exit("No client_secret_*.json in ~/Downloads. Pass it with --client.")
    return found[-1]


def load_client(path):
    with open(path) as f:
        data = json.load(f)
    c = data.get("installed") or data.get("web")
    if not c:
        sys.exit(f"{path} is not an OAuth client file (expected an 'installed' Desktop client).")
    return c["client_id"], c["client_secret"]


def check_adb(adb):
    if not shutil.which(adb):
        sys.exit("adb not found. Install it with: brew install android-platform-tools")
    out = subprocess.run([adb, "devices"], capture_output=True, text=True).stdout
    devices = [l.split()[0] for l in out.splitlines()[1:] if l.strip().endswith("device")]
    if not devices:
        sys.exit("No phone found. Connect it by USB, turn on USB debugging, and accept the prompt on the phone.")
    pkgs = subprocess.run([adb, "shell", "pm", "list", "packages", "app.oursblanc.driveplayer"],
                          capture_output=True, text=True).stdout
    if "app.oursblanc.driveplayer" not in pkgs:
        sys.exit("Drive Player isn't installed on the phone yet. Install the APK first:\n"
                 "  adb install ours-blanc-drive-player-*.apk")


def sign_in(client_id, client_secret):
    verifier = secrets.token_urlsafe(64)
    challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b"=").decode()
    state = secrets.token_urlsafe(16)
    result = {}

    class Handler(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            q = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query)
            if q.get("state", [""])[0] != state:
                self.send_response(400); self.end_headers(); return
            result["code"] = q.get("code", [None])[0]
            result["error"] = q.get("error", [None])[0]
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.end_headers()
            msg = "Done. You can close this tab and look at your phone." if result["code"] else "Sign-in was cancelled."
            self.wfile.write(f"<html><body style='font:20px -apple-system;margin:60px'>{msg}</body></html>".encode())

        def log_message(self, *a):
            pass

    server = http.server.HTTPServer(("127.0.0.1", 0), Handler)
    redirect = f"http://127.0.0.1:{server.server_port}"
    params = {
        "client_id": client_id, "redirect_uri": redirect, "response_type": "code", "scope": SCOPES,
        "access_type": "offline", "prompt": "consent", "state": state,
        "code_challenge": challenge, "code_challenge_method": "S256",
    }
    url = AUTH_URL + "?" + urllib.parse.urlencode(params)
    print("Opening Google sign-in in your browser…")
    print("If it doesn't open, visit:\n" + url + "\n")
    webbrowser.open(url)
    t = threading.Thread(target=server.handle_request)
    t.start()
    t.join(timeout=600)
    server.server_close()
    if not result.get("code"):
        sys.exit("Sign-in failed or was cancelled: " + str(result.get("error")))

    body = urllib.parse.urlencode({
        "code": result["code"], "client_id": client_id, "client_secret": client_secret,
        "redirect_uri": redirect, "grant_type": "authorization_code", "code_verifier": verifier,
    }).encode()
    with urllib.request.urlopen(urllib.request.Request(TOKEN_URL, data=body)) as r:
        tok = json.load(r)
    if "refresh_token" not in tok:
        sys.exit("Google didn't return a refresh token. Remove the app's access at "
                 "https://myaccount.google.com/permissions and run this again.")
    email = ""
    if "id_token" in tok:
        payload = tok["id_token"].split(".")[1]
        payload += "=" * (-len(payload) % 4)
        email = json.loads(base64.urlsafe_b64decode(payload)).get("email", "")
    return tok["refresh_token"], email


def send_to_phone(adb, client_id, client_secret, refresh, email):
    def q(v):  # single-quote for the phone's shell
        return "'" + v.replace("'", "'\\''") + "'"
    cmd = (f"am start -n {ACTIVITY} --es client_id {q(client_id)} --es client_secret {q(client_secret)} "
           f"--es refresh_token {q(refresh)} --es account {q(email)}")
    out = subprocess.run([adb, "shell", cmd], capture_output=True, text=True)
    if out.returncode != 0 or "Error" in out.stdout:
        sys.exit("Couldn't hand the sign-in to the phone:\n" + out.stdout + out.stderr)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--client", help="OAuth client JSON (Desktop app) from Google Cloud Console")
    ap.add_argument("--adb", default="adb")
    a = ap.parse_args()

    client_id, client_secret = load_client(find_client(a.client))
    check_adb(a.adb)
    refresh, email = sign_in(client_id, client_secret)
    send_to_phone(a.adb, client_id, client_secret, refresh, email)
    print(f"Linked {email or 'your account'} to Drive Player. The phone should now show “Linked”.")


if __name__ == "__main__":
    main()
