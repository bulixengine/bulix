#!/usr/bin/env bash
# 配布候補の発行と検査（BX-367F）。5 成果物をクリーンビルドして、空の置き場所 build/candidates/<版>/repo へ固有の版で一度だけ発行し、
# 公開物だけを読む別のビルド（scripts/release/consumer-check）で中身を検査して SHA-256 を記録し、外部利用例を Java 21・25 ×
# クラスパス・モジュールパスで動かし、GraalJS で WPT の原文を候補の JAR の上で回す（BX-361C。scripts/web-platform-tests/wpt-js）。同じ版をもう一度発行しない（置き場所があれば止まり、Gradle の発行も既存の版で止まる）。
#
#   bash scripts/release/publish-candidate.sh 2.0.0-rc.1                 作業ツリーが綺麗なときだけ発行する
#   bash scripts/release/publish-candidate.sh 2.0.0-rc.1-dryrun --dry-run 汚れた作業ツリーで手順だけ試す（候補に数えない。記録に dirty と書く）
#
# 実窓（Windows の GLFW と Win32）は画面に窓を出すので別に回す:
#   ./gradlew -p scripts/release/consumer-check windowChecks -Pbulix.version=<版> -Pbulix.repo="$PWD/build/candidates/<版>/repo"（相対のパスは -p の先から解く）
# 記録: build/candidates/<版>/manifest.tsv（座標・大きさ・SHA-256・元のコミット）、problems.txt、consumer/*.log、wpt-js-results.tsv
set -euo pipefail

if [ $# -lt 1 ]; then
  echo "使い方: $0 <版> [--dry-run]" >&2
  exit 2
fi
VERSION="$1"
DRY_RUN="${2:-}"
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
cd "$ROOT"

case "$VERSION" in
  *[!0-9A-Za-z.+-]*|'') echo "版に使えない文字: $VERSION" >&2; exit 2 ;;
esac
COMMIT="$(git rev-parse HEAD)"
# 汚れ = 追跡しているファイルの変更か、ビルドが読む場所（モジュール・Gradle の設定・scripts）の未追跡のファイル。
# docs/ などの未追跡の文書（開いている資料など）は成果物に入らないので数えない
dirty="$(git status --porcelain --untracked-files=no)
$(git ls-files --others --exclude-standard -- 'core*' gradle scripts settings.gradle build.gradle gradle.properties)"
if [ -n "$(printf '%s' "$dirty" | tr -d '[:space:]')" ]; then
  printf '%s\n' "$dirty" >&2
  if [ "$DRY_RUN" != "--dry-run" ]; then
    echo "作業ツリーが汚れている（候補は 1 つのコミットから発行する）。git status を確かめる" >&2
    exit 1
  fi
  COMMIT="$COMMIT-dirty"
fi
DIR="$ROOT/build/candidates/$VERSION"
if [ -e "$DIR" ]; then
  echo "配布候補 $VERSION は発行済み（上書きしない）: $DIR" >&2
  exit 1
fi
mkdir -p "$DIR/repo"

case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) gradlew=(./gradlew.bat) ;;
  *) gradlew=(bash ./gradlew) ;;
esac

modules=(:core :core-gl :core-lwjgl :core-vulkan :core-desktop)
clean=()
publish=()
for m in "${modules[@]}"; do
  clean+=("$m:clean")
  publish+=("$m:publishMavenJavaPublicationToCandidateRepository")
done

# クリーンビルド（ビルドのキャッシュも使わない。生成物の旧い出力を持ち込まない）
"${gradlew[@]}" --console=plain --no-build-cache "${clean[@]}"
"${gradlew[@]}" --console=plain --no-build-cache -Pengine_version="$VERSION" -Pbulix.candidateRepo="$DIR/repo" "${publish[@]}"

check=("${gradlew[@]}" --console=plain -p scripts/release/consumer-check -Pbulix.version="$VERSION" -Pbulix.repo="$DIR/repo" -Pbulix.commit="$COMMIT")
"${check[@]}" inspectTest inspectCandidate
cp scripts/release/consumer-check/build/candidate/"$VERSION"/manifest.tsv scripts/release/consumer-check/build/candidate/"$VERSION"/problems.txt "$DIR/"
status=0
"${check[@]}" --continue consumerChecks || status=$?
mkdir -p "$DIR/consumer"
cp scripts/release/consumer-check/build/consumer/*.log "$DIR/consumer/"
wpt=0
"${gradlew[@]}" --console=plain -p scripts/web-platform-tests/wpt-js -Pbulix.version="$VERSION" -Pbulix.repo="$DIR/repo" wptJsSmoke || wpt=$?
cp scripts/web-platform-tests/wpt-js/build/wpt-js/results.tsv "$DIR/wpt-js-results.tsv" 2>/dev/null || true
echo "配布候補 $VERSION（$COMMIT）: 記録 $DIR/manifest.tsv、外部利用例 $([ $status -eq 0 ] && echo 合格 || echo "失敗（$DIR/consumer）")、WPT の JS $([ $wpt -eq 0 ] && echo 合格 || echo 失敗)"
[ $status -eq 0 ] && [ $wpt -eq 0 ]
