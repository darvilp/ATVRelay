#!/usr/bin/env bash
# Inspect the exact private APKs without a device. Run after assembleDebug.
set -euo pipefail
cd "$(dirname "$0")/.."
tools="${ANDROID_HOME:?Set ANDROID_HOME}/build-tools/35.0.0"
for role in phone tv; do
  apk="$role/build/outputs/apk/debug/$role-debug.apk"
  "$tools/apksigner" verify --verbose --print-certs "$apk" | grep -E 'Verified using|certificate SHA-256'
  "$tools/zipalign" -c -P 16 4 "$apk"
  "$tools/aapt" dump badging "$apk" | grep -E '^(package:|sdkVersion:|targetSdkVersion:|launchable-activity:|leanback-launchable-activity:|native-code:)'
  "$tools/aapt" dump permissions "$apk" | sort
done
python3 - <<'PY'
from pathlib import Path
from zipfile import ZipFile
from hashlib import sha256
for role in ('tv','phone'):
    path=Path(f'{role}/build/outputs/apk/debug/{role}-debug.apk')
    print(path,sha256(path.read_bytes()).hexdigest())
    with ZipFile(path) as f:
        assert f.testzip() is None
        names=f.namelist()
        dex=[n for n in names if n.startswith('classes') and n.endswith('.dex')]
        assert any(('Ldev/atvrelay/'+role+'/MainActivity;').encode() in f.read(n) for n in dex)
        assert not any(n.endswith(('.jks','.keystore','.pem')) for n in names)
        engines=[n for n in names if n.endswith('/libmpv.so')]
        if role=='tv':
            for asset in ['index.html','style.css','app.js']:
                assert f.read('assets/'+asset)==Path('tv/src/main/assets/'+asset).read_bytes()
            assert {n.split('/')[1] for n in engines}=={'arm64-v8a','armeabi-v7a','x86','x86_64'},engines
            assert any(b'Ldev/atvrelay/tv/InstallResult;' in f.read(n) for n in dex)
        else:
            assert not engines
            assert any(b'Ldev/atvrelay/phone/RelayService;' in f.read(n) for n in dex)
        print('ZIP, classes, role and bundled asset checks passed')
PY
