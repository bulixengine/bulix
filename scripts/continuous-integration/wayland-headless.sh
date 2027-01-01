#!/usr/bin/env bash
# Weston をヘッドレスで立て、その中でコマンドを回す（計画書 §3.8 BX-258。Wayland のホストの試験は画面の無い CI でもこのコンポジタに繋ぐ）。
#
# 使い方: scripts/continuous-integration/wayland-headless.sh ./gradlew :core-desktop:test --tests 'io.github.bulixengine.desktop.wayland.*'
#
# Weston は PATH にあればそれを使い（GitHub の CI は apt で入れる）、無ければ sudo なしで Ubuntu の .deb を ~/.cache/efl-weston へ
# 取って展開する（apt-get download。WSL の開発機）。殻は desktop-shell（パネルなし）で、xdg_toplevel の最大化に画面の大きさで答える。
# GPU も無いが、GL（EGL）と Vulkan の窓は Mesa の llvmpipe と lavapipe が wl_shm で絵を渡す（libegl-mesa0・mesa-vulkan-drivers が要る。BX-258 ③）。
# 入力の機器は無い（席 wl_seat が無い）ので、入力の試験は出来事を組み立てて渡す。コマンドには WAYLAND_DISPLAY と XDG_RUNTIME_DIR を
# 渡し、Weston の私的なライブラリの道（LD_LIBRARY_PATH）は渡さない。
set -u

SOCKET="efl-wayland-test"
CACHE="${EFL_WESTON_DIR:-$HOME/.cache/efl-weston}"

if command -v weston >/dev/null 2>&1; then
  WESTON="$(command -v weston)"
  SHELL_CLIENT="$(ls /usr/libexec/weston-desktop-shell /usr/lib/weston/weston-desktop-shell 2>/dev/null | head -1)"
  WESTON_ENV=()
else
  ROOT="$CACHE/root"
  if [ ! -x "$ROOT/usr/bin/weston" ]; then
    echo "[wayland-headless] Weston を取得します: $CACHE"
    mkdir -p "$CACHE/deb" || exit 1
    libweston="$(apt-cache depends weston 2>/dev/null | sed -n 's/.*Depends: \(libweston-[0-9]*-0\).*/\1/p' | head -1)"
    (cd "$CACHE/deb" && apt-get download weston "$libweston" libinput10 libevdev2 libmtdev1t64 libwacom9 libgudev-1.0-0 \
        libwacom-common libinput-bin >/dev/null) || { echo "[wayland-headless] Weston の .deb を取れない"; exit 1; }
    for d in "$CACHE"/deb/*.deb; do dpkg -x "$d" "$ROOT" || exit 1; done
  fi
  WESTON="$ROOT/usr/bin/weston"
  SHELL_CLIENT="$ROOT/usr/libexec/weston-desktop-shell"
  LIB="$ROOT/usr/lib/x86_64-linux-gnu"
  map=""
  for f in "$LIB"/libweston-*/*.so "$LIB"/weston/*.so; do map="$map;$(basename "$f")=$f"; done
  WESTON_ENV=("LD_LIBRARY_PATH=$LIB:$LIB/weston" "WESTON_MODULE_MAP=${map#;}")
fi

RUNTIME="$(mktemp -d)"
chmod 700 "$RUNTIME"
CONFIG="$RUNTIME/weston.ini"
printf '[shell]\nclient=%s\npanel-position=none\n[input-method]\npath=\n' "$SHELL_CLIENT" > "$CONFIG"

env "${WESTON_ENV[@]}" XDG_RUNTIME_DIR="$RUNTIME" "$WESTON" --backend=headless --socket="$SOCKET" --width=1024 --height=768 \
    --config="$CONFIG" > "$RUNTIME/weston.log" 2>&1 &
WESTON_PID=$!
for _ in $(seq 1 100); do
  [ -S "$RUNTIME/$SOCKET" ] && break
  sleep 0.1
done
if [ ! -S "$RUNTIME/$SOCKET" ]; then
  echo "[wayland-headless] Weston が立たない:"; cat "$RUNTIME/weston.log"
  kill "$WESTON_PID" 2>/dev/null; rm -rf "$RUNTIME"; exit 1
fi
sleep 0.5 # 殻のクライアントが繋がるまで

# Vulkan は lavapipe だけを読ませる（訳は scripts/continuous-integration/x11-headless.sh）
export VK_DRIVER_FILES="${VK_DRIVER_FILES:-$(ls /usr/share/vulkan/icd.d/lvp_icd*.json 2>/dev/null | head -1)}"

echo "[wayland-headless] WAYLAND_DISPLAY=$SOCKET で: $*"
env -u DISPLAY WAYLAND_DISPLAY="$SOCKET" XDG_RUNTIME_DIR="$RUNTIME" "$@"
status=$?

kill "$WESTON_PID" 2>/dev/null
wait "$WESTON_PID" 2>/dev/null
if [ "$status" != 0 ]; then echo "[wayland-headless] Weston の記録:"; tail -20 "$RUNTIME/weston.log"; fi
rm -rf "$RUNTIME"
exit "$status"
