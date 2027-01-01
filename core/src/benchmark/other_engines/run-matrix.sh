#!/usr/bin/env bash
# BX-116 / BX-117 / BX-089 の計測と Chrome との交互の比較（計画書 BX-331）を Gradle を介さずにまとめて回す。
#
# 使い方（リポジトリ直下で。計測中は同じマシンでビルドやテストを回さない）:
#   ./gradlew :core:profileClasspath          # build/profile-classpath.txt を作る
#   core/src/benchmark/other_engines/run-matrix.sh <出力ディレクトリ> [threads] [font] [real] [pair] [rss]
#
# 段（引数に並べたものだけ回す。省略時は threads font real）:
#   threads : BX-117  ワーカー数 1 / 2 / 4 / 8 / 既定 での fontsize（:core のみ・内蔵の簡易書体）
#   font    : BX-116  内蔵の簡易書体と実書体（Arial）の :core の差（Chrome は pair で比べる）
#   real    : BX-089 実文書 5 本 × hover / scroll / text / open（:core・実書体）
#   pair    : Chrome との比較（BX-331）。場面の一覧（BenchScenarios。CompareRunMain list）の各行を、反復ごとに先手を入れ替えて
#             :core（CompareRunMain core）と Chrome（chrome-trial.js）で 1 回ずつ測り、pair.jsonl に溜めて pair.md に組ごとの比を出す。
#             両側は CompareRunMain export が書いた同じ文書の本文と入力の列を使い、組ごとに仕事の値（文書の要約・寸法・書体・入力の数・
#             スクロールの終わり・ページから見える倍率・反映された入力の数）を照合する。REPS は 3 以上（先手を入れ替えた組を 3 組以上）。
#             PAIR_SCENARIOS=<場面 …> で絞れる。時間の前に場面ごとに表示の照合（BX-353。CompareRunMain check と chrome-check.js。矩形と升の色）
#             を 1 回ずつ走らせ、CHECK の行を同じ pair.jsonl に溜める（画面写しは pair-png/）。照合が違う場面は pair.md で比べない。
#             PAIR_CHECK=0 で照合を飛ばす（その場面は「未判定」になる）。
#             CORE_JVM="-XX:ActiveProcessorCount=2 -Xmx512m" で :core の JVM を絞れる（Chrome 側は絞らない。記録の env に残る）
#             CORE_JVM="-Dpair.warmup=8000" で :core の暖機を延ばす（既定は 600 フレーム。JIT のコンパイルが落ち着いた後の値。BX-355）
#             PAIR_CPU=all で GL の全場面に CPU 描画の写し（…/cpu。Chrome は --disable-gpu）を足す（低性能 PC で CPU・GPU の両方を測る。
#             docs/LOW_END_PC_MEASUREMENT.html。core/src/benchmark/other_engines/lowend-measure.ps1 が使う）
#   rss     : プロセスのメモリ（決定 BG の ④）。文書ごとに :core の JVM（RssProbeMain・GL・実書体）と Chrome の全プロセスを交互に測る（rss.js）。
#             JAVA_BIN=<java>（既定は PATH の java。単体アプリの推奨の JDK 25 で測る）
#
# クラスパスは出力ディレクトリの snap/ へ複製してから使う（計測中に core/build が作り直されても影響を受けない）。
set -u
OUT="${1:?出力ディレクトリ}"; shift
STAGES="${*:-threads font real}"
REPS="${REPS:-3}"
FONT="${FONT:-Arial}"
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../../../.." && pwd)"
mkdir -p "$OUT"
cd "$ROOT"

if [ ! -f "$OUT/snap/cp.txt" ]; then
  rm -rf "$OUT/snap"; mkdir -p "$OUT/snap"
  CP=""; i=0
  while IFS= read -r line; do
    line="${line%$'\r'}"; [ -z "$line" ] && continue
    u="$(cygpath -u "$line" 2>/dev/null || echo "$line")"; i=$((i+1))
    if [ -d "$u" ]; then cp -r "$u" "$OUT/snap/d$i"; t="$OUT/snap/d$i"; else cp "$u" "$OUT/snap/"; t="$OUT/snap/$(basename "$u")"; fi
    CP="$CP;$(cygpath -w "$t" 2>/dev/null || echo "$t")"
  done < core/build/profile-classpath.txt
  echo "${CP#;}" > "$OUT/snap/cp.txt"
fi
CP="$(cat "$OUT/snap/cp.txt")"
MAIN=io.github.bulixengine.benchmark.stage_profiling.FineProfileMain

# fine <ログ> <タグ> <JVM 引数...> -- <シナリオ 文書 フレーム数 バックエンド>
fine() {
  local log="$1" tag="$2"; shift 2
  local jvm=(); while [ "$1" != "--" ]; do jvm+=("$1"); shift; done; shift
  java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 "${jvm[@]}" -cp "$CP" $MAIN "$@" 2>&1 \
    | grep -E "^(RESULT|DOM|THREADS|FONT|GPUCOVERAGE)" | sed "s/^/[$tag] /" >> "$log"
}
frames() { case "$1" in fontsize|child|inherited|open) echo 400;; *) echo 1500;; esac; }

# BX-116 の行（簡易書体と実書体の :core の差を見る行）: 文書:シナリオ,…:バックエンド
A2_ROWS="varied-list-2000:inherited,child,fontsize,scroll,resizeexact:gl large-list:hover,style:gl large-list-2000:text,hover,scroll,child,fontsize,resizeexact:gl showcase:scroll,hover,text,style,open,resizeexact:gl showcase:hover:cpu"
RSS_DOCS="${RSS_DOCS:-showcase large-list-2000 varied-list-2000 voidwave.html}"
REAL_DOCS="surface_test.html voidwave.html animation_test.html media_test.html machine_ui.html"
REAL_SCENS="hover scroll text open"

