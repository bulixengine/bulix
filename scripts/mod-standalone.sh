#!/usr/bin/env bash
# MOD（mod/）をエンジンのチェックアウトの外で単独に組み、試験する（計画書 PUBLIC_API_DESIGN の M6f-7H-5）。
#
#   bash scripts/mod-standalone.sh                 # 既定: build（試験・配布 JAR の検査を含む）・runGameTestServer・runPackagedGameTestServer
#   bash scripts/mod-standalone.sh test            # Gradle のタスクを選ぶ
#
# 1. エンジンの 3 成果物 bulix-{core,gl,lwjgl} を build/repo/ へ公開し、それだけを空の Maven の置き場所（作業場所の repo/）へ写す。
# 2. mod/ を作業場所の mod/ へ写す（エンジンのソース・出力・設定は見えない。build/・.gradle/・run/ は前回の分を残して差分で組む）。
# 3. そこで MOD 自身の Gradle の wrapper を -Pbulix.repo=<作業場所の repo> で走らせる（エンジンはその置き場所からだけ、版で引く）。
#
# 作業場所は EFL_MOD_WORK（既定は ${TMPDIR:-/tmp}/efl-mod-standalone）。リポジトリの中は選べない。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WORK="${EFL_MOD_WORK:-${TMPDIR:-/tmp}/efl-mod-standalone}"
mkdir -p "$WORK"
WORK="$(cd "$WORK" && pwd)"
case "$WORK/" in
  "$ROOT"/*) echo "[mod-standalone] 作業場所 $WORK がリポジトリの中にある（MOD からエンジンが見えてしまう）"; exit 2 ;;
esac
tasks=("$@")
[ ${#tasks[@]} -eq 0 ] && tasks=(build runGameTestServer runPackagedGameTestServer)

case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) gradlew=(./gradlew.bat) ;;
  *) gradlew=(bash ./gradlew) ;;
esac

echo "[mod-standalone] エンジンの 3 成果物を公開"
(cd "$ROOT" && "${gradlew[@]}" --console=plain -q :core:publishMavenJavaPublicationToLocalRepoRepository \
  :core-gl:publishMavenJavaPublicationToLocalRepoRepository :core-lwjgl:publishMavenJavaPublicationToLocalRepoRepository)
rm -rf "$WORK/repo"
mkdir -p "$WORK/repo/io/github/bulixengine"
for a in bulix-core bulix-gl bulix-lwjgl; do
  cp -R "$ROOT/build/repo/io/github/bulixengine/$a" "$WORK/repo/io/github/bulixengine/"
done

echo "[mod-standalone] mod/ を $WORK/mod へ写す"
mkdir -p "$WORK/mod"
find "$WORK/mod" -mindepth 1 -maxdepth 1 ! -name build ! -name .gradle ! -name run -exec rm -rf {} +
(cd "$ROOT/mod" && tar cf - --exclude=./build --exclude=./.gradle --exclude=./run --exclude=./src/generated .) | (cd "$WORK/mod" && tar xf -)
chmod +x "$WORK/mod/gradlew"

echo "[mod-standalone] ${tasks[*]}"
cd "$WORK/mod"
"${gradlew[@]}" --console=plain --stacktrace -Pbulix.repo="$WORK/repo" "${tasks[@]}"
echo "[mod-standalone] OK（配布 JAR: $WORK/mod/build/libs）"
