#!/usr/bin/env bash
# PreToolUse hook for "git commit": the commit goes ahead only when the full build is green.
# Exit code 2 blocks the tool call and shows stderr to Claude.

cd "${CLAUDE_PROJECT_DIR:-.}" || exit 2

log="$(mktemp)"
trap 'rm -f "$log"' EXIT

echo "Running mvn clean verify before the commit..." >&2

if mvn -B clean verify >"$log" 2>&1; then
    echo "Build is green. The commit may go ahead." >&2
    exit 0
fi

echo "Commit blocked: mvn clean verify failed. Fix the build and commit again. Last lines of the build output:" >&2
tail -n 40 "$log" >&2
exit 2
