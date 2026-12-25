#!/usr/bin/env bash
# Smoke-tests the README quickstart flows (builds with `jar`, resolves the application
# JAR excluding `mutation-harness`, and parses JSON verdicts + soundness attestation).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

GRADLE_FLAGS=(--no-daemon)
if [ "${CI:-}" != "true" ]; then
  GRADLE_FLAGS+=(--max-workers=1 -PpitestThreads=1)
fi

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

check_json_file() {
  local label="$1"
  local mode="$2"
  local path="$3"
  python3 - "$label" "$mode" "$path" <<'PY'
import json, sys

label, mode, path = sys.argv[1], sys.argv[2], sys.argv[3]
with open(path, encoding="utf-8") as fh:
    raw = fh.read()
data = json.loads(raw)
if data.get("soundness") is not True:
    sys.exit(f"{label}: expected soundness=true, got {data.get('soundness')!r}")
rows = data.get("benchmarks")
if not isinstance(rows, list) or not rows:
    sys.exit(f"{label}: expected non-empty benchmarks list")

if mode == "exact_violation":
    if len(rows) != 1 or rows[0].get("verdict") != "VIOLATION":
        sys.exit(f"{label}: expected single VIOLATION row, got {rows!r}")
elif mode == "exact_deadlock":
    if len(rows) != 1 or rows[0].get("verdict") != "VIOLATION":
        sys.exit(f"{label}: expected single VIOLATION row for deadlock, got {rows!r}")
    outcomes = {
        (t.get("outcome") if isinstance(t, dict) else None)
        for t in (rows[0].get("deadlockedTraces") or rows[0].get("traces") or [])
    }
    if "DEADLOCK" not in raw and "DEADLOCK" not in outcomes:
        sys.exit(f"{label}: expected DEADLOCK outcome in JSON report")
elif mode == "ilv_pass":
    exact = [r for r in rows if r.get("storeType") == "EXACT"]
    bitstate = [r for r in rows if r.get("storeType") == "BITSTATE"]
    if not exact or not bitstate:
        sys.exit(f"{label}: expected both EXACT and BITSTATE rows, got exact={len(exact)} bitstate={len(bitstate)}")
    if any(r.get("verdict") != "PASS" for r in exact):
        sys.exit(f"{label}: expected all EXACT rows to be PASS, got {exact!r}")
    if any(r.get("verdict") != "APPROXIMATE_PASS" for r in bitstate):
        sys.exit(f"{label}: expected all BITSTATE rows to be APPROXIMATE_PASS, got {bitstate!r}")
else:
    sys.exit(f"unknown check mode: {mode}")
print(f"  OK: {label} ({len(rows)} row(s), soundness=true)")
PY
}

echo "==> [1/4] Build jar"
./gradlew "${GRADLE_FLAGS[@]}" jar

# Exclude the mutation-harness classifier JAR (sorts before the main JAR alphabetically).
JAR="$(find build/libs -maxdepth 1 -type f -name '*.jar' ! -name '*-mutation-harness.jar' | sort | head -n 1 || true)"
if [ -z "$JAR" ] || [ ! -f "$JAR" ]; then
  echo "error: expected built application jar under build/libs/" >&2
  exit 1
fi
echo "Using jar: $JAR"

echo "==> [2/4] Built-in corpus quickstart (lost-update)"
./gradlew "${GRADLE_FLAGS[@]}" -q run --args='lost-update --strategy DFS --store exact --json' > "$TMP_DIR/lost-update.json"
check_json_file "lost-update" "exact_violation" "$TMP_DIR/lost-update.json"

echo "==> [3/4] .ilv source quickstart (atomic-increment.ilv)"
./gradlew "${GRADLE_FLAGS[@]}" -q run --args='--source examples/programs/atomic-increment.ilv --json' > "$TMP_DIR/ilv.json"
check_json_file "atomic-increment.ilv" "ilv_pass" "$TMP_DIR/ilv.json"

echo "==> [4/4] Bytecode quickstarts (LostUpdate + TwoLockDeadlock)"
CLASSES_DIR="$TMP_DIR/bytecode-examples"
mkdir -p "$CLASSES_DIR"
javac --release 17 -g -cp "$JAR" -d "$CLASSES_DIR" \
  examples/bytecode/LostUpdate.java \
  examples/bytecode/TwoLockDeadlock.java

./gradlew "${GRADLE_FLAGS[@]}" -q run --args="--bytecode examples.bytecode.LostUpdate --class-path $CLASSES_DIR --strategy DFS --store exact --json" > "$TMP_DIR/bytecode-lost.json"
check_json_file "examples.bytecode.LostUpdate" "exact_violation" "$TMP_DIR/bytecode-lost.json"

./gradlew "${GRADLE_FLAGS[@]}" -q run --args="--bytecode examples.bytecode.TwoLockDeadlock --class-path $CLASSES_DIR --strategy DFS --store exact --json" > "$TMP_DIR/bytecode-deadlock.json"
check_json_file "examples.bytecode.TwoLockDeadlock" "exact_deadlock" "$TMP_DIR/bytecode-deadlock.json"

echo "Smoke quickstarts OK"
