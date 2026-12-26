#!/usr/bin/env bash
# Accept files, never secret values, on the command line.
set -euo pipefail
umask 077
if (( $# != 3 )); then
  echo "Usage: $0 KEYSTORE.p12 PASSWORD_FILE NEW_OUTPUT_DIRECTORY" >&2
  exit 2
fi
keystore=$(realpath "$1")
password=$(realpath "$2")
output=$(realpath -m "$3")
[[ ! -e $output ]] || { echo 'Choose an unused output directory.' >&2; exit 1; }
cd "$(dirname "$0")/.."
tools="${ANDROID_HOME:?Set ANDROID_HOME}/build-tools/35.0.0"
stage=$(mktemp -d)
trap 'rm -rf -- "$stage"' EXIT
keytool -exportcert -alias atvrelay -storetype PKCS12 -keystore "$keystore" \
  -storepass:file "$password" -file "$stage/signer.der"
echo "$(<signing-cert.sha256)  $stage/signer.der" | sha256sum --check --status || {
  echo 'The keystore does not match the pinned ATVRelay certificate.' >&2
  exit 1
}
mkdir "$stage/signed"
for role in phone tv; do
  if [[ $role == phone ]]; then label=Phone; else label=TV; fi
  input="$role/build/outputs/apk/release/$role-release-unsigned.apk"
  apk="$stage/signed/ATVRelay-$label.apk"
  "$tools/zipalign" -P 16 4 "$input" "$stage/$label-aligned.apk"
  "$tools/apksigner" sign --ks "$keystore" --ks-type PKCS12 --ks-key-alias atvrelay \
    --ks-pass "file:$password" --v4-signing-enabled false --out "$apk" "$stage/$label-aligned.apk"
done
tools/check-apks.sh "$stage/signed"
(
  cd "$stage/signed"
  sha256sum ATVRelay-TV.apk ATVRelay-Phone.apk | tee SHA256SUMS.txt
)
mv -T "$stage/signed" "$output"