for stage in $STAGES; do
  case "$stage" in
    threads)
      : > "$OUT/threads.log"
      for rep in $(seq 1 "$REPS"); do for doc in varied-list-2000 large-list-2000; do for n in 1 2 4 8 default; do
        if [ "$n" = default ]; then fine "$OUT/threads.log" "rep=$rep threads=default" -- fontsize "$doc" 400 gl
        else fine "$OUT/threads.log" "rep=$rep threads=$n" "-Dbulix.threads=$n" -- fontsize "$doc" 400 gl; fi
      done; done; done ;;
    font)
      : > "$OUT/font.log"
      for rep in $(seq 1 "$REPS"); do for row in $A2_ROWS; do
        doc="${row%%:*}"; rest="${row#*:}"; scs="${rest%%:*}"; be="${rest#*:}"
        for sc in ${scs//,/ }; do
          fine "$OUT/font.log" "rep=$rep font=fallback" -- "$sc" "$doc" "$(frames "$sc")" "$be"
          fine "$OUT/font.log" "rep=$rep font=$FONT" "-Dprofile.font=$FONT" -- "$sc" "$doc" "$(frames "$sc")" "$be"
        done
      done; done ;;
    real)
      : > "$OUT/real.log"
      for rep in $(seq 1 "$REPS"); do for doc in $REAL_DOCS; do for sc in $REAL_SCENS; do
        fine "$OUT/real.log" "rep=$rep font=$FONT" "-Dprofile.font=$FONT" -- "$sc" "$doc" "$(frames "$sc")" gl
      done; done; done ;;
    pair)
      [ "$REPS" -ge 3 ] || { echo "pair は REPS >= 3（先手を入れ替えた組を 3 組以上）" >&2; exit 2; }
      EXP="$OUT/pair-export"; EXPW="$(cygpath -w "$EXP" 2>/dev/null || echo "$EXP")"
      java -Dfile.encoding=UTF-8 -cp "$CP" io.github.bulixengine.benchmark.engine_comparison.CompareRunMain export "$EXPW"
      SCENARIOS="${PAIR_SCENARIOS:-$(java -cp "$CP" io.github.bulixengine.benchmark.engine_comparison.CompareRunMain list | tr -d '\r')}"
      : > "$OUT/pair.jsonl"
      PNG="$OUT/pair-png"; PNGW="$(cygpath -w "$PNG" 2>/dev/null || echo "$PNG")"
      if [ "${PAIR_CHECK:-1}" != 0 ]; then
        for sc in $SCENARIOS; do
          java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "$CP" io.github.bulixengine.benchmark.engine_comparison.CompareRunMain check "$sc" "$PNGW" 2>>"$OUT/pair-err.log" | grep '^CHECK ' >> "$OUT/pair.jsonl"
          node "$HERE/chrome-check.js" "$EXPW" "$sc" "$PNGW" 2>>"$OUT/pair-err.log" | grep '^CHECK ' >> "$OUT/pair.jsonl"
        done
        echo "pair check done: $(date +%H:%M:%S)" >> "$OUT/progress.txt"
      fi
      for rep in $(seq 1 "$REPS"); do
        for sc in $SCENARIOS; do
          if [ $((rep % 2)) = 1 ]; then sides="core chrome"; else sides="chrome core"; fi   # 偶数の反復は Chrome が先
          order=0
          for side in $sides; do
            if [ "$side" = core ]; then
              # shellcheck disable=SC2086
              java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 ${CORE_JVM:-} -cp "$CP" io.github.bulixengine.benchmark.engine_comparison.CompareRunMain core "$sc" "$rep" "$order" 2>>"$OUT/pair-err.log" | grep '^TRIAL ' >> "$OUT/pair.jsonl"
            else
              node "$HERE/chrome-trial.js" "$EXPW" "$sc" "$rep" "$order" 2>>"$OUT/pair-err.log" | grep '^TRIAL ' >> "$OUT/pair.jsonl"
            fi
            order=$((order + 1))
          done
        done
        echo "pair rep $rep done: $(date +%H:%M:%S)" >> "$OUT/progress.txt"
      done
      java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -cp "$CP" io.github.bulixengine.benchmark.engine_comparison.CompareRunMain summary "$(cygpath -w "$OUT/pair.jsonl" 2>/dev/null || echo "$OUT/pair.jsonl")" "$(cygpath -w "$OUT/pair.md" 2>/dev/null || echo "$OUT/pair.md")" > /dev/null ;;
    rss)
      [ -f "$OUT/varied-list-2000.html" ] || java -Dfile.encoding=UTF-8 -cp "$CP" io.github.bulixengine.benchmark.workloads.Workloads varied-list-2000 "$OUT/varied-list-2000.html"
      VARIED_FILE="$OUT/varied-list-2000.html" BENCH_FONT="$FONT" CORE_CP="$CP" REPS="$REPS" node "$HERE/rss.js" $RSS_DOCS > "$OUT/rss.log" 2>>"$OUT/rss-err.log" ;;
  esac
  echo "stage $stage done: $(date +%H:%M:%S)" >> "$OUT/progress.txt"
done
echo "all done" >> "$OUT/progress.txt"
