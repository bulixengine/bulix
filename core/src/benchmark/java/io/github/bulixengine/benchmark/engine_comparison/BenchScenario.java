package io.github.bulixengine.benchmark.engine_comparison;

import io.github.bulixengine.benchmark.workloads.Workloads;
import java.util.List;

/**
 * 本エンジンと Chrome で同じ仕事を測る 1 つの場面（計画書 BX-331）。文書・寸法・倍率・入力の列・計測の窓の長さはここだけで決め、
 * Chrome 側（{@code core/src/benchmark/other_engines/chrome-trial.js}）は {@link BenchScenarios#exportJson} が書いた写しを読む。
 *
 * <p>入力の列は周期を持つ値の表で、計測の窓の {@code k} 番目（0 始まり。暖機は負の番号）に {@code k mod 表の長さ} の値を当てる。
 * 暖機の長さが両側で違っても（JIT の要る本エンジンは長く、Chrome は短い）、窓の中の列は同じになる。
 *
 * <p>対象の要素は CSS セレクタで書く。{@code "sel@n"} は {@code querySelectorAll(sel)[n]}、空文字は文書のスクロールする要素
 * （{@code document.scrollingElement}）。
 *
 * @param id          場面の名前（{@code 文書/種類/描画器}。倍率が 1 でなければ末尾に {@code @倍率}）
 * @param doc         文書の名前（{@link Workloads#html}）
 * @param input       入力の種類
 * @param backend     本エンジンの描画器（Chrome は {@code CPU} なら {@code --disable-gpu}）
 * @param width       ビューポートの幅（CSS px）
 * @param height      ビューポートの高さ（CSS px）
 * @param dpr         装置の画素比
 * @param frames      計測の窓のフレーム数（{@code OPEN} は開く回数）
 * @param coreWarmup  本エンジンの暖機のフレーム数
 * @param chromeWarmup Chrome の暖機のフレーム数
 * @param targets     入力の対象のセレクタ（種類ごとの意味は {@link Input}）
 * @param probe       終わりに矩形を読む要素のセレクタ（両側の配置の食い違いの検出）
 * @param values      入力の値の周期表（文字・属性の値・スクロールの位置・ホイールの目盛り）
 * @param extraCss    文書の最初の {@code </style>} の前に足す規則（両側に同じ文字列。内容の要約に入る）
 * @param check       表示の照合（BX-353。時間の試行とは別の走りで、同じ入力の列の途中の矩形と画素を両側で比べる）
 */
