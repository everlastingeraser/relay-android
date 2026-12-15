#!/usr/bin/env bash
# relay-agent's JVM tests on the Mojo offload host (keeps Gradle off the Mac mini while other builds run).
#
#   Tools/relay-agent-test-mojo.sh                      # the whole suite
#   Tools/relay-agent-test-mojo.sh --tests '*BrowserV2*' # extra arguments go to `gradlew test`
#
# mojo-run ships a Git root, and the Android tree is far too big to send for one module, so relay-agent (tracked and
# untracked files, no build outputs) is copied into a throwaway Git repository first. Mojo has no JDK of its own: the
# job keeps a Temurin 17 in ~/.cache/relay-jdk17 and Gradle's cache in ~/.gradle on the worker (downloaded once).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
stage="$(mktemp -d "${TMPDIR:-/tmp}/relay-agent-jvm.XXXX")"
trap 'rm -rf "$stage"' EXIT
# The module, and relay-agent-android's assets (tests read the page scripts at ../relay-agent-android/…).
mkdir -p "$stage/relay-agent" "$stage/relay-agent-android/src/main"
rsync -a --exclude build --exclude .gradle "$ROOT/relay-agent/" "$stage/relay-agent/"
rsync -a "$ROOT/relay-agent-android/src/main/assets" "$stage/relay-agent-android/src/main/"
cat > "$stage/mojo-test.sh" <<'EOF'
#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/relay-agent"
jdk="$HOME/.cache/relay-jdk17"
if [[ ! -x "$jdk/Contents/Home/bin/java" ]]; then
  mkdir -p "$HOME/.cache"
  tmp="$(mktemp -d)"
  curl -fsSL -o "$tmp/jdk.tar.gz" "https://api.adoptium.net/v3/binary/latest/17/ga/mac/aarch64/jdk/hotspot/normal/eclipse"
  tar -xzf "$tmp/jdk.tar.gz" -C "$tmp"
  rm -rf "$jdk"
  mv "$tmp"/jdk-17*/ "$jdk"
  rm -rf "$tmp"
fi
export JAVA_HOME="$jdk/Contents/Home"
export PATH="$JAVA_HOME/bin:$PATH"
java -version 2>&1 | head -1
mkdir -p out
set +e
./gradlew --no-daemon --console=plain -q -Prelay.buildRoot="$PWD/out" test "$@"
rc=$?
set -e
python3 - out/relay-agent-jvm/test-results/test <<'PY'
import glob, sys, xml.etree.ElementTree as E
t = f = s = 0
for p in sorted(glob.glob(sys.argv[1] + "/*.xml")):
    r = E.parse(p).getroot()
    n = int(r.get("failures")) + int(r.get("errors"))
    t += int(r.get("tests")); f += n; s += int(r.get("skipped"))
    if n:
        print("  FAILED %-50s %3s tests, %s failed" % (r.get("name"), r.get("tests"), n))
        for c in r.iter("testcase"):
            for bad in list(c.findall("failure")) + list(c.findall("error")):
                print("    - %s: %s" % (c.get("name"), (bad.get("message") or "").strip().splitlines()[0][:300] if (bad.get("message") or "").strip() else ""))
print("  total %d tests, %d failed, %d skipped" % (t, f, s))
PY
exit $rc
EOF
chmod +x "$stage/mojo-test.sh"
cd "$stage"
git init -q
git add -A
git -c user.name=relay -c user.email=relay@localhost commit -qm "relay-agent $(git -C "$ROOT" rev-parse --short HEAD)"
exec ~/.local/bin/mojo-run -C "$stage" -- ./mojo-test.sh "$@"
