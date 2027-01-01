package io.github.bulixengine.benchmark.engine_comparison;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 1 回の試行の記録（計画書 BX-331）。本エンジン（{@link CoreTrial}）と Chrome（{@code chrome-trial.js}）が同じ形の JSON を 1 行で書き、
 * {@link PairSummary} が読む。欄を足すときは両側を同時に直す（{@code BenchScenariosTest} が欄の名前を照合する）。
 *
 * <p>時間の区間（{@link Segment}）は名前と「何から何まで」を表す {@link Segment#kind} を持つ。比は両側で名前と kind が同じ区間だけで取る。
 * 取れない区間は {@link #missing} に理由を書き、比較から外す（例: 窓なしの本エンジンは提示の完了を取れない）。
 */
public final class TrialRecord {
    /**
     * 記録の版。2（BX-353）: 寸法と倍率はページから見える値（{@code innerWidth}・{@code innerHeight}・{@code devicePixelRatio}）、
     * 反映された入力の数（{@link Work#reflected}）、問いの区間、Chrome の重ねるスクロールバー。版 1 の記録とは混ぜない（{@link PairSummary} が外す）。
     */
    public static final int SCHEMA = 2;

    /** 記録の版（{@link #SCHEMA}）。 */
    public int schema = SCHEMA;
    /** {@code core} か {@code chrome}。 */
    public String side;
    /** 場面の名前（{@link BenchScenario#id}）。 */
    public String scenario;
    /** 反復の番号（1 始まり。同じ番号の core と chrome が 1 組）。 */
    public int rep;
    /** 組の中で何番目に走ったか（0 が先手）。反復ごとに先手を入れ替える。 */
    public int order;
    public Env env = new Env();
    public Work work = new Work();
    /** 区間の名前 → 統計。 */
    public Map<String, Segment> segments = new LinkedHashMap<>();
    /** 取れなかった区間の名前 → 理由。 */
    public Map<String, String> missing = new LinkedHashMap<>();
    /** 間に合わなかったフレーム（定義は {@link #missedRule}）。 */
    public int missed;
    public String missedRule = "";
    public Gc gc = new Gc();
    /** 確保量（本エンジンだけ。Chrome は取れないので null）。 */
    public Alloc alloc;

    /** 実行した環境。 */
    public static final class Env {
        public String os = "";
        public String cpu = "";
        public int logicalCpus;
        /** 本エンジンは JVM の版と最大ヒープ、Chrome はブラウザの版。 */
        public String runtime = "";
        public String gpu = "";
        public String date = "";
        /** 計測に効く起動の指定（本エンジンは JVM の引数、Chrome は起動のフラグ）。 */
        public String flags = "";
    }

    /** 両側で同じ仕事をしたかを照合するための値。 */
    public static final class Work {
        public String docHash = "";
        /** ページから見えるビューポートの幅・高さ（CSS px。{@code innerWidth}・{@code innerHeight}）と倍率（{@code devicePixelRatio}）。場面の定義とも照合する。 */
        public int width;
        public int height;
        public float dpr;
        /** 強制した書体と、実際に解決した書体（照合は強制した側だけ。解決は参考）。 */
        public String font = "";
        public String fontResolved = "";
        public String input = "";
        public String backend = "";
        public int warmup;
        /** 窓のフレーム数（OPEN は開いた回数）。 */
        public int frames;
        /** 窓の中で当てた入力の数。 */
        public int inputs;
        /**
         * 反映された入力の数（BX-353）: 窓の各フレームの後に読んだ入力の結果（hover の対象・位置・文字・属性・子の数・幅）が、前のフレームの後と
         * 違った回数。入力がまとめられたり届かなかったりすると減る。数えない場面（何もしない）は -1。
         */
        public int reflected = -1;
        /** 窓の中で新しいフレームを送り出した数。 */
        public int updated;
        /** 入力を当てたのに新しいフレームを送り出さなかった数（描画の省略・画面外だけの変化）。 */
        public int skipped;
        /** スクロールの場面の、窓の終わりの位置（ホイールは減速が止まった後）と窓の中で動いた量。他の場面は NaN。 */
        public float scrollFinal = Float.NaN;
        public float scrollTravel = Float.NaN;
        /** 終わりの状態の要約（HOVER: 最後の対象が :hover か・CHILD: 親の子の数・RESIZE: 最後の幅）。 */
        public String endState = "";
        /** 終わりに読んだ見本の要素の矩形 {x, y, w, h}（CSS px）。 */
        public float[] probe = new float[0];
        /**
         * 描いたフレームあたりの解き直した数の中央値（BX-349。照合には使わず、両側の仕事の量を照らす）。本エンジンは解き直した節（要素と
         * 文字の節）、Chrome は {@code UpdateLayoutTree} の {@code elementCount} の和。取れなければ NaN。
         */
        public double styleNodes = Double.NaN;
        /**
         * 描いたフレームあたりの組み直した数の中央値（BX-349）。本エンジンは整形の記憶が外れて組んだ箱、Chrome は {@code Layout} の
         * {@code dirtyObjects}（組み直しの印が付いた LayoutObject。印の無い子を制約の変化で組み直した分は数えないので、本エンジンの数より狭い）の和。
         * 取れなければ NaN。
         */
        public double layoutBoxes = Double.NaN;
    }

    /** 1 つの区間の統計（ミリ秒）。{@code cpu} のように平均だけを持つ区間は百分位を NaN にする。 */
    public static final class Segment {
        public String kind = "";
        public int n;
        public double mean = Double.NaN;
        public double p50 = Double.NaN;
        public double p95 = Double.NaN;
        public double p99 = Double.NaN;
        public double max = Double.NaN;

        public Segment() { }

        /** 標本 {@code ms}（並べ替えない写しを取る）から作る。空なら n = 0。 */
        public static Segment of(String kind, double[] ms, int count) {
            Segment s = new Segment();
            s.kind = kind;
            s.n = count;
            if (count == 0) return s;
            double[] sorted = Arrays.copyOf(ms, count);
            Arrays.sort(sorted);
            double sum = 0;
            for (double v : sorted) sum += v;
            s.mean = sum / count;
            s.p50 = percentile(sorted, 0.50);
            s.p95 = percentile(sorted, 0.95);
            s.p99 = percentile(sorted, 0.99);
            s.max = sorted[count - 1];
            return s;
        }

        /** 平均だけの区間。 */
        public static Segment meanOnly(String kind, double mean, int n) {
            Segment s = new Segment();
            s.kind = kind;
            s.n = n;
            s.mean = mean;
            return s;
        }

        /** 最も近い順位の百分位（Chrome 側の {@code chrome-trial.js} の {@code pct} と同じ式）。 */
        static double percentile(double[] sorted, double q) {
            int i = (int) Math.ceil(q * sorted.length) - 1;
            return sorted[Math.max(0, Math.min(sorted.length - 1, i))];
        }
    }

    /** 窓の中の GC の停止（本エンジンは JVM の通知、Chrome は描画プロセスの V8 の GC の区間）。 */
    public static final class Gc {
        public int count;
        public double totalMs;
        public double maxMs;
    }

    /** 1 フレームの確保量（バイト）。呼び出しスレッドと、ワーカーを含むプロセスの全スレッド。 */
    public static final class Alloc {
        public long callerBytesPerFrame;
        public long allThreadsBytesPerFrame;
    }

    /** 区間の名前と、両側で揃える「何から何まで」の定義。 */
    public static final class Kinds {
        private Kinds() { }

        /**
         * 1 フレームの始まり（入力を当てる直前）から描く命令を出し終えるまで。本エンジンは窓なしで描く期限を待たない。Chrome は同じ端点を
         * {@link #TO_SUBMIT_AT_DEADLINE} で書く（主スレッドの更新を次の描く期限まで待つので比べない）。
         */
        public static final String TO_SUBMIT = "wall:frame-begin->draw-issued";
        /** Chrome の {@link #TO_SUBMIT}: BeginImplFrame からスワップの開始まで。描く期限（vsync）までの待ちを含む。 */
        public static final String TO_SUBMIT_AT_DEADLINE = "wall:frame-begin->draw-issued@vsync-deadline";
        /** 同期のスタイルとレイアウト（本エンジンは箱の木とレイアウトの段、Chrome は RunStyleAndLayoutLifecyclePhases）。 */
        public static final String STYLE_LAYOUT = "wall:style+layout";
        /** 描く段（本エンジンは描画器の呼び出し、Chrome は viz の Display::DrawAndSwap）。 */
        public static final String DRAW = "wall:draw";
        /** GPU の実行時間（本エンジンは GL のタイマークエリ）。 */
        public static final String GPU = "gpu:exec";
        /** 1 フレームの始まりから画面への提示まで。 */
        public static final String TO_PRESENT = "wall:frame-begin->presented";
        /** 入力（ポインタ・ホイール）の発生から提示まで。 */
        public static final String INPUT_TO_PRESENT = "wall:input->presented";
        /** プロセスの全スレッドの CPU 時間の窓の和 ÷ フレーム数（Chrome は描画と GPU のプロセスの最上位のタスクの CPU 時間）。 */
        public static final String CPU = "cpu:all-threads/frame";
        /** 文書の解析の開始から最初のフレームの描く命令を出し終えるまで。 */
        public static final String OPEN = "wall:parse->first-frame-issued";
        /** {@code scrollTop} の設定と {@code getBoundingClientRect()} の 2 つの呼び出し（{@link BenchScenario.Input#QUERY}）。 */
        public static final String QUERY = "wall:cssom-query";
    }

    /** 区間の名前。 */
    public static final class Names {
        private Names() { }

        public static final String TO_SUBMIT = "toSubmit";
        public static final String STYLE_LAYOUT = "styleLayout";
        public static final String DRAW = "draw";
        public static final String GPU = "gpu";
        public static final String TO_PRESENT = "toPresent";
        public static final String INPUT_TO_PRESENT = "inputToPresent";
        public static final String CPU = "cpu";
        /** プロセスで最初に開いた 1 回（コールド）。 */
        public static final String COLD_OPEN = "coldOpen";
        /** 暖機の後に開いた回（定常）。 */
        public static final String OPEN = "open";
        /** CSSOM の問い。 */
        public static final String QUERY = "query";
    }

    private static final Gson GSON = new GsonBuilder().serializeSpecialFloatingPointValues().disableHtmlEscaping().create();

    /** 1 行の JSON。 */
    public String toJson() {
        return GSON.toJson(this);
    }

    /** 1 行の JSON から読む。 */
    public static TrialRecord parse(String line) {
        TrialRecord r = GSON.fromJson(line, TrialRecord.class);
        if (r.segments == null) r.segments = new LinkedHashMap<>();
        if (r.missing == null) r.missing = new LinkedHashMap<>();
        if (r.work == null) r.work = new Work();
        if (r.env == null) r.env = new Env();
        if (r.gc == null) r.gc = new Gc();
        return r;
    }
}
