"""Provision the pinned ATVRelay identity from its encrypted PKCS#12 backup."""
import argparse
import base64
import getpass
import hashlib
import os
from pathlib import Path
import subprocess

REPO = "github.com/darvilp/ATVRelay"
PIN = Path(__file__).resolve().parents[1] / "signing-cert.sha256"
STORE = "ATVRELAY_KEYSTORE_BASE64"
PASSWORD = "ATVRELAY_KEYSTORE_PASSWORD"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("keystore", type=Path, help="Path to the encrypted ATVRelay.p12")
    parser.add_argument("--password-file", type=Path, help="Read the password from a private file instead of prompting")
    parser.add_argument("--check-only", action="store_true", help="Verify the backup locally without accessing GitHub")
    parser.add_argument("--replace", action="store_true", help="Reprovision existing signing secrets from the verified backup")
    args = parser.parse_args()
    password = (args.password_file.read_text().rstrip("\r\n") if args.password_file
                else getpass.getpass("ATVRelay keystore password: "))
    certificate = subprocess.check_output([
        "keytool", "-exportcert", "-alias", "atvrelay", "-storetype", "PKCS12",
        "-keystore", str(args.keystore), "-storepass:env", "KEYSTORE_PASS"
    ], env={**os.environ, "KEYSTORE_PASS": password})
    if hashlib.sha256(certificate).hexdigest() != PIN.read_text().strip():
        raise SystemExit("Wrong signing certificate. No changes made.")
    print("Verified the pinned ATVRelay certificate.")
    if args.check_only:
        return

    gh = ["gh", "secret"]
    auth = ["--repo", REPO, "--app", "actions"]
    existing = subprocess.check_output(gh + ["list", *auth, "--json", "name", "--jq", ".[].name"], text=True)
    if set(existing.splitlines()) & {STORE, PASSWORD} and not args.replace:
        raise SystemExit("Signing secrets already exist. Use --replace only to restore this same key.")
    store = base64.b64encode(args.keystore.read_bytes())
    for name, value in [(PASSWORD, password.encode()), (STORE, store)]:
        subprocess.run(gh + ["set", name, *auth], input=value, check=True)
    print("Configured GitHub Actions signing for darvilp/ATVRelay. Run Android APKs on main to verify.")


if __name__ == "__main__":
    main()
