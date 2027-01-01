#!/usr/bin/env bash
# GitHub Actions の Linux 環境をローカルに再現する。build.yml（検査）と full-tests.yml（全テスト）の両方を合わせた手順
# なので、CI より厳しい。全テストの確認はここが担う。
#
# なぜ要るか: 開発は Windows で行うが、CI は ubuntu-latest。書体・GPU(OpenGL/Vulkan の有無)・パス・ファイルの実行ビットが
# 違うため、Windows で全件緑でも CI だけ赤くなる（MOD の JAR のサービスファイル重複、書体幅に依るテスト、OS 別の合格一覧など）。
# push する前にこれを回せば、同じ失敗をローカルで見られる。
#
# 使い方:
#   WSL / Linux:  bash scripts/ci-linux.sh                    build test・Wayland・JS WPT
#                 EFL_CI_GATES=1 bash scripts/ci-linux.sh     さらに costGate と保持ヒープ（push の CI の範囲）
#                 EFL_CI_FULL=1 bash scripts/ci-linux.sh      さらに costGate と startupGate・保持ヒープ・交互 A/B・遅延の全件
#   Windows:      powershell -File scripts/ci-linux.ps1 [-CiGates | -Full]
#
# CI との揃え方:
#   - 追跡されているファイルと、無視されていない未追跡ファイルだけを作業ディレクトリへ写す（CI の checkout と同じ内容。
#     .gitignore の基準画像・build 出力・run/ などは持ち込まない）
#   - WSLg の表示環境を使わず、CI と同じ画面の無い X（scripts/continuous-integration/x11-headless.sh）と Weston（scripts/continuous-integration/wayland-headless.sh）を使う。GL・Vulkan は
#     Mesa の llvmpipe・lavapipe が描く。GPU の試験が黙って中断していないかは scripts/continuous-integration/CiAbortedTests.java が見る（BX-372）
#   - JDK 21（Temurin）。無ければ ~/.cache/efl-jdk へ取得する
#   - 実行する Gradle コマンドも CI と同じ（build test と、Weston の上の :core-desktop:test）
#     （ただし CI が外す実時間のテスト @Tag("timing") は、ここでは流す。共有ランナーより空いた開発機で速さの回帰を見る）
set -u

REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)" || exit 1
WORK="${EFL_CI_DIR:-$HOME/.cache/efl-ci/work}"
JDK_HOME_DIR="${EFL_JDK_DIR:-$HOME/.cache/efl-jdk}"

need_jdk=1
if command -v java >/dev/null 2>&1 && java -version 2>&1 | grep -q 'version "21'; then
  need_jdk=0
fi
if [ "$need_jdk" = 1 ]; then
  jdks=("$JDK_HOME_DIR"/jdk-21*)
  if [ ! -x "${jdks[0]}/bin/java" ]; then
    echo "[ci-linux] JDK 21 を取得します: $JDK_HOME_DIR"
    mkdir -p "$JDK_HOME_DIR" || exit 1
    curl -sfL "https://api.adoptium.net/v3/binary/latest/21/ga/linux/x64/jdk/hotspot/normal/eclipse" -o "$JDK_HOME_DIR/jdk.tgz" || { echo "[ci-linux] JDK の取得に失敗"; exit 1; }
    tar xzf "$JDK_HOME_DIR/jdk.tgz" -C "$JDK_HOME_DIR" || exit 1
    rm -f "$JDK_HOME_DIR/jdk.tgz"
    jdks=("$JDK_HOME_DIR"/jdk-21*)
  fi
  export JAVA_HOME="${jdks[0]}"
  export PATH="$JAVA_HOME/bin:$PATH"
fi

echo "[ci-linux] 作業ディレクトリへ同期: $WORK"
mkdir -p "$WORK" || exit 1
WORK="$(cd "$WORK" && pwd -P)" || exit 1
# --delete は専用の作業ディレクトリに限る。実行中の検査の入力も入れ替えない。
if [[ "$WORK" = / || "$WORK" = "$HOME" || -e "$WORK/.git" || "$REPO/" = "$WORK/"* ]]; then
  echo "[ci-linux] 作業用のディレクトリを指定してください: $WORK" >&2
  exit 1
fi
if [[ -n "$(find "$WORK" -mindepth 1 -maxdepth 1 -print -quit)" && ! -f "$WORK/gradlew" ]]; then
  echo "[ci-linux] 空のディレクトリか前回の作業ディレクトリを指定してください: $WORK" >&2
  exit 1
fi
exec 9<"$WORK" || exit 1
flock -n 9 || { echo "[ci-linux] 同じ作業ディレクトリで実行中: $WORK" >&2; exit 1; }
snapshot="$(mktemp -d)" || exit 1
trap 'rm -rf -- "$snapshot"' EXIT

# CI の checkout と同じ内容にする: 追跡 + 無視されない未追跡のファイルを、git の blob（改行は LF）で取り出す。
# Windows の作業ツリーは CRLF なので、そのまま写すと gradlew が `bad interpreter` になるなど、CI と別物になる。
# スナップショットは一時的な index に `git add -A` した木から `git archive` で作る（本物の index・コミットには触れない）。
# Windows 側（ci-linux.ps1）が作った tar を EFL_CI_ARCHIVE で渡せる（git worktree は WSL の git から読めないため）
archive="${EFL_CI_ARCHIVE:-}"
if [ -z "$archive" ]; then
  archive="$snapshot/src.tar"
  tmpindex="$snapshot/index"
  # HEAD から始める（.gitignore に当たるが -f で追跡しているファイルも CI の checkout と同じく入れる）
  tree="$(cd "$REPO" && GIT_INDEX_FILE="$tmpindex" git read-tree HEAD && GIT_INDEX_FILE="$tmpindex" git add -A && GIT_INDEX_FILE="$tmpindex" git write-tree)" || { echo "[ci-linux] git でスナップショットを作れません"; exit 1; }
  (cd "$REPO" && git archive --format=tar "$tree") > "$archive" || exit 1
