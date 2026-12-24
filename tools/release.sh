#!/bin/bash
# Puts what a release needs into a folder: both APKs, and update.json, which the launcher reads to see what is new.
#   tools/release.sh <folder> <file with the news>
# Run it after `./gradlew assembleRelease`. GitHub does so for each tag, see .github/workflows/build.yml.
set -euo pipefail
cd "$(dirname "$0")/.."
out=$1 news=$2
# The certificate of the installed apps. Android refuses an update that has another one, and so does this.
OURS=6f113a290c30524864844979dac9be690faa78d05a9d9c03b16f7cbb36afc7a7
sdk=${ANDROID_HOME:-$(sed -n 's/^sdk.dir=//p' local.properties)}
mkdir -p "$out"
cp app/build/outputs/apk/release/app-release.apk "$out/NookLauncher.apk"
cp bar/build/outputs/apk/release/bar-release.apk "$out/NookBar.apk"
for apk in "$out"/NookLauncher.apk "$out"/NookBar.apk; do
    certificates=$("$sdk/build-tools/36.0.0/apksigner" verify --min-sdk-version 19 --print-certs "$apk")
    grep -qi "SHA-256 digest: $OURS" <<< "$certificates" || { echo "$apk isn't signed with our key"; exit 1; }
done
python3 - "$out" "$news" <<'P'
import hashlib, json, pathlib, sys
out, news = map(pathlib.Path, sys.argv[1:])

def build(module, file):
    about = json.loads(pathlib.Path(f"{module}/build/outputs/apk/release/output-metadata.json").read_text())["elements"][0]
    data = (out / file).read_bytes()
    return {"code": about["versionCode"], "name": about["versionName"], "file": file, "size": len(data), "sha256": hashlib.sha256(data).hexdigest()}

release = {"launcher": build("app", "NookLauncher.apk"), "bar": build("bar", "NookBar.apk"), "news": news.read_text().strip()}
(out / "update.json").write_text(json.dumps(release, indent=2, ensure_ascii=False) + "\n")
print(release["launcher"]["name"])
P
