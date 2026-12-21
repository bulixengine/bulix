#!/usr/bin/env bash
# MOD（mod/）をエンジンのチェックアウトの外で単独に組み、試験する（計画書 PUBLIC_API_DESIGN の M6f-7H-5）。
#
#   bash scripts/mod-standalone.sh                 # 既定: build（試験・配布 JAR の検査を含む）・runGameTestServer・runPackagedGameTestServer
#   bash scripts/mod-standalone.sh test            # Gradle のタスクを選ぶ
#   EFL_BULIX_CANDIDATE=2.0.0-rc.1 bash scripts/mod-standalone.sh   # 発行済みの候補で組む（M6f-7H-7。エンジンを公開し直さない）
#
# 1. エンジンの 3 成果物 bulix-{core,gl,lwjgl} を build/repo/ へ公開し、それだけを空の Maven の置き場所（作業場所の repo/）へ写す。
# 2. mod/ を作業場所の mod/ へ写す（エンジンのソース・出力・設定は見えない。build/・.gradle/・run/ は前回の分を残して差分で組む）。
# 3. そこで MOD 自身の Gradle の wrapper を -Pbulix.repo=<作業場所の repo> で走らせる（エンジンはその置き場所からだけ、版で引く）。
#
# EFL_BULIX_CANDIDATE=<版> なら 1. の代わりに、scripts/publish-candidate.sh が発行した build/candidates/<版>/repo から 3 成果物を写し、
# JAR・POM・GMM の SHA-256 を同じ場所の manifest.tsv と照合してから（1 つでも違えば止まる）、-Pbulix_version=<版> で組む。
# 終わったら配布 JAR と内包した 3 JAR の SHA-256 を作業場所の mod-candidate.tsv に書く（内包物と候補のバイト一致は ModJarPackagingTest が見る）。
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

candidate="${EFL_BULIX_CANDIDATE:-}"
version_args=()
if [ -n "$candidate" ]; then
  src="$ROOT/build/candidates/$candidate"
  manifest="$src/manifest.tsv"
  [ -f "$manifest" ] || { echo "[mod-standalone] 候補 $candidate の manifest.tsv が無い（$manifest）"; exit 2; }
  echo "[mod-standalone] 候補 $candidate の 3 成果物を照合して写す"
  rm -rf "$WORK/repo"
  mkdir -p "$WORK/repo/io/github/bulixengine"
  checked=0
  for a in bulix-core bulix-gl bulix-lwjgl; do
    dir="$src/repo/io/github/bulixengine/$a/$candidate"
    for f in "$a-$candidate.jar" "$a-$candidate.pom" "$a-$candidate.module"; do
      want="$(awk -F'\t' -v f="$f" '$2 == f { print $4 }' "$manifest")"
      [ -n "$want" ] || { echo "[mod-standalone] manifest.tsv に $f が無い"; exit 2; }
      got="$(sha256sum "$dir/$f" | cut -d' ' -f1)"
      [ "$got" = "$want" ] || { echo "[mod-standalone] $f の SHA-256 が候補の記録と違う（$got ≠ $want）"; exit 2; }
      checked=$((checked + 1))
    done
    # 版の目録（maven-metadata.xml。jarJar の範囲の解決が読む）ごと写す。候補の置き場所はこの版だけを持つ
    cp -R "$src/repo/io/github/bulixengine/$a" "$WORK/repo/io/github/bulixengine/"
  done
  echo "[mod-standalone] 照合 $checked ファイル（$(sed -n 's/^# commit //p' "$manifest")）"
  version_args=(-Pbulix_version="$candidate")
else
  echo "[mod-standalone] エンジンの 3 成果物を公開"
  (cd "$ROOT" && "${gradlew[@]}" --console=plain -q :core:publishMavenJavaPublicationToLocalRepoRepository \
    :core-gl:publishMavenJavaPublicationToLocalRepoRepository :core-lwjgl:publishMavenJavaPublicationToLocalRepoRepository)
  rm -rf "$WORK/repo"
  mkdir -p "$WORK/repo/io/github/bulixengine"
  for a in bulix-core bulix-gl bulix-lwjgl; do
    cp -R "$ROOT/build/repo/io/github/bulixengine/$a" "$WORK/repo/io/github/bulixengine/"
  done
fi

echo "[mod-standalone] mod/ を $WORK/mod へ写す"
mkdir -p "$WORK/mod"
find "$WORK/mod" -mindepth 1 -maxdepth 1 ! -name build ! -name .gradle ! -name run ! -name .idea -exec rm -rf {} + # .idea: IntelliJ で開いた設定を残す
(cd "$ROOT/mod" && tar cf - --exclude=./build --exclude=./.gradle --exclude=./run --exclude=./src/generated .) | (cd "$WORK/mod" && tar xf -)
chmod +x "$WORK/mod/gradlew"

echo "[mod-standalone] ${tasks[*]}"
cd "$WORK/mod"
"${gradlew[@]}" --console=plain --stacktrace -Pbulix.repo="$WORK/repo" "${version_args[@]}" "${tasks[@]}"
if [ -n "$candidate" ]; then
  # 配布 JAR と、その META-INF/jarjar/ に内包した 3 JAR の SHA-256（候補の manifest.tsv の JAR の行と同じ値になる）
  out="$WORK/mod-candidate.tsv"
  modjar="$(ls build/libs/*.jar | grep -v -- '-sources\|-javadoc' | head -1)"
  {
    echo "# MOD の配布 JAR（エンジン候補 $candidate。MOD のコミット $(git -C "$ROOT" rev-parse HEAD)$(git -C "$ROOT" diff --quiet HEAD -- mod || echo '＋作業木の変更')）"
    printf '%s\t%s\t%s\n' "$(basename "$modjar")" "$(wc -c < "$modjar" | tr -d ' ')" "$(sha256sum "$modjar" | cut -d' ' -f1)"
    tmp="$(mktemp -d)"
    (cd "$tmp" && unzip -q -o "$WORK/mod/$modjar" 'META-INF/jarjar/*.jar')
    for j in "$tmp"/META-INF/jarjar/*.jar; do
      printf 'jarjar/%s\t%s\t%s\n' "$(basename "$j")" "$(wc -c < "$j" | tr -d ' ')" "$(sha256sum "$j" | cut -d' ' -f1)"
    done
    rm -rf "$tmp"
  } > "$out"
  cat "$out"
fi
echo "[mod-standalone] OK（配布 JAR: $WORK/mod/build/libs）"