public record BenchScenario(String id, String doc, Input input, Backend backend, int width, int height, float dpr,
                            int frames, int coreWarmup, int chromeWarmup, List<String> targets, String probe,
                            List<String> values, String extraCss, Check check) {

    /**
     * 表示の照合の定義（BX-353）。時間を測らない別の走りで、入力の列を窓の始めから {@link #frames} 回当て、{@link #at} の番号のフレームの後に
     * {@link #rects} の要素の矩形と、ビューポートを {@link #CELL_PX} の升に分けた各升の平均の色を両側で記録する。アニメーションは両側とも
     * フレームの番号 × 16 ms の時刻で止めて読む（Chrome は Web Animations の {@code currentTime}、本エンジンはビューの時計）。
     *
     * <p>許す範囲は場面ごとに書く: 矩形の各辺の差が {@link #rectPx} 以下、升の色の差（3 つの色の差の最大）が {@link #cellLevel} を超える升の
     * 割合が {@link #cellShare} 以下。書体の描き方（ヒンティング・副画素）の差は升の平均でならされる。</p>
     *
     * @param rects     矩形を読む要素のセレクタ（{@code sel@n} 可）
     * @param frames    照合の走りで当てる入力の数（フレーム数）
     * @param at        記録するフレームの番号（0 始まり、昇順、{@code frames} 未満）
     * @param rectPx    矩形の差の許容（CSS px）
     * @param cellLevel 升の色の差の閾値（0〜255）
     * @param cellShare 閾値を超えてよい升の割合（0〜1）
     */
    public record Check(List<String> rects, int frames, List<Integer> at, float rectPx, int cellLevel, double cellShare) {
        /** 升の一辺（CSS px）。 */
        public static final int CELL_PX = 20;

        public Check {
            rects = List.copyOf(rects);
            at = List.copyOf(at);
            if (rects.isEmpty() || frames <= 0 || at.isEmpty()) throw new IllegalArgumentException("照合の定義が空");
            for (int i = 0; i < at.size(); i++) {
                if (at.get(i) < 0 || at.get(i) >= frames || (i > 0 && at.get(i) <= at.get(i - 1))) throw new IllegalArgumentException("照合の番号: " + at);
            }
            if (!(rectPx >= 0) || cellLevel < 0 || cellLevel > 255 || !(cellShare >= 0 && cellShare <= 1)) throw new IllegalArgumentException("許容");
        }

        /** 許容だけを替えた写し。 */
        public Check tolerate(float rectPx, int cellLevel, double cellShare) {
            return new Check(rects, frames, at, rectPx, cellLevel, cellShare);
        }
    }

    /**
     * ホイールの 1 目盛りで動く量（CSS px）。Chrome の {@code deltaY} に渡し、本エンジンは 1 目盛りでこの量をすぐに動かす（BX-313K ①。headless の
     * Chrome は CDP のホイールを減速せず、届いてから 2 フレーム後に 1 度で動かす。本エンジンの窓のホイールの減速〈{@code ScrollInput#glide}〉で
     * 比べると、本エンジンだけが減速の途中のフレームを描き、窓の中の移動量も減速が向きを変える所で 1,796px と Chrome の 2,000px に違った）。
     */
    public static final int WHEEL_NOTCH_PX = 40;
    /** ホイールを回す間隔（フレーム）。 */
    public static final int WHEEL_EVERY = 6;
    /** ホイールの窓の後、スクロールが止まるのを待つ最大のフレーム数（計測しない。Chrome は入力が届くまで、本エンジンは描き終えるまで）。 */
    public static final int WHEEL_SETTLE_FRAMES = 120;
    /** {@link Input#CHILD} の値: 前に入れる子の深い写しを足す。 */
    public static final String CLONE = "clone";

    /** 入力の種類。両側で同じ規則で値を当てる。 */
    public enum Input {
        /** 何もしない（CSS のアニメーションだけが進む）。 */
        IDLE,
        /** ポインタを {@code targets[k mod 2]} の中心へ動かす（両側とも本物のポインタの入力。:hover は祖先にも掛かる）。 */
        HOVER,
        /** {@code targets[0]} の {@code scrollTop} を {@code values[k]} にする（毎フレームの直接のスクロール）。 */
        SCROLL,
        /** {@code k mod WHEEL_EVERY == 0} のフレームで、{@code targets[0]} の中心でホイールを {@code values[k / WHEEL_EVERY]} 目盛り回す（正は下へ。両側とも減速せずに 1 目盛り {@link #WHEEL_NOTCH_PX} ずつ動かす）。 */
        WHEEL,
        /** {@code targets[0]} の最初の文字の節を {@code values[k]} にする。 */
        TEXT,
        /** {@code targets[0]} の {@code style} 属性を {@code values[k]} にする。 */
        STYLE,
        /**
         * 偶数の {@code k} で {@code targets[0]} の中の {@code targets[1]} の前に子を足し、奇数の {@code k} で外す。足す子は、値の表が空なら
         * 文字だけの {@code <li>}、{@code ["clone"]} なら {@code targets[1]} の深い写し（{@code id} を外す。表の行・grid と flex の項目）。
         */
        CHILD,
        /** ビューポートの幅を {@code width - (k & 1)} にする（Chrome は同じ大きさの iframe の幅を変える）。 */
        RESIZE,
        /**
         * CSSOM の問い（BX-353。計画書 BX-352 の負荷）: {@code targets[0]} の {@code scrollTop} を {@code values[k]} にし、すぐに {@code targets[1]} の
         * {@code getBoundingClientRect()} を読む（未反映の変更を組んでから答える）。両側ともこの 2 つの呼び出しの実時間を {@code query} の区間に記録する。
         */
        QUERY,
        /** 文書を開く（解析から最初のフレームの送出まで）。プロセスの最初の 1 回をコールド、暖機の後の {@code frames} 回を定常として分ける。 */
        OPEN
    }

    /** 本エンジンの描画器。 */
    public enum Backend { CPU, GL }

    public BenchScenario {
        targets = List.copyOf(targets);
        values = List.copyOf(values);
        if (frames <= 0 || coreWarmup < 0 || chromeWarmup < 0) throw new IllegalArgumentException("フレーム数: " + id);
        if (check == null) throw new IllegalArgumentException("表示の照合が無い: " + id);
        if (input == Input.OPEN && !check.at().equals(List.of(0))) throw new IllegalArgumentException(id + ": 開く場面の照合は最初のフレームだけ");
        switch (input) {
            case HOVER -> require(targets.size() == 2, id, "HOVER は対象 2 つ");
            case SCROLL -> require(targets.size() == 1 && !values.isEmpty(), id, "スクロールは対象 1 つと値の表");
            case WHEEL -> {
                // 減速の目標は前の目標から積むので、暖機の目盛りの数が両側で違うと終わりの位置が違う。周期の和を 0 にし、
                // 暖機を周期の倍数にして、暖機が位置に残らないようにする（最初の目盛りは下向きで、上端で切られない）
                require(targets.size() == 1 && !values.isEmpty(), id, "スクロールは対象 1 つと値の表");
                int period = WHEEL_EVERY * values.size(), sum = 0;
                for (String v : values) sum += Integer.parseInt(v);
                require(sum == 0 && Integer.parseInt(values.get(0)) > 0, id, "ホイールの周期の和は 0、最初は下向き");
                require(coreWarmup % period == 0 && chromeWarmup % period == 0, id, "ホイールの暖機は周期 " + period + " の倍数");
            }
            case TEXT, STYLE -> require(targets.size() == 1 && !values.isEmpty(), id, "対象 1 つと値の表");
            case CHILD -> require(targets.size() == 2 && (values.isEmpty() || values.equals(List.of(CLONE))), id, "CHILD は親と前に入れる子（値は空か clone）");
            case QUERY -> require(targets.size() == 2 && !values.isEmpty(), id, "問いはスクロールする箱・矩形を読む要素と位置の表");
            default -> { }
        }
    }

    private static void require(boolean ok, String id, String what) {
        if (!ok) throw new IllegalArgumentException(id + ": " + what);
    }

    /** 名前の種類の部分（{@code 文書/種類/描画器} の真ん中）を {@code kind} に替えた写し（同じ入力の種類で別の場面: 継承する色・文字の大きさ）。 */
    public BenchScenario renamed(String kind) {
        String[] parts = id.split("/", 3);
        return new BenchScenario(parts[0] + "/" + kind + "/" + parts[2], doc, input, backend, width, height, dpr, frames, coreWarmup, chromeWarmup,
                targets, probe, values, extraCss, check);
    }

    /**
     * CPU 描画の写し（{@code 文書/種類/gl…} → {@code 文書/種類/cpu…}。Chrome は {@code --disable-gpu}）。低性能 PC で全ての場面を CPU・GPU の
     * 両方で測る（BX-353。{@link BenchScenarios#withCpuCopies}）。
     */
    public BenchScenario onCpu() {
        if (backend != Backend.GL) throw new IllegalStateException(id + " は GL の場面ではない");
        String[] parts = id.split("/", 3);
        return new BenchScenario(parts[0] + "/" + parts[1] + "/cpu" + parts[2].substring(2), doc, input, Backend.CPU, width, height, dpr, frames,
                coreWarmup, chromeWarmup, targets, probe, values, extraCss, check);
    }

    /** 照合の定義だけを替えた写し。 */
    public BenchScenario withCheck(Check c) {
        return new BenchScenario(id, doc, input, backend, width, height, dpr, frames, coreWarmup, chromeWarmup, targets, probe, values, extraCss, c);
    }

    /** 窓の長さ・暖機だけを替えた写し（試験で窓を短くする）。 */
    public BenchScenario withFrames(int frames, int coreWarmup, int chromeWarmup) {
        return new BenchScenario(id, doc, input, backend, width, height, dpr, frames, coreWarmup, chromeWarmup, targets, probe, values, extraCss, check);
    }

    /**
     * 本エンジンの暖機を {@code warmup} フレームにした写し（JIT のコンパイルが落ち着いた後の値を見る。BX-355）。ホイールは入力の周期の倍数に切り上げ、
     * 開く場面はフレームで数えないので変えない。
     */
    public BenchScenario warmedUp(int warmup) {
        if (input == Input.OPEN) return this;
        int period = input == Input.WHEEL ? WHEEL_EVERY * values.size() : 1;
        return withFrames(frames, (warmup + period - 1) / period * period, chromeWarmup);
    }

    /** {@code n} 回の入力の後にページから見えるビューポートの幅（幅を変える場面は最後の入力の幅）。 */
    public int viewWidthAfter(int n) {
        return input == Input.RESIZE && n > 0 ? width - ((n - 1) & 1) : width;
    }

    /** スクロールの位置を動かす入力か（直接のスクロール・ホイール・問い）。 */
    public boolean scrolls() {
        return input == Input.SCROLL || input == Input.WHEEL || input == Input.QUERY;
    }

    /** 窓の {@code k} 番目（暖機は負）の値。 */
    public String valueAt(int k) {
        return values.get(Math.floorMod(k, values.size()));
    }

    /** {@link Input#WHEEL} で {@code k} 番目のフレームに回す目盛り（回さないフレームは 0）。 */
    public int notchesAt(int k) {
        if (input != Input.WHEEL || Math.floorMod(k, WHEEL_EVERY) != 0) return 0;
        return Integer.parseInt(values.get(Math.floorMod(Math.floorDiv(k, WHEEL_EVERY), values.size())));
    }

    /** 窓の中で入力を当てる回数（両側の記録の {@code inputs} と同じ数になるべき値）。 */
    public int expectedInputs() {
        return switch (input) {
            case IDLE -> 0;
            case WHEEL -> {
                int n = 0;
                for (int k = 0; k < frames; k++) if (notchesAt(k) != 0) n++;
                yield n;
            }
            default -> frames;
        };
    }

    /** 窓の最後に {@link Input#SCROLL}・{@link Input#QUERY} が置く位置（はみ出しで切られる前）。{@link Input#WHEEL} は全目盛りの和に 1 目盛りの量を掛けた位置。 */
    public float expectedScrollTarget() {
        return switch (input) {
            case SCROLL, QUERY -> Float.parseFloat(valueAt(frames - 1));
            case WHEEL -> {
                long sum = 0; // 暖機は周期の倍数で、周期の目盛りの和は 0（構築で確かめる）なので、窓の分だけを積む
                for (int k = 0; k < frames; k++) sum += notchesAt(k);
                yield sum * WHEEL_NOTCH_PX;
            }
            default -> Float.NaN;
        };
    }

    /** 記録の {@code backend} の欄に書く名前（Chrome 側は {@code soft} / {@code gpu}）。 */
    public String chromeMode() {
        return backend == Backend.CPU ? "soft" : "gpu";
    }
}
