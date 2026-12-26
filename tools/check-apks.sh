#!/usr/bin/env bash
# Default to debug outputs. An explicit folder must contain pinned release APKs.
set -euo pipefail
release_dir=""
if (( $# )); then
  release_dir=$(cd "$1" && pwd)
fi
cd "$(dirname "$0")/.."
tools="${ANDROID_HOME:?Set ANDROID_HOME}/build-tools/35.0.0"
for role in phone tv; do
  apk="$role/build/outputs/apk/debug/$role-debug.apk"
  if [[ -n $release_dir ]]; then
    if [[ $role == phone ]]; then apk="$release_dir/ATVRelay-Phone.apk"; else apk="$release_dir/ATVRelay-TV.apk"; fi
  fi
  certs=$("$tools/apksigner" verify --verbose --print-certs "$apk")
  grep -E 'Verified using|certificate SHA-256' <<< "$certs"
  "$tools/zipalign" -c -P 16 4 "$apk"
  info=$("$tools/aapt" dump badging "$apk")
  grep -E '^(package:|sdkVersion:|targetSdkVersion:|launchable-activity:|leanback-launchable-activity:|native-code:)' <<< "$info"
  grep -Fq "package: name='dev.atvrelay.$role'" <<< "$info"
  if [[ -n $release_dir ]]; then
    signer=$(sed -n 's/^Signer #[0-9]* certificate SHA-256 digest: //p' <<< "$certs")
    [[ $signer =~ ^[[:xdigit:]]{64}$ && $signer == "$(<signing-cert.sha256)" ]] || {
      echo "Unexpected signing certificate for $role" >&2
      exit 1
    }
    if grep -q '^application-debuggable' <<< "$info"; then
      echo "Refusing a debuggable $role release" >&2
      exit 1
    fi
  fi
  permissions=$("$tools/aapt" dump permissions "$apk" | sort)
  echo "$permissions"
  grep -Fq "android.permission.INTERNET" <<< "$permissions"
  if grep -Fq "targetSdkVersion:'36'" <<< "$info" &&
     grep -Fq "android.permission.ACCESS_LOCAL_NETWORK" <<< "$permissions"; then
    echo "$role should inherit LAN access from INTERNET while targeting API 36" >&2
    exit 1
  fi
done
python3 - "$release_dir" <<'PY'
import sys
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile
from hashlib import sha256
for role, label in [('tv','TV'),('phone','Phone')]:
    path=(Path(sys.argv[1])/f'ATVRelay-{label}.apk' if sys.argv[1]
          else Path(f'{role}/build/outputs/apk/debug/{role}-debug.apk'))
    print(path,sha256(path.read_bytes()).hexdigest())
    with ZipFile(path) as f:
        assert f.testzip() is None
        names=f.namelist()
        dex=[n for n in names if n.startswith('classes') and n.endswith('.dex')]
        assert any(('Ldev/atvrelay/'+role+'/MainActivity;').encode() in f.read(n) for n in dex)
        assert not any(n.lower().endswith(('.jks','.keystore','.pem','.p12','.pk8','.pfx','.key')) for n in names)
        notices=Path('protocol/src/main/assets/licenses')
        for required in ['SOURCES.md', 'GPL-3.0.txt', 'libmpv-android.txt', 'tv.tsv', 'phone.tsv']:
            assert f.read('assets/licenses/'+required)==(notices/required).read_bytes()
        engines=[n for n in names if n.endswith('/libmpv.so')]
        if role=='tv':
            for asset in ['index.html','style.css','app.js']:
                assert f.read('assets/'+asset)==Path('tv/src/main/assets/'+asset).read_bytes()
            assert {n.split('/')[1] for n in engines}=={'arm64-v8a','armeabi-v7a','x86','x86_64'},engines
            for n in engines:
                assert f.getinfo(n).compress_type == ZIP_DEFLATED, f'Uncompressed player library: {n}'
            assert any(b'Ldev/atvrelay/tv/InstallResult;' in f.read(n) for n in dex)
        else:
            assert not engines
            assert any(b'Ldev/atvrelay/phone/RelayService;' in f.read(n) for n in dex)
        print('ZIP, classes, role and bundled asset checks passed')
PY
