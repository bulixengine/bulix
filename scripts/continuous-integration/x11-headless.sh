#!/usr/bin/env bash
# Xvfb（画面の無い X サーバー）を立て、その中でコマンドを回す（計画書 BX-372）。GPU も画面も無い CI で、GL の描画器の試験を Mesa の
# llvmpipe（CPU の GL）に描かせるために使う。無いと GLFW を初期化できず、:core-gl の試験の殆どが中断して緑になる。
#
# 使い方: scripts/continuous-integration/x11-headless.sh ./gradlew :core-gl:test
#
# Wayland の試験は scripts/continuous-integration/wayland-headless.sh（Weston）を使う。GL の試験をそちらで回さないのは、GLFW の Wayland 版が入力の席
# （wl_seat）の無いコンポジタで glfwInit の中から落ちるため（libwayland-client の wl_proxy_get_version に NULL）。
#
# Xvfb は PATH にあればそれを使い（GitHub の CI は apt で入れる）、無ければ sudo なしで Ubuntu の .deb を ~/.cache/efl-xvfb へ取って
# 展開する（WSL の開発機）。描く側の Mesa（libgl1-mesa-dri・libglx-mesa0）は機械に入っているものを使う。
set -u

CACHE="${EFL_XVFB_DIR:-$HOME/.cache/efl-xvfb}"

if command -v Xvfb >/dev/null 2>&1; then
  START=(Xvfb -nolisten tcp)
  HOST=""
else
  ROOT="$CACHE/root"
  if [ ! -x "$ROOT/usr/bin/sh" ]; then
    echo "[x11-headless] Xvfb を取得します: $CACHE"
    mkdir -p "$CACHE/deb" || exit 1
    (cd "$CACHE/deb" && apt-get download xvfb x11-xkb-utils libxfont2 libxkbfile1 libfontenc1 >/dev/null) \
      || { echo "[x11-headless] Xvfb の .deb を取れない"; exit 1; }
    for d in "$CACHE"/deb/*.deb; do dpkg -x "$d" "$ROOT" || exit 1; done
    cp /bin/sh "$ROOT/usr/bin/sh" || exit 1
  fi
  # Xvfb は鍵盤の表を組む道具を /bin/sh から /usr/bin/xkbcomp の決め打ちで呼ぶ。Xvfb だけの名前空間で /usr/bin を取り替える（機械の側は
  # 変わらない）。WSLg は /tmp/.X11-unix を読み取り専用で持つので、ソケットの代わりにこの機械の中の TCP で受ける
  START=(unshare --user --map-root-user --mount bash -c
    'mount --bind "$0/usr/bin" /usr/bin && LD_LIBRARY_PATH="$0/usr/lib/x86_64-linux-gnu" exec Xvfb "$@"' "$ROOT"
    -listen tcp -nolisten unix -nolisten local)
  HOST="127.0.0.1"
fi

RUNTIME="$(mktemp -d)"
# 番号は空いているものを Xvfb に選ばせ、立ってから -displayfd で受け取る
# -noreset: 既定の Xvfb は最後の利用者が切るたびに初期化し直し、その間に繋いだ glfwInit が「画面が無い」で落ちる（1,500 回に 14 回）
"${START[@]}" -noreset -displayfd 3 -screen 0 1280x1024x24 3> "$RUNTIME/display" > "$RUNTIME/xvfb.log" 2>&1 &
XVFB_PID=$!
for _ in $(seq 1 100); do
  [ -s "$RUNTIME/display" ] && break
  kill -0 "$XVFB_PID" 2>/dev/null || break
  sleep 0.1
done
NUMBER="$(tr -d '[:space:]' < "$RUNTIME/display")"
if [ -z "$NUMBER" ]; then
  echo "[x11-headless] Xvfb が立たない:"; cat "$RUNTIME/xvfb.log"
  kill "$XVFB_PID" 2>/dev/null; rm -rf "$RUNTIME"; exit 1
fi

# Vulkan は lavapipe だけを読ませる。絞らないと、インスタンスを作るたびに機械にある全てのドライバを読み込む。Ubuntu 26.04 の gfxstream は読むたびに
# スレッドの鍵を 1 つ残し、1 つの JVM が 1,000 回ほどで鍵（上限 1,024）を使い切って、GLFW を初期化できなくなる
export VK_DRIVER_FILES="${VK_DRIVER_FILES:-$(ls /usr/share/vulkan/icd.d/lvp_icd*.json 2>/dev/null | head -1)}"

echo "[x11-headless] DISPLAY=$HOST:$NUMBER で: $*"
env -u WAYLAND_DISPLAY -u XDG_RUNTIME_DIR DISPLAY="$HOST:$NUMBER" LIBGL_ALWAYS_SOFTWARE=1 "$@"
status=$?

kill "$XVFB_PID" 2>/dev/null
wait "$XVFB_PID" 2>/dev/null
if [ "$status" != 0 ]; then echo "[x11-headless] Xvfb の記録:"; tail -20 "$RUNTIME/xvfb.log"; fi
rm -rf "$RUNTIME"
exit "$status"