fi
# git archive の時刻は毎回変わる。内容で同期し、消したソースは残さず、全モジュールの差分ビルドを保つ。
mkdir "$snapshot/src" || exit 1
tar xf "$archive" -C "$snapshot/src" || { echo "[ci-linux] スナップショットの展開に失敗"; exit 1; }
[ -f "$snapshot/src/gradlew" ] && [ -f "$snapshot/src/settings.gradle" ] || exit 1
chmod +x "$snapshot/src/gradlew" || exit 1
rsync -rlpc --delete --exclude='/.gradle/' --exclude='/build/' --exclude='/core/build/' \
  --exclude='/core-*/build/' "$snapshot/src/" "$WORK/" || exit 1

cd "$WORK" || exit 1
# 成功したテストの出力は Gradle が入力と照合して再利用する。失敗・中断後の古い XML は次の集計に混ぜない。
if [ ! -f .gradle/ci-linux-tests-passed ]; then
  find . -path '*/build/test-results' -prune -exec rm -rf {} + || exit 1
fi
rm -f .gradle/ci-linux-tests-passed || exit 1

log="$WORK/../last.log"
echo "[ci-linux] 同期完了 ${SECONDS}s" | tee "$log"
status=0
run_step() {
  local start=$SECONDS result
  echo "[ci-linux] $*" | tee -a "$log"
  "$@" 2>&1 | tee -a "$log"
  result=${PIPESTATUS[0]}
  echo "[ci-linux] $((SECONDS - start))s (exit $result)" | tee -a "$log"
  if [ "$status" = 0 ]; then status=$result; fi
}

# WSLg の既定のソケットに GLFW が繋がらないように XDG_RUNTIME_DIR も外す。Wayland の試験だけ専用の Weston を使う。
headless=(env -u DISPLAY -u WAYLAND_DISPLAY -u XDG_RUNTIME_DIR ./gradlew --stacktrace --console=plain)
# Vulkan の検証レイヤ（CI は apt で入れる）。無いと検証エラー 0 の試験が中断するので、sudo なしで .deb を取って展開する
layers=()
if ! ls /usr/share/vulkan/explicit_layer.d/*khronos_validation*.json >/dev/null 2>&1; then
  vk="$HOME/.cache/efl-vklayers"
  if [ ! -d "$vk/root" ]; then
    mkdir -p "$vk/deb" && (cd "$vk/deb" && apt-get download vulkan-validationlayers >/dev/null) || exit 1
    dpkg -x "$vk"/deb/vulkan-validationlayers*.deb "$vk/root" || exit 1
  fi
  layers=("VK_LAYER_PATH=$vk/root/usr/share/vulkan/explicit_layer.d" "LD_LIBRARY_PATH=$vk/root/usr/lib/$(uname -m)-linux-gnu")
fi
run_step env -u DISPLAY -u WAYLAND_DISPLAY "${layers[@]}" bash scripts/continuous-integration/x11-headless.sh ./gradlew build test -x :core-desktop:test --continue --stacktrace --console=plain
run_step env -u DISPLAY -u WAYLAND_DISPLAY bash scripts/continuous-integration/wayland-headless.sh ./gradlew :core-desktop:test --stacktrace --console=plain
run_step env -u DISPLAY -u WAYLAND_DISPLAY bash scripts/continuous-integration/x11-headless.sh ./gradlew :core-desktop:checkPackagedViewer :core-desktop:checkPackagedViewerOnJava21 --continue --stacktrace --console=plain
run_step java scripts/continuous-integration/CiAbortedTests.java linux core core-demo core-gl core-lwjgl core-vulkan core-desktop
if [ "$status" = 0 ]; then
  touch .gradle/ci-linux-tests-passed || exit 1
fi
run_step "${headless[@]}" :core:wptJsSmoke

# 計測は直列。push の CI でも測る保持ヒープに加え、-Full では遅延も全件測る。
if [ "${EFL_CI_FULL:-0}" = 1 ]; then
  run_step "${headless[@]}" :core:costGate -Pcostgate.readonly
  run_step "${headless[@]}" :core:startupGate
  run_step "${headless[@]}" :core:memoryAndLatencyGate
elif [ "${EFL_CI_GATES:-0}" = 1 ]; then
  run_step "${headless[@]}" :core:costGate -Pcostgate.readonly
  run_step "${headless[@]}" :core:memoryAndLatencyGate -Pgate.only=heap
else
  echo "[ci-linux] 性能検査は省略（-CiGates または -Full で実行）"
fi

echo "[ci-linux] 合計 ${SECONDS}s" | tee -a "$log"
echo "[ci-linux] ===== 失敗したテスト ====="
java scripts/continuous-integration/CiSummarizeTests.java --plain "$WORK" || true
if [ "$status" = 0 ]; then
  echo "[ci-linux] OK（CI と同じ手順で全て成功）"
else
  echo "[ci-linux] 失敗（終了コード $status）。作業ディレクトリ: $WORK"
fi
exit "$status"
