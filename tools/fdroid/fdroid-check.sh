#!/bin/sh
# F-Droid's own checks on the current commit (Ganimede's tools/fdroid/fdroid-check.sh, issue 273, CLAUDE.md rule 29). Any
# FAIL blocks the merge like a broken test. Runs inside registry.gitlab.com/fdroid/fdroidserver:buildserver (environment of
# /etc/profile.d/bsenv.sh), from the repo's root, with fdroidserver master as `fdroid` on PATH or FDROID=<its fdroid
# script>. The recipe is .fdroid.yml (fdroiddata's metadata format). Checks:
#   fdroid lint (with fdroiddata's config/); fdroid rewritemeta leaves .fdroid.yml unchanged; fdroid scanner finds zero
#   errors and zero warnings (the removed gradle/wrapper/gradle-wrapper.jar is normal); fdroid build of HEAD with the last
#   build block of .fdroid.yml succeeds (its Binaries are dropped: the byte-for-byte comparison with the signed APK is the
#   release step, before the tag).
set -u
SRC=$(pwd)
ID=org.ganimede.suggestions
FDROID=${FDROID:-fdroid}
bad=0
fail() { echo "FAIL: $*"; bad=1; }

[ -f .fdroid.yml ] || { echo "FAIL: no .fdroid.yml at the root of the repo"; exit 1; }
git config --global --add safe.directory '*' # root in the container, checkout owned by the runner
HEAD=$(git rev-parse HEAD) || { echo "FAIL: not a git checkout"; exit 1; }
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
mkdir "$W/metadata"
cp .fdroid.yml "$W/metadata/$ID.yml"
cd "$W" || exit 1
# lint checks Categories against fdroiddata's own config/categories.yml: take today's, nothing else of fdroiddata
git clone -q --depth 1 --filter=blob:none --sparse https://gitlab.com/fdroid/fdroiddata.git fdroiddata \
    && git -C fdroiddata sparse-checkout set config && cp -r fdroiddata/config . \
    || { echo "FAIL: cannot fetch fdroiddata's config/"; exit 1; }

if $FDROID lint "$ID"; then echo "ok: fdroid lint"; else fail "fdroid lint"; fi

if $FDROID rewritemeta "$ID" && cmp -s "metadata/$ID.yml" "$SRC/.fdroid.yml"; then echo "ok: fdroid rewritemeta changes nothing"
else fail "fdroid rewritemeta rewrites .fdroid.yml (- repo, + rewritten):"; diff "$SRC/.fdroid.yml" "metadata/$ID.yml"; fi

# the same recipe on this commit, cloned from this checkout
python3 -I - "metadata/$ID.yml" "$SRC" "$HEAD" <<'EOF' || { echo "FAIL: cannot point the recipe at HEAD"; exit 1; }
import sys
from ruamel.yaml import YAML
path, repo, head = sys.argv[1:]
yaml = YAML()
with open(path, encoding="utf-8") as f:
    app = yaml.load(f)
app["Repo"] = repo
app.pop("Binaries", None)
app["Builds"][-1]["commit"] = head
with open(path, "w", encoding="utf-8") as f:
    yaml.dump(app, f)
EOF

# --exit-code: errors and scans that could not run (clone) end non-zero; the JSON has the warnings
scanned=1
if ! $FDROID scanner --exit-code --json "$ID" >scan.out; then fail "fdroid scanner found errors or could not scan"; scanned=0; fi
python3 -I - scan.out $scanned <<'EOF' || bad=1
import json, sys
lines = [l for l in open(sys.argv[1], encoding="utf-8") if l.startswith("{")]
found = json.loads(lines[-1]) if lines else None
if found is None:
    sys.exit("FAIL: fdroid scanner printed no JSON")
problems = [(kind, what, path) for builds in found.values() for build in builds.values() if isinstance(build, dict)
            for kind in ("errors", "warnings") for what, path in build.get(kind, [])
            if not path.endswith("gradle/wrapper/gradle-wrapper.jar")]
for kind, what, path in problems:
    print("FAIL: fdroid scanner %s: %s: %s" % (kind[:-1], path, what))
if problems:
    sys.exit(1)
if sys.argv[2] == "1":
    print("ok: fdroid scanner, zero errors and zero warnings")
EOF

# fdroid build exits 0 even when the build fails: the unsigned APK it leaves is the proof
$FDROID build -v -l --no-tarball "$ID"
if ls unsigned/"$ID"_*.apk >/dev/null 2>&1; then echo "ok: fdroid build of $HEAD"; else fail "fdroid build of $HEAD made no APK"; fi

exit $bad
