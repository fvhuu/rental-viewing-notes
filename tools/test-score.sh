#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
  JAVAC="$JAVA_HOME/bin/javac"; JAVA="$JAVA_HOME/bin/java"
elif [ -x "$PWD/../xiangqi-apk/tools/jdk/bin/javac" ]; then
  JAVAC="$PWD/../xiangqi-apk/tools/jdk/bin/javac"; JAVA="$PWD/../xiangqi-apk/tools/jdk/bin/java"
else
  JAVAC="$(command -v javac)"; JAVA="$(command -v java)"
fi
OUT="$(mktemp -d)"; trap 'rm -rf "$OUT"' EXIT
# RentalHome uses org.json, which is in android.jar; compile a tiny stub-free path:
# RentalScore only needs RentalHome fields, so compile against android.jar if present.
AJAR="${ANDROID_JAR:-$PWD/../xiangqi-apk/tools/android-sdk/platforms/android-34/android.jar}"
if [ -f "$AJAR" ]; then
  "$JAVAC" -encoding UTF-8 -classpath "$AJAR" -d "$OUT" \
    app/src/com/kevin/rentalnotes/RentalHome.java \
    app/src/com/kevin/rentalnotes/RentalScore.java \
    app/src/com/kevin/rentalnotes/AiAdvisor.java \
    tests/RentalScoreTest.java tests/AiAdvisorTest.java
else
  echo "android.jar not found; set ANDROID_JAR" >&2; exit 1
fi
"$JAVA" -cp "$OUT" RentalScoreTest
"$JAVA" -cp "$OUT" AiAdvisorTest
