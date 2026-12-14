package com.nishiyu.enderframelib.bench;

import java.util.List;

/**
 * 本エンジンと Chrome で同じ仕事を測る 1 つの場面（計画書 M6g-0）。文書・寸法・倍率・入力の列・計測の窓の長さはここだけで決め、
 * Chrome 側（{@code core/src/bench-crossengine/chrome-trial.js}）は {@link BenchScenarios#exportJson} が書いた写しを読む。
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
 */
public record BenchScenario(String id, String doc, Input input, Backend backend, int width, int height, float dpr,
                            int frames, int coreWarmup, int chromeWarmup, List<String> targets, String probe,
                            List<String> values, String extraCss) {

    /**
     * ホイールの 1 目盛りで動く量（CSS px）。Chrome の {@code deltaY} に渡し、本エンジンは 1 目盛りでこの量をすぐに動かす（M9-2K ①。headless の
     * Chrome は CDP のホイールを減速せず、届いてから 2 フレーム後に 1 度で動かす。本エンジンの窓のホイールの減速〈{@code ScrollInput#glide}〉で
     * 比べると、本エンジンだけが減速の途中のフレームを描き、窓の中の移動量も減速が向きを変える所で 1,796px と Chrome の 2,000px に違った）。
     */
    public static final int WHEEL_NOTCH_PX = 40;
    /** ホイールを回す間隔（フレーム）。 */
    public static final int WHEEL_EVERY = 6;
    /** ホイールの窓の後、スクロールが止まるのを待つ最大のフレーム数（計測しない。Chrome は入力が届くまで、本エンジンは描き終えるまで）。 */
    public static final int WHEEL_SETTLE_FRAMES = 120;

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
        /** 偶数の {@code k} で {@code targets[0]} の中の {@code targets[1]} の前に {@code <li>} を足し、奇数の {@code k} で外す。 */
        CHILD,
        /** ビューポートの幅を {@code width - (k & 1)} にする（Chrome は同じ大きさの iframe の幅を変える）。 */
        RESIZE,
        /** 文書を開く（解析から最初のフレームの送出まで）。プロセスの最初の 1 回をコールド、暖機の後の {@code frames} 回を定常として分ける。 */
        OPEN
    }

    /** 本エンジンの描画器。 */
    public enum Backend { CPU, GL }

    public BenchScenario {
        targets = List.copyOf(targets);
        values = List.copyOf(values);
        if (frames <= 0 || coreWarmup < 0 || chromeWarmup < 0) throw new IllegalArgumentException("フレーム数: " + id);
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
            case CHILD -> require(targets.size() == 2, id, "CHILD は親と前に入れる子");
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
                targets, probe, values, extraCss);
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

    /** 窓の最後に {@link Input#SCROLL} が置く位置（はみ出しで切られる前）。{@link Input#WHEEL} は全目盛りの和に 1 目盛りの量を掛けた位置。 */
    public float expectedScrollTarget() {
        return switch (input) {
            case SCROLL -> Float.parseFloat(valueAt(frames - 1));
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
