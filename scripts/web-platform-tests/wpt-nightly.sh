#!/usr/bin/env bash
# 夜間の WPT の検査（計画書 BX-351）: 分母（core/src/test/resources/wpt/tiers/denominator.tsv）の見出しに書いた版の WPT の木を取り、
# :core:wptTiers を Linux の環境として走らせて、合格の一覧（passing.txt・passing-crash.txt）と比べる。一覧にあって今回落ちたテストのうち、
# Linux の書体で合わないと明示したもの（tiers/platform-linux.txt。書体の指紋つき）以外があれば落ちる。直前の HEAD とは比べない
# （前の段の後退を見逃すので。BX-323C ① の ruby 3 本）。
#
#   bash scripts/web-platform-tests/wpt-nightly.sh                  # 比べる（後退があれば終了コードが 0 でない）
#   bash scripts/web-platform-tests/wpt-nightly.sh -Pwpt.update     # platform-linux.txt だけを取り直す（合格の一覧と要約は書かない）
#
# 環境変数: WPT_DIR（WPT の木。既定 ~/.cache/efl-wpt/nightly）・WPT_JOBS（並列の子の数。既定 CPU の半分）。
# 書体は Ubuntu 24.04 の fonts-dejavu-core・fonts-dejavu-mono・fonts-freefont-ttf・fonts-ubuntu だけの環境で取る（full-tests.yml の容器と
# 開発機の WSL が同じ指紋になる）。指紋が記録と違えば比べずに落ちる。
set -euo pipefail

root="$(cd "$(dirname "$0")/../.." && pwd)"
denominator="$root/core/src/test/resources/wpt/tiers/denominator.tsv"
rev="$(sed -n '1s/.*WPT \([0-9a-f]\{40\}\).*/\1/p' "$denominator")"
if [ -z "$rev" ]; then
  echo "wpt-nightly: $denominator の見出しに WPT の版が無い" >&2
  exit 2
fi
wpt="${WPT_DIR:-$HOME/.cache/efl-wpt/nightly}"

# 版を固定した疎な木（段の分母が読む css/・書体・画像・layout の判定の JS だけ。中身は取り出すときに取る）
if [ ! -d "$wpt/.git" ]; then
  mkdir -p "$wpt"
  git -C "$wpt" init -q
  git -C "$wpt" remote add origin https://github.com/web-platform-tests/wpt.git
fi
git -C "$wpt" sparse-checkout set --no-cone '/css/*' '/fonts/' '/images/' '/resources/check-layout-th.js' '/LICENSE.md'
if [ "$(git -C "$wpt" rev-parse -q --verify HEAD 2>/dev/null || true)" != "$rev" ]; then
  echo "wpt-nightly: WPT $rev を取る → $wpt"
  git -C "$wpt" fetch -q --depth 1 --filter=blob:none origin "$rev"
  git -C "$wpt" -c advice.detachedHead=false checkout -q --force FETCH_HEAD
fi
test "$(git -C "$wpt" rev-parse HEAD)" = "$rev"

jobs="${WPT_JOBS:-$(( $(nproc) / 2 ))}"
[ "$jobs" -ge 1 ] || jobs=1
cd "$root"
exec bash ./gradlew :core:wptTiers -Pwpt.root="$wpt" -Pwpt.jobs="$jobs" -Pwpt.platform=linux --stacktrace "$@"
