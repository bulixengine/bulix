package io.github.bulixengine.core;
import io.github.bulixengine.core.l5_host.live_view.InvalidationLevel;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.TestDocuments;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipFile;

/**
 * Engine v3 メモリ・レイテンシ回帰ゲート（計画書 §3.1 段 BX-165）。
 *
 * <p>内部カウンタ（{@code memo*}）を一切参照せず、外から観測できる「保持ヒープ（MB）」と「交互 A/B 実行時間（ms）」のみを監視する。</p>
 * <p><b>latency は基準の仕事との比で判定する</b>（計画書 §1.6 決定 T。BX-173A）: 場面の子 JVM は場面を測る前に同じ JVM で
 * {@link ReferenceWork}（エンジンに依らない決まった計算）を測り、場面の 1 フレーム ÷ 基準の仕事 1 回の比を出す。基準の表の
 * {@code latency:*} の行は比と上限の比を持ち（絶対値の ms は記録の欄）、判定は比で毎回行う。セッションの差（±40%）は分子と
 * 分母に同じく掛かるので消える。</p>
 * <ul>
 *   <li>{@code ./gradlew :core:memoryAndLatencyGate}: 全再計算・差分シナリオのヒープ保持量・交互 A/B・latency の比を検査する。</li>
 *   <li>{@code ./gradlew :core:memoryAndLatencyGate -Pgate.update}: 現在の実測値で基準値ファイルを更新する。</li>
 *   <li>{@code ./gradlew :core:memoryAndLatencyGate -Pgate.base=HEAD~1}: 指定コミットと作業ツリーの交互 A/B 比較を行う。</li>
 *   <li>{@code -Pgate.stages}: latency の行ごとに 1 フレームの段の内訳（箱の木・レイアウト・シーン・描画）も出す（BX-173A の測り直し）。
 *       {@code -Pgate.backend=gl} は描画器を GL（見えない窓）にする。{@code -Pgate.categories} は 1 フレームの仕事の種類（走査・描き直す
 *       範囲・ラスタ・GPU の記録・GPU の API・段）の標本の割合を出す（{@link PaintSampleCategories}。BX-294）。どれも内訳を見るためのもので、
 *       判定には使わない。</li>
 * </ul>
 */
public final class MemoryAndLatencyGate {
    private MemoryAndLatencyGate() { }

    static final Path BASELINE = Path.of("core/src/test/resources/memory-latency-baseline.txt");
    static final int VIEWPORT_W = 800;
    static final int VIEWPORT_H = 600;
    private static final int AB_ROUNDS = 3;
    private static final double DEFAULT_HEAP_SLACK_PCT = 0.25;
    private static final double DEFAULT_HEAP_SLACK_MB = 2.0;
    private static final double DEFAULT_AB_MAX_REGRESSION_PCT = 10.0;
    private static final List<ZipFile> HELD_JARS = new ArrayList<>();

    /** 全再計算・差分のヒープ保持シナリオ: {doc, scenario}。 */
    static final String[][] HEAP_RUNS = {
            {"showcase", "open"},
            {"voidwave.html", "open"},
            {"large-list-2000", "open"},
            {"varied-list-2000", "open"},
            {"large-list-2000", "child"},
            {"varied-list-2000", "hover"},
            {"showcase", "text"},
            // 段組の入れ子（BX-309 ⑦）: 上から組む断片化（⑧〜⑪）で保持する断片の量を見る
            {"multicol-nested-400", "text"},
    };

    /**
     * BX-301 のゲート（計画書 §3.5d）: 動くページを CPU の描画器で層を保って描いた後の保持ヒープ（文書・ビュー・描画器。保つ層と段の画素を含む）。
     * 900×600 ではなくゲートの画面（800×600）。{@code demo-showcase-nobackdrop} はデモの showcase から {@code backdrop-filter} を外した版（あると
     * 層を保たない）。
     */
    static final String[][] HEAP_PIXEL_RUNS = {
            {"animation_test.html", "animate"},
            {"demo-showcase-nobackdrop", "animate"},
    };
    /** {@link #HEAP_PIXEL_RUNS} の描くフレームの数（16 ms ずつ時刻を進める）。 */
    private static final int PIXEL_FRAMES = 120;

    /**
     * BX-221 のゲート（計画書 §3.7・§4.1）: DOM・ビュー・箱の木・断片木の段の保持ヒープの合計（{@code V3HeapBreakdownMain} と同じ段の外し方）。
     * 上限は手で置く（BX-221 ②③ を見送った後の実測の 1.1 倍。{@code -Pgate.update} は基準の表の上限を保つ）。
     */
    static final String[][] HEAP_STAGE_RUNS = {
            {"varied-list-2000", "open"},
            {"large-list-2000", "open"},
    };

    /** 増分 vs 全再計算の交互 A/B シナリオ: {doc, scenario, warmup, frames, maxIncToFullRatio}。 */
    static final String[][] AB_INC_VS_FULL_RUNS = {
            {"showcase", "hover", "200", "300", "0.90"},
            {"showcase", "text", "200", "300", "0.98"},
            {"large-list-2000", "child", "100", "200", "1.05"},
            {"varied-list-2000", "hover", "100", "200", "0.60"},
            // 段組の中の 1 か所の編集（BX-309 ⑨）: 列に分ける仕事は中身の大きさに比例するが、段落の組み直し・シーンは編集した所だけ
            // 200 フレームの暖機では翻訳の途中を測り、同じコードが 0.13〜0.32 倍に散った（Windows は 1,000 でも途中。BX-390）。定常を測り、上限を締めた
            {"multicol-400", "text", "3000", "300", "0.15"},
            // 入れ子の段組の釣り合わせの器ごとの組み直し（NestedRows）は増分のフレームだけが通る。ゲートの JDK 21 では 200 フレームの暖機では
            // まだ翻訳されず、増分が全組みの 0.45 倍前後に見えた（定常は 0.13〜0.20 倍。JDK 25 は 200 でも定常）。暖機を延ばして定常を測り、
            // 上限は実測 0.18〜0.19 倍に合わせて 0.40 から締めた（BX-322）
            {"multicol-nested-400", "text", "1000", "300", "0.30"},
            // 文書の全体（ビューポート）のスクロール（BX-356）: 1 段 30px ずつ下へ。増分は見える帯だけを組み直す
            {"page-list-8000", "scroll", "40", "200", "1.00"},
    };

    /** 単独の基準時間計測シナリオ（git base 指定時は交互 A/B 対象）: {doc, scenario, warmup, frames}。 */
    static final String[][] LATENCY_RUNS = {
            {"showcase", "open", "60", "100"},
            {"showcase", "resizeexact", "150", "300"},
            {"voidwave.html", "open", "40", "60"},
            {"varied-list-2000", "fontsize", "40", "80"},
            // 継承する色の変更（BX-243）: body の color を毎フレーム替える。宣言が色に依らない子孫は継承する群だけを作り直す
            {"varied-list-2000", "inherited", "40", "80"},
            {"large-list-8000", "child", "40", "80"},
            // 連続スクロール（BX-227。描くフレームは見えるチャンクだけを組み、スクロールしたら組み直す）: 内側のコンテナと文書全体。
            // 1 段 30px ずつ下へ、32 行のチャンクの境目を何度もまたぐ。中央値と p99 を出す（旧版の子 JVM はこの場面を知らないので -Pgate.base の比較から外す）
            {"large-list-8000", "scroll", "40", "200"},
            {"page-list-8000", "scroll", "40", "200"},
            // 補間と切り抜きを持つカードの格子（2026-11-28。デモの CatalogApp の形）: 全てのカードが transition と overflow: hidden を持つ。
            // 宣言だけの補間でカリングが止まり、切り抜きのたびに保持層の範囲ができ、flex の 3,000 枚が 1 つのチャンクだった場面を固定する
            // （計画書 §1.4 の 13・§3.4 の BX-235・BX-236。BX-236 で large-list と同じフレーム数に戻した）
            {"card-grid-3000", "scroll", "40", "200"},
            {"page-card-grid-3000", "scroll", "40", "200"},
            // デモの CatalogApp で測った形（BX-237）: ポインタをカードの上に置いたままのスクロールと毎秒の書き換え（CardGridLive）
            {"card-grid-3000", "scrolllive", "60", "300"},
            // 変形と不透明度の補間だけが動くフレーム（BX-281）: 見える 24 枚のカードの遷移を 20 フレームごとに替え、間のフレームは論理の側が渡した
            // 錨の曲線を走査器がフレームの時刻で引くだけ（シーンは作り直さない）。描画まで含めた 1 フレーム
            {"card-grid-3000", "animate", "60", "300"},
            // 断片の挿入（BX-239）: 偶数のフレームで 1,000 個の子を持つ DocumentFragment を 1 回で挿入し（台帳・記録・無効化は 1 組）、
            // 奇数のフレームで 1 つずつ外す。1 フレームは 2 つの平均
            {"large-list-8000", "fragment", "40", "80"},
            // 兄弟の規則がある 1 万行の一覧の先頭近く（250 行目）の 1 個の挿入・削除（BX-265）: 台帳は親の 1 件で、箱の木が親の子を解き直す
            {"sibling-list-10000", "child", "40", "80"},
            // 台帳のあふれ（BX-289）: 8,000 行の一覧で、偶数のフレームに先頭の N 行へ class を足し、奇数のフレームで外す。1 行の書き換えは台帳に
            // 2 件（ATTR と STYLE）なので、2,000 行は 4,000 件で台帳に収まり（節ごとに解き直す）、2,100 行は 4,096 件を超えてあふれる（全ての節を
            // 解き直し、箱・断片・シーンは == で使い回す）。2 行の比が境目の費用
            {"class-list-8000", "class2000", "20", "40"},
            {"class-list-8000", "class2100", "20", "40"},
            {"class-list-32000", "class2000", "10", "20"},
            {"class-list-32000", "class2100", "10", "20"},
            // 文字の準備（BX-215）: 毎フレーム見える字を全て新しい大きさで塗る（純 Java の sfnt の読み・輪郭・縦の合わせ・塗り）
            {"glyph-text", "glyphsize", "40", "60"},
            // 段組（BX-309 ⑦）: 400 段落の 3 列の段組と、その中身を 2 列の段組に入れた入れ子。真ん中の段落の文字を毎フレーム替える（列の切れ目が動く）。
            // 上から組む断片化（BX-309 ⑧）の判定に使う
            {"multicol-400", "text", "40", "80"},
            {"multicol-nested-400", "text", "40", "80"},
    };

    /** 旧版の子 JVM が知らない場面（{@code -Pgate.base} の交互 A/B から外す）。 */
    private static final java.util.Set<String> NEW_SCENARIOS = java.util.Set.of("scroll", "scrolllive", "fragment", "inherited", "animate", "glyphsize");
    /** 旧版の子 JVM が知らない文書（{@code -Pgate.base} の交互 A/B から外す）。 */
    private static boolean newRow(String[] r) {
        return NEW_SCENARIOS.contains(r[1]) || r[0].startsWith("sibling-list-") || r[0].startsWith("class-list-") || r[0].startsWith("multicol-");
    }

    /** {@code fragment} の場面で 1 回に挿入する子の数。 */
    static final int FRAGMENT_CHILDREN = 1_000;
    /** 直前の子 JVM の時間の行（中央値と p99 の表示用）。 */
    private static String lastLatencyLine = "";

    record BaselineEntry(double valueMbOrMs, double maxAllowed) {}

    /** latency の 1 行: 場面の 1 フレーム（ms）・基準の仕事 1 回（ms）・その比（各ラウンドの比の中央値）。 */
    record LatencyResult(double ms, double refMs, double ratio) {}

    /** latency の子 JVM の 1 回: 場面の 1 フレームの平均（ms）と同じ JVM の基準の仕事（ms。旧版の子 JVM は出さないので NaN）。 */
    record LatencySample(double meanMs, double refMs) {}

    /** 基準の仕事の測り方（{@link ReferenceWork#medianMs}）: 暖機の回数と測る回数。 */
    private static final int REF_WARMUP = 80;
    private static final int REF_REPS = 41;
    /** 直前の子 JVM の段の内訳の行（{@code -Pgate.stages}）。 */
    private static String lastStagesLine = "";

    private static final class NullBackend implements RenderBackend {
        @Override public void render(io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame frame) { }
        @Override public Pixmap pixmap() { throw new UnsupportedOperationException(); }
        @Override public float devicePixelRatio() { return 1f; }
    }

    // ---- ワークロード生成（Workloads と同一構造） ----

    static String loadHtml(String doc) throws IOException {
        return switch (doc) {
            case "showcase" -> readFixture("showcase.html");
            case "voidwave.html" -> readFixture("voidwave.html");
            case "animation_test.html" -> readFixture("animation_test.html");
            case "demo-showcase-nobackdrop" -> Files.readString(Path.of("core/src/testFixtures/resources/documents/demo-showcase.html"), StandardCharsets.UTF_8).replace("\r\n", "\n")
                    .replace("</head>", "<style>*{backdrop-filter:none !important}</style></head>");
            case "glyph-text" -> glyphText();
            default -> {
                if (doc.startsWith("multicol-nested-")) yield multicol(Integer.parseInt(doc.substring("multicol-nested-".length())), true);
                if (doc.startsWith("multicol-")) yield multicol(Integer.parseInt(doc.substring("multicol-".length())), false);
                if (doc.startsWith("large-list-")) yield largeList(Integer.parseInt(doc.substring("large-list-".length())));
                if (doc.startsWith("sibling-list-")) yield siblingList(Integer.parseInt(doc.substring("sibling-list-".length())));
                if (doc.startsWith("class-list-")) yield classList(Integer.parseInt(doc.substring("class-list-".length())));
                if (doc.startsWith("varied-list-")) yield variedList(Integer.parseInt(doc.substring("varied-list-".length())));
                if (doc.startsWith("page-list-")) yield pageList(Integer.parseInt(doc.substring("page-list-".length())));
                if (doc.startsWith("page-card-grid-")) yield cardGrid(Integer.parseInt(doc.substring("page-card-grid-".length())))
                        .replace(" #scroller { height: 600px; overflow-y: auto; overflow-x: hidden; }", " #scroller { }");
                if (doc.startsWith("card-grid-")) yield cardGrid(Integer.parseInt(doc.substring("card-grid-".length())));
                throw new IllegalArgumentException("未知の文書: " + doc);
            }
        };
    }

    /**
     * 文字の準備（BX-215）の文書: Latin と日本語の段落を、sans-serif・serif・太字・斜体・大きさ違い（em）で並べる。
     * 場面 {@code glyphsize} が body の font-size を毎フレーム 1/16 px ずつ替えるので、見える字は全て新しい大きさで塗り直す。
     */
    static String glyphText() {
        String latin = "The quick brown fox jumps over the lazy dog. Sphinx of black quartz, judge my vow 0123456789.";
        String jp = "日本語の文章を表示するときの初回の字の準備。漢字・ひらがな・カタカナ・記号「」、。を並べる。";
        StringBuilder sb = new StringBuilder("<body style=\"margin:8px;font-family:sans-serif\">");
        String[] styles = {"", "font-weight:bold", "font-family:serif", "font-style:italic", "font-size:1.3em", "font-size:0.85em"};
        for (int i = 0; i < 12; i++) {
            sb.append("<p style=\"margin:4px 0;").append(styles[i % styles.length]).append("\">").append(i % 2 == 0 ? latin : jp).append("</p>");
        }
        return sb.append("</body>").toString();
    }

    /**
     * 段組の文書（BX-309 ⑦）: {@code count} 個の段落（1〜5 行）を 3 列の段組に入れる。{@code nested} なら中身を 2 列の段組に入れた入れ子。
     * 段落は {@code id="p<番号>"}。
     */
    static String multicol(int count, boolean nested) {
        StringBuilder sb = new StringBuilder("<body style=\"margin:8px;font:16px/20px sans-serif\"><div id=\"m\" style=\"columns:3;column-gap:12px\">");
        if (nested) sb.append("<div style=\"columns:2;column-gap:8px\">");
        String[] words = {"alpha", "beta", "gamma", "delta", "epsilon", "zeta", "eta", "theta"};
        for (int i = 0; i < count; i++) {
            sb.append("<p id=\"p").append(i).append("\" style=\"margin:0 0 4px\">");
            for (int k = 0; k < 4 + (i * 7) % 23; k++) sb.append(words[(i + k * 3) % words.length]).append(' ');
            sb.append("</p>");
        }
        if (nested) sb.append("</div>");
        return sb.append("</div></body>").toString();
    }

    private static String readFixture(String name) throws IOException {
        Path p = TestDocuments.path(name);
        return Files.readString(p, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    static String largeList(int count) {
        StringBuilder sb = new StringBuilder(count * 80 + 256);
        sb.append("<html><head><style>body { margin: 8px; } ul { list-style: none; padding: 0; } li { padding: 4px; border-bottom: 1px solid #ccc; }</style></head><body>");
        sb.append("<div id=\"scroller\" style=\"height: 400px; overflow-y: auto;\"><ul>");
        for (int i = 1; i <= count; i++) {
            sb.append("<li id=\"item-").append(i).append("\">Row item #").append(i).append(" with description text</li>");
        }
        return sb.append("</ul></div></body></html>").toString();
    }

    /**
     * {@link #largeList} に兄弟・位置の規則（{@code + :first-child :last-child}）を足した文書（BX-265）。途中の 1 個の挿入・削除で
     * 他の行の見た目は変わらない（{@code :nth-child(odd)} の縞は後ろの行が全部変わるので、ここでは測らない）。
     */
    static String siblingList(int count) {
        return largeList(count).replace("li { padding", "li + li { margin-top: 1px } li:first-child { border-top: 1px solid #ccc }"
                + " li:last-child { border-bottom: 0 } li { padding");
    }

    /** {@link #largeList} に class で掛かる規則を足した文書（BX-289 の台帳のあふれ。class の書き換えが台帳へ節ごとに届く）。 */
    static String classList(int count) {
        return largeList(count).replace("li { padding", "li.on { color: #a00; background: #fee } li { padding");
    }

    /** {@link #largeList} と同じ行を、内側のスクロールコンテナでなく文書（body）のスクロールに入れた文書。 */
    static String pageList(int count) {
        StringBuilder sb = new StringBuilder(count * 80 + 256);
        sb.append("<html><head><style>html, body { height: 100%; } body { margin: 0; overflow-y: auto; } ul { list-style: none; padding: 0 8px; margin: 0; }"
                + " li { padding: 4px; border-bottom: 1px solid #ccc; }</style></head><body><ul>");
        for (int i = 1; i <= count; i++) {
            sb.append("<li id=\"item-").append(i).append("\">Row item #").append(i).append(" with description text</li>");
        }
        return sb.append("</ul></body></html>").toString();
    }

    /**
     * 内側のスクロールコンテナに、flex-wrap でカードを並べた文書（デモの CatalogApp の形）。どのカードも {@code transition} と
     * {@code overflow: hidden}（カードと説明文の 2 つ）と影を持つ。ホバーの規則はあるが、この場面ではポインタを動かさない。
     */
    public static String cardGrid(int count) {
        StringBuilder sb = new StringBuilder(count * 300 + 1024);
        sb.append("<html><head><style>* { box-sizing: border-box; } body { margin: 0; font-family: sans-serif; background: #f3f4f6; }"
                + " #scroller { height: 600px; overflow-y: auto; overflow-x: hidden; }"
                + " #list { display: flex; flex-wrap: wrap; gap: 14px; padding: 20px 24px; }"
                + " .card { width: 200px; background: #fff; border-radius: 10px; overflow: hidden; box-shadow: 0 1px 3px rgba(0,0,0,.15);"
                + " transition: transform .15s, box-shadow .15s; }"
                + " .card:hover { transform: translateY(-3px); box-shadow: 0 6px 14px rgba(0,0,0,.25); }"
                + " .thumb { height: 90px; } .body { padding: 10px 12px; } .name { font-weight: bold; font-size: 14px; margin-bottom: 4px; }"
                + " .desc { font-size: 12px; color: #6b7280; line-height: 1.4; height: 50px; overflow: hidden; }"
                + " .row { display: flex; align-items: center; justify-content: space-between; margin-top: 8px; }"
                + " .price { font-size: 16px; font-weight: bold; color: #047857; }"
                + " .badge { font-size: 11px; padding: 2px 8px; border-radius: 999px; background: #dbeafe; color: #1d4ed8; }"
                + "</style></head><body><div id=\"scroller\"><div id=\"list\">");
        for (int i = 1; i <= count; i++) {
            sb.append("<div class=\"card\" id=\"item-").append(i).append("\"><div class=\"thumb\" style=\"background:")
                    .append(PALETTE[i % PALETTE.length]).append("\"></div><div class=\"body\"><div class=\"name\">Item #").append(1000 + i)
                    .append("</div><div class=\"desc\">Item ").append(i).append(": a sturdy tool crafted for long expeditions, with enough text here to wrap across several lines.</div>")
                    .append("<div class=\"row\"><span class=\"price\">$").append(5 + (i * 37) % 995).append("</span><span class=\"badge\">stock ")
                    .append((i * 13) % 50).append("</span></div></div></div>");
        }
        return sb.append("</div></div></body></html>").toString();
    }

    private static final String[] PALETTE = {"#fff", "#eef", "#fee", "#efe", "#ffe", "#eff", "#fef", "#dde", "#edd", "#ded", "#eed"};
    private static final String[] BORDER = {"#ccc", "#99c", "#c99", "#9c9", "#cc9", "#9cc", "#c9c", "#888"};
    private static final String LOREM = "alpha beta gamma delta epsilon zeta eta theta iota kappa ";

    static String variedList(int count) {
        StringBuilder sb = new StringBuilder(count * 240 + 256);
        sb.append("<html><head><style>body { margin: 8px; } ul { list-style: none; padding: 0; } li { border-bottom: 1px solid #ccc; } li:hover { color: #c00 !important; }</style></head><body>");
        sb.append("<div id=\"scroller\" style=\"height: 400px; overflow-y: auto;\"><ul>");
        for (int i = 1; i <= count; i++) {
            int pad = 2 + (i * 7) % 9, mb = i % 5, bl = (i * 3) % 5, fs = 80 + (i * 5) % 6 * 10;
            sb.append("<li id=\"item-").append(i).append("\" style=\"padding:").append(pad).append("px ").append(pad + (i % 4)).append("px;margin-bottom:")
                    .append(mb).append("px;background:").append(PALETTE[(i * 3) % PALETTE.length]).append(";border-left:").append(bl).append("px solid ")
                    .append(BORDER[i % BORDER.length]).append(";border-bottom:").append(1 + i % 3).append("px solid ").append(BORDER[(i * 5) % BORDER.length])
                    .append(";font-size:").append(fs).append("%").append(i % 6 == 0 ? ";color:#224" : "").append("\">");
            sb.append("Row item #").append(i).append(" ").append(LOREM.repeat(1 + (i * 13) % 6));
            if (i % 3 == 0) sb.append("<span style=\"background:").append(PALETTE[i % PALETTE.length]).append(";padding:1px ").append(2 + i % 5).append("px;border-radius:").append(i % 4).append("px\">tag").append(i % 7).append("</span>");
            if (i % 4 == 0) sb.append(" <b>bold ").append(i % 10).append("</b>");
            if (i % 7 == 0) sb.append("<div style=\"margin-top:").append(i % 5).append("px;padding-left:").append(4 + i % 11).append("px;color:#666;font-size:").append(70 + i % 4 * 10).append("%\">sub ").append(i).append(" ").append(LOREM.repeat(1 + i % 3)).append("</div>");
            sb.append("</li>");
        }
        return sb.append("</ul></div></body></html>").toString();
    }

    // ---- 子 JVM 計測（ヒープ保持量 & 実行時間） ----

    private static void holdClasspathJars() {
        for (String e : System.getProperty("java.class.path", "").split(File.pathSeparator)) {
            if (!e.endsWith(".jar")) continue;
            try { HELD_JARS.add(new ZipFile(e)); } catch (IOException ignored) { /* 読めない JAR は無視 */ }
        }
    }

    private static long usedBytesAfterGc() {
        for (int i = 0; i < 4; i++) {
            System.gc();
            try { Thread.sleep(60); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }
        Runtime r = Runtime.getRuntime();
        return r.totalMemory() - r.freeMemory();
    }

    static final class ScenarioTarget {
        HtmlText textTarget;
        HtmlNode bodyTarget;
        HtmlNode parent;
        HtmlNode anchor;
        HtmlNode added;
        List<HtmlNode> fragmentChildren = List.of();
        io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode[] hoverNodes = {null, null};
        CardGridLive live;

        static ScenarioTarget find(StandaloneHost v, String doc) {
            ScenarioTarget t = new ScenarioTarget();
            boolean isList = doc.startsWith("large-list-") || doc.startsWith("varied-list-") || doc.startsWith("page-list-") || doc.startsWith("sibling-list-");
            if (isList) {
                HtmlNode row = v.root().getNodeById("item-250");
                t.parent = row.parent();
                t.anchor = row;
                if (!row.children().isEmpty() && row.children().get(0) instanceof HtmlText tx) t.textTarget = tx;
                t.hoverNodes = new io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode[]{v.root().getNodeById("item-100"), v.root().getNodeById("item-101")};
            } else if (doc.startsWith("multicol-")) {
                int n = Integer.parseInt(doc.substring(doc.lastIndexOf('-') + 1));
                HtmlNode p = v.root().getNodeById("p" + n / 2);
                t.textTarget = (HtmlText) p.children().get(0);
                t.parent = p.parent();
                t.anchor = p;
            } else {
                HtmlNode btn = firstTag(v.root(), "button");
                if (btn == null) {
                    HtmlNode bd = firstTag(v.root(), "body");
                    for (HtmlNode c : bd.children()) if (c.nodeType == NodeType.ELEMENT) { btn = c; break; }
                    if (btn == null) btn = bd;
                }
                t.parent = btn.parent();
                t.anchor = btn;
                t.textTarget = firstNonBlankText(firstTag(v.root(), "body"));
                HtmlNode b2 = secondTag(v.root(), "button", btn);
                t.hoverNodes = new io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode[]{btn, (b2 != null ? b2 : btn)};
            }
            t.bodyTarget = firstTag(v.root(), "body");
            if (doc.startsWith("card-grid-")) t.live = CardGridLive.of(v);
            return t;
        }

        private static HtmlNode firstTag(HtmlNode n, String tag) {
            if (tag.equals(n.tag)) return n;
            for (HtmlNode c : n.children()) {
                HtmlNode r = firstTag(c, tag);
                if (r != null) return r;
            }
            return null;
        }

        private static HtmlNode secondTag(HtmlNode n, String tag, HtmlNode first) {
            boolean[] seen = {false};
            return findAfter(n, tag, first, seen);
        }

        private static HtmlNode findAfter(HtmlNode n, String tag, HtmlNode first, boolean[] seen) {
            if (n == first) seen[0] = true;
            else if (seen[0] && tag.equals(n.tag)) return n;
            for (HtmlNode c : n.children()) {
                HtmlNode r = findAfter(c, tag, first, seen);
                if (r != null) return r;
            }
            return null;
        }

        private static HtmlText firstNonBlankText(HtmlNode n) {
            if (n == null) return null;
            for (HtmlNode c : n.children()) {
                if (c instanceof HtmlText tx && !tx.getData().isBlank()) return tx;
                HtmlText r = firstNonBlankText(c);
                if (r != null) return r;
            }
            return null;
        }
    }

    /** {@code animate} の場面のカードの 2 つの姿勢（変形と不透明度を 0.3 秒で補間する）。 */
    private static final String ANIMATE_OFF = "transition:transform .3s linear,opacity .3s linear";
    private static final String ANIMATE_ON = ANIMATE_OFF + ";transform:translateY(-6px) rotate(2deg);opacity:.75";

    static boolean step(String scenario, StandaloneHost[] view, RenderBackend backend,
                        ScenarioTarget t, long[] now, int i, String html, boolean forceFull) {
        StandaloneHost v = view[0];
        switch (scenario) {
            case "hover" -> v.ui().edits().hover(t.hoverNodes[i & 1]);
            case "text" -> t.textTarget.setData((i & 1) == 0 ? "Row item A text " + (i & 7) : "Row item B text " + (i & 7));
            case "fontsize" -> ((HtmlElement) t.bodyTarget).setAttribute("style", (i & 1) == 0 ? "font-size:16px" : "font-size:15px");
            // BX-215: 毎フレーム新しい大きさ（字の記憶の鍵は 1/16 px）。見える字を全て塗り直す 1 フレーム（文字の準備の上限）
            case "glyphsize" -> ((HtmlElement) t.bodyTarget).setAttribute("style",
                    String.format(Locale.ROOT, "margin:8px;font-family:sans-serif;font-size:%.4fpx", 12 + (i + 40) * 0.0625));
            case "inherited" -> ((HtmlElement) t.bodyTarget).setAttribute("style", (i & 1) == 0 ? "color:#112233" : "color:#223344");
            case "child" -> {
                if ((i & 1) == 0) {
                    HtmlNode added = HtmlElement.create("li");
                    added.updateTextContent("inserted " + i);
                    t.parent.insertBefore(added, t.anchor);
                    t.added = added;
                } else if (t.added != null) {
                    t.parent.removeChild(t.added);
                    t.added = null;
                }
            }
            case "fragment" -> {
                if ((i & 1) == 0) {
                    HtmlNode fragment = (HtmlNode) t.parent.getOwnerDocument().createDocumentFragment();
                    for (int k = 0; k < FRAGMENT_CHILDREN; k++) {
                        HtmlNode li = HtmlElement.create("li");
                        li.updateTextContent("fragment " + i + " row " + k);
                        fragment.appendChild(li);
                    }
                    t.fragmentChildren = List.copyOf(fragment.children());
                    t.parent.insertBefore(fragment, t.anchor);
                } else {
                    for (int k = t.fragmentChildren.size() - 1; k >= 0; k--) t.parent.removeChild(t.fragmentChildren.get(k));
                    t.fragmentChildren = List.of();
                }
            }
            case "scrolllive" -> t.live.step(v, backend, i);
            case "animate" -> {
                if (i % 20 == 0) {
                    String style = ((i / 20) & 1) == 0 ? ANIMATE_ON : ANIMATE_OFF;
                    for (int k = 1; k <= 24; k++) ((HtmlElement) v.root().getNodeById("item-" + k)).setAttribute("style", style);
                }
            }
            case "class2000", "class2100" -> {
                int rows = Integer.parseInt(scenario.substring("class".length()));
                String cls = (i & 1) == 0 ? "on" : "";
                for (int k = 1; k <= rows; k++) ((HtmlElement) v.root().getNodeById("item-" + k)).setAttribute("class", cls);
            }
            case "resizeexact" -> v.ui().recomputeLayout(VIEWPORT_W - (i & 1), VIEWPORT_H);
            case "scroll" -> {
                // 点の下のスクロールコンテナ（内側の #scroller か文書）を 1 段下へ。端に着いたら先頭へ戻す
                if (!v.input().scrolling().wheel(100, 100, 0, -1)) v.input().scrolling().wheel(100, 100, 0, 1_000_000);
            }
            case "open" -> {
                view[0].close();
                view[0] = new StandaloneHost(html, VIEWPORT_W, VIEWPORT_H, FontResolver.FALLBACK);
                view[0].ui().useProfiler(GateStages.PROFILER); // 測らないときは無効のまま（段の表は -Pgate.stages のときだけ読む）
                return view[0].frame(now[0] += 16, backend, true);
            }
            default -> throw new IllegalArgumentException("未知のシナリオ: " + scenario);
        }
        if (forceFull) v.ui().markInvalidation(InvalidationLevel.RELAYOUT);
        return v.frame(now[0] += 16, backend, false);
    }

    /**
     * ヒープの基準を取る前に、エンジンの型と 1 度きりの表を読み込む。開いて閉じるビューは、このメソッドの中だけに置く（呼び手の局所変数に残すと、
     * 閉じたビューの残りが基準に入り、測る文書の分から引かれる。BX-382 まで約 0.14 MB 小さく出ていた）。
     */
    private static void warmUp() {
        try (StandaloneHost warm = new StandaloneHost(largeList(50), VIEWPORT_W, VIEWPORT_H, FontResolver.FALLBACK)) {
            warm.frame(1000, new NullBackend(), true);
        }
    }

    private static void runChildHeap(String doc, String scenario) throws IOException {
        holdClasspathJars();
        warmUp();
        long before = usedBytesAfterGc();
        String html = loadHtml(doc);
        StandaloneHost[] view = {new StandaloneHost(html, VIEWPORT_W, VIEWPORT_H, FontResolver.FALLBACK)};
        NullBackend backend = new NullBackend();
        long[] now = {1000};
        view[0].frame(now[0], backend, true);
        if (!scenario.equals("open")) {
            ScenarioTarget t = ScenarioTarget.find(view[0], doc);
            for (int i = 0; i < 100; i++) step(scenario, view, backend, t, now, i, html, false);
        } else {
            for (int i = 0; i < 4; i++) view[0].frame(now[0] += 16, backend, true);
        }
        long after = usedBytesAfterGc();
        double mb = Math.max(0.0, (after - before) / 1048576.0);
        if (view[0].root() == null) throw new IllegalStateException("root null");
        view[0].close();
        System.out.printf(Locale.ROOT, "HEAP scenario=%s:%s mb=%.3f%n", doc, scenario, mb);
    }

    /** {@link #HEAP_PIXEL_RUNS} の子: CPU の描画器（層を保つ）で時刻を進めて描いた後の、文書・ビュー・描画器の保持ヒープ。 */
    private static void runChildHeapPixels(String doc) throws IOException {
        holdClasspathJars();
        warmUp();
        long before = usedBytesAfterGc();
        String html = loadHtml(doc);
        var backend = new io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend(VIEWPORT_W, VIEWPORT_H, 1f);
        StandaloneHost view = new StandaloneHost(html, VIEWPORT_W, VIEWPORT_H, FontResolver.FALLBACK);
        var clock = new io.github.bulixengine.core.l1_base.primitives.Clock.Manual(5_000_000_000L);
        view.clock(clock);
        long now = 5000;
        for (int i = 0; i < PIXEL_FRAMES; i++) {
            clock.advanceMillis(16);
            view.frame(now += 16, backend, true);
        }
        long after = usedBytesAfterGc();
        double mb = Math.max(0.0, (after - before) / 1048576.0);
        if (view.root() == null) throw new IllegalStateException("root null");
        view.close();
        backend.close();
        System.out.printf(Locale.ROOT, "HEAPPIXELS scenario=%s:animate mb=%.3f%n", doc, mb);
    }

    private static void runChildLatency(String doc, String scenario, String mode, int warmup, int frames) throws IOException {
        // 基準の仕事は場面の前に、まだ何も持たない JVM で測る（場面の後だと、重い文書の残したヒープの形が基準を 1〜2 割ずらした。決定 T）。
        // エンジンの型も JDK の共有の呼び出し口も使わないので、場面の側の JIT の型の記録を汚さない
        double refMs = ReferenceWork.medianMs(REF_WARMUP, REF_REPS);
        System.gc();
        String html = loadHtml(doc);
        boolean forceFull = mode.equals("full");
        boolean stages = Boolean.getBoolean("gate.stages");
        // 描画まで含めた 1 フレーム（BX-225。CPU の描画器で差分描画する。-Pgate.backend=gl は内訳を見るときだけ）
        RenderBackend raw = "gl".equals(System.getProperty("gate.backend"))
                ? io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends.gl(VIEWPORT_W, VIEWPORT_H, 1f)
                : new io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend(VIEWPORT_W, VIEWPORT_H, 1f);
        RenderBackend backend = raw; // 描画の段はビューの計測器が StandaloneHost#drawFrame で測る（BX-362C）
        StandaloneHost[] view = {new StandaloneHost(html, VIEWPORT_W, VIEWPORT_H, FontResolver.FALLBACK)};
        if (stages) view[0].ui().useProfiler(GateStages.PROFILER);
        long[] now = {1000};
        view[0].frame(now[0], backend, true);
        ScenarioTarget t = ScenarioTarget.find(view[0], doc);
        double[] ms = new double[frames];
        // -Pgate.categories: 1 フレームの仕事の種類（走査・描き直す範囲・ラスタ・GPU の記録ほか）の標本の割合（BX-294。判定には使わない）
        PaintSampleCategories.Sampler sampler = Boolean.getBoolean("gate.categories") ? new PaintSampleCategories.Sampler(Thread.currentThread()) : null;
        for (int i = -warmup; i < frames; i++) {
            if (i == 0 && stages) GateStages.start();
            if (sampler != null) sampler.sampling(i >= 0);
            long t0 = System.nanoTime();
            step(scenario, view, backend, t, now, i, html, forceFull);
            long t1 = System.nanoTime();
            if (sampler != null) sampler.sampling(false);
            if (i >= 0) ms[i] = (t1 - t0) / 1e6;
        }
        if (stages) GateStages.stop();
        PaintSampleCategories categories = sampler == null ? null : sampler.stop();
        view[0].close();
        backend.close();
        double sum = 0;
        for (double v : ms) sum += v;
        Arrays.sort(ms);
        System.out.printf(Locale.ROOT, "LATENCY scenario=%s:%s mode=%s meanMs=%.4f p50Ms=%.4f p99Ms=%.4f refMs=%.4f%n",
                doc, scenario, mode, sum / frames, ms[frames / 2], ms[Math.min(frames - 1, (int) Math.ceil(frames * 0.99) - 1)], refMs);
        if (stages) System.out.println(GateStages.line(doc + ":" + scenario, frames, sum / frames));
        if (categories != null) System.out.print(categories.report(sum / frames));
    }

    // ---- 統計・判定ヘルパ（単体テストからも利用） ----

    static double median(double[] values) {
        double[] s = values.clone();
        Arrays.sort(s);
        int n = s.length;
        return (n & 1) == 1 ? s[n / 2] : (s[n / 2 - 1] + s[n / 2]) / 2.0;
    }

    static List<String> checkHeap(Map<String, Double> measuredMb, Map<String, BaselineEntry> baseline) {
        List<String> failures = new ArrayList<>();
        for (var e : measuredMb.entrySet()) {
            BaselineEntry b = baseline.get(e.getKey());
            if (b == null) {
                failures.add(e.getKey() + ": ヒープ基準値が無い（-Pgate.update で追加）");
                continue;
            }
            if (e.getValue() > b.maxAllowed()) {
                failures.add(String.format(Locale.ROOT, "%s: 保持ヒープ超過 %.2f MB > 上限 %.2f MB（基準 %.2f MB）",
                        e.getKey(), e.getValue(), b.maxAllowed(), b.valueMbOrMs()));
            }
        }
        return failures;
    }

    /** latency の比の判定（決定 T）: 比が基準の表の上限の比を超えたら失敗。基準の行が無ければ失敗（-Pgate.update で足す）。 */
    static List<String> checkLatencyRatios(Map<String, LatencyResult> measured, Map<String, BaselineEntry> baseline) {
        List<String> failures = new ArrayList<>();
        for (var e : measured.entrySet()) {
            BaselineEntry b = baseline.get(e.getKey());
            LatencyResult r = e.getValue();
            if (b == null) {
                failures.add(e.getKey() + ": latency の基準値が無い（-Pgate.update で追加）");
            } else if (!(r.ratio() <= b.maxAllowed())) {
                failures.add(String.format(Locale.ROOT, "%s: 基準の仕事との比 %.3f > 上限 %.3f（基準 %.3f。%.4f ms ÷ 基準の仕事 %.4f ms）",
                        e.getKey(), r.ratio(), b.maxAllowed(), b.valueMbOrMs(), r.ms(), r.refMs()));
            }
        }
        return failures;
    }

    /** 基準の表に書く latency の上限の比: 実測の 2 倍＋3 ms（以前の絶対値の上限と同じ幅を、測った時の基準の仕事で比に直す）。 */
    static double latencyCeilingRatio(LatencyResult r) {
        return r.ratio() * 2.0 + 3.0 / r.refMs();
    }

    static List<String> checkAbComparison(String label, double[] baseRounds, double[] curRounds, double maxRatio) {
        double baseMed = median(baseRounds);
        double curMed = median(curRounds);
        double ratio = baseMed > 0 ? curMed / baseMed : 1.0;
        List<String> failures = new ArrayList<>();
        if (ratio > maxRatio) {
            failures.add(String.format(Locale.ROOT, "%s: 交互 A/B 比 %.3fx > 上限 %.3fx (base=%.4f ms, cur=%.4f ms)",
                    label, ratio, maxRatio, baseMed, curMed));
        }
        return failures;
    }

    static Map<String, BaselineEntry> readBaseline(Path file) throws IOException {
        Map<String, BaselineEntry> out = new LinkedHashMap<>();
        if (!Files.exists(file)) return out;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] p = line.split("\\|");
            if (p.length < 3) continue; // 4 欄目（latency の ms と基準の仕事の ms）は記録だけ
            out.put(p[0].trim(), new BaselineEntry(Double.parseDouble(p[1].trim()), Double.parseDouble(p[2].trim())));
        }
        return out;
    }

    // ---- 親プロセスによる子 JVM 起動 ----

    private static double spawnHeap(String cp, String doc, String scenario) throws IOException, InterruptedException {
        List<String> cmd = List.of(javaBin(), "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8",
                "-Dbulix.threads=1", "-Xmx1g", "-cp", cp, MemoryAndLatencyGate.class.getName(),
                "child", "heap", doc, scenario);
        String line = runChildAndFind(cmd, "HEAP ");
        for (String tok : line.split("\\s+")) {
            if (tok.startsWith("mb=")) return Double.parseDouble(tok.substring(3));
        }
        throw new IllegalStateException("HEAP 出力不正: " + line);
    }

    private static double spawnHeapPixels(String cp, String doc) throws IOException, InterruptedException {
        List<String> cmd = List.of(javaBin(), "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8",
                "-Dbulix.threads=1", "-Xmx1g", "-cp", cp, MemoryAndLatencyGate.class.getName(),
                "child", "heappixels", doc);
        String line = runChildAndFind(cmd, "HEAPPIXELS ");
        for (String tok : line.split("\\s+")) {
            if (tok.startsWith("mb=")) return Double.parseDouble(tok.substring(3));
        }
        throw new IllegalStateException("HEAPPIXELS 出力不正: " + line);
    }

    private static double spawnHeapStages(String cp, String doc, String scenario) throws IOException, InterruptedException {
        List<String> cmd = List.of(javaBin(), "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8",
                "-Dbulix.threads=1", "-Xmx1g", "-cp", cp, MemoryAndLatencyGate.class.getName(),
                "child", "heapstages", doc, scenario);
        String line = runChildAndFind(cmd, "HEAPSTAGES ");
        for (String tok : line.split("\s+")) {
            if (tok.startsWith("mb=")) return Double.parseDouble(tok.substring(3));
        }
        throw new IllegalStateException("HEAPSTAGES 出力不正: " + line);
    }

    private static LatencySample spawnLatency(String cp, String doc, String scenario, String mode, int warmup, int frames)
            throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>(List.of(javaBin(), "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8",
                "-Dbulix.threads=1", "-Xmx1g"));
        if (Boolean.getBoolean("gate.stages")) cmd.add("-Dgate.stages=true");
        if (Boolean.getBoolean("gate.categories")) cmd.add("-Dgate.categories=true");
        if (System.getProperty("gate.backend") != null) cmd.add("-Dgate.backend=" + System.getProperty("gate.backend"));
        cmd.addAll(List.of("-cp", cp, MemoryAndLatencyGate.class.getName(),
                "child", "latency", doc, scenario, mode, String.valueOf(warmup), String.valueOf(frames)));
        String line = runChildAndFind(cmd, "LATENCY ");
        lastLatencyLine = line;
        return parseLatency(line);
    }

    /** 子 JVM の LATENCY 行を読む（旧版の子 JVM は refMs を出さないので NaN）。 */
    static LatencySample parseLatency(String line) {
        double mean = Double.NaN, ref = Double.NaN;
        for (String tok : line.split("\\s+")) {
            if (tok.startsWith("meanMs=")) mean = Double.parseDouble(tok.substring(7));
            if (tok.startsWith("refMs=")) ref = Double.parseDouble(tok.substring(6));
        }
        if (Double.isNaN(mean)) throw new IllegalStateException("LATENCY 出力不正: " + line);
        return new LatencySample(mean, ref);
    }

    private static String javaBin() {
        return Path.of(System.getProperty("java.home"), "bin", "java").toString();
    }

    private static String runChildAndFind(List<String> cmd, String prefix) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String found = null;
        StringBuilder tail = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                if (line.startsWith(prefix)) found = line;
                else if (line.startsWith("STAGES ") || line.startsWith("CATEGORIES ") || line.startsWith("  CAT ")) {
                    lastStagesLine = lastStagesLine.isEmpty() ? line.strip() : lastStagesLine + "\n  " + line.strip();
                }
                else if (tail.length() < 4000) tail.append(line).append('\n');
            }
        }
        int exit = p.waitFor();
        if (exit != 0 || found == null) {
            throw new IllegalStateException("子 JVM 失敗 (exit " + exit + "): " + cmd + "\n" + tail);
        }
        return found;
    }

    public static void main(String[] args) throws Exception {
        io.github.bulixengine.core.MeasureEntry.applyWorkerThreads(); // -Dbulix.threads（エンジンの本体は読まない。BX-241）
        if (args.length > 0 && args[0].equals("child")) {
            if (args[1].equals("heap")) runChildHeap(args[2], args[3]);
            else if (args[1].equals("heappixels")) runChildHeapPixels(args[2]);
            else if (args[1].equals("heapstages")) {
                holdClasspathJars();
                double mb = io.github.bulixengine.core.l5_host.live_view.V3HeapBreakdownMain.engineStagesMb(args[2], args[3]);
                System.out.printf(Locale.ROOT, "HEAPSTAGES scenario=%s:%s mb=%.3f%n", args[2], args[3], mb);
            }
            else if (args[1].equals("latency")) runChildLatency(args[2], args[3], args[4],
                    Integer.parseInt(args[5]), Integer.parseInt(args[6]));
            else throw new IllegalArgumentException("未知の子モード: " + Arrays.toString(args));
            return;
        }

        boolean update = Boolean.getBoolean("gate.update");
        String only = System.getProperty("gate.only", "").trim();
        String baseRef = System.getProperty("gate.base", "").trim();
        String cp = System.getProperty("java.class.path");

        Map<String, Double> heapMeasured = new LinkedHashMap<>();
        for (String[] r : HEAP_RUNS) {
            String key = "heap:" + r[0] + ":" + r[1];
            if (!only.isEmpty() && !key.contains(only)) continue;
            double mb = spawnHeap(cp, r[0], r[1]);
            heapMeasured.put(key, mb);
            System.out.printf(Locale.ROOT, "GATE %-34s %.3f MB%n", key, mb);
        }

        Map<String, Double> pixelsMeasured = new LinkedHashMap<>();
        for (String[] r : HEAP_PIXEL_RUNS) { // 保つ層の画素（BX-301）。上限は手で置く（-Pgate.update は上限を保つ）
            String key = "heap-pixels:" + r[0] + ":" + r[1];
            if (!only.isEmpty() && !key.contains(only)) continue;
            double mb = spawnHeapPixels(cp, r[0]);
            pixelsMeasured.put(key, mb);
            System.out.printf(Locale.ROOT, "GATE %-34s %.3f MB%n", key, mb);
        }

        Map<String, Double> stagesMeasured = new LinkedHashMap<>();
        for (String[] r : HEAP_STAGE_RUNS) {
            String key = "heap-stages:" + r[0] + ":" + r[1];
            if (!only.isEmpty() && !key.contains(only)) continue;
            double mb = spawnHeapStages(cp, r[0], r[1]);
            stagesMeasured.put(key, mb);
            System.out.printf(Locale.ROOT, "GATE %-34s %.3f MB%n", key, mb);
        }

        Map<String, double[]> abBase = new LinkedHashMap<>();
        Map<String, double[]> abCur = new LinkedHashMap<>();
        Map<String, Double> abMaxRatio = new LinkedHashMap<>();
        for (String[] r : AB_INC_VS_FULL_RUNS) {
            String key = "ab-inc-vs-full:" + r[0] + ":" + r[1];
            if (!only.isEmpty() && !key.contains(only)) continue;
            int warm = Integer.parseInt(r[2]), frames = Integer.parseInt(r[3]);
            double[] fullRounds = new double[AB_ROUNDS], incRounds = new double[AB_ROUNDS];
            for (int round = 0; round < AB_ROUNDS; round++) {
                if ((round & 1) == 0) {
                    fullRounds[round] = spawnLatency(cp, r[0], r[1], "full", warm, frames).meanMs();
                    incRounds[round] = spawnLatency(cp, r[0], r[1], "inc", warm, frames).meanMs();
                } else {
                    incRounds[round] = spawnLatency(cp, r[0], r[1], "inc", warm, frames).meanMs();
                    fullRounds[round] = spawnLatency(cp, r[0], r[1], "full", warm, frames).meanMs();
                }
            }
            abBase.put(key, fullRounds);
            abCur.put(key, incRounds);
            abMaxRatio.put(key, Double.parseDouble(r[4]));
            System.out.printf(Locale.ROOT, "GATE %-34s inc=%.4f ms  full=%.4f ms (ratio=%.3fx)%n",
                    key, median(incRounds), median(fullRounds), median(incRounds) / median(fullRounds));
        }

        Map<String, LatencyResult> latMeasured = new LinkedHashMap<>();
        for (String[] r : LATENCY_RUNS) {
            String key = "latency:" + r[0] + ":" + r[1];
            if (!only.isEmpty() && !key.contains(only)) continue;
            int warm = Integer.parseInt(r[2]), frames = Integer.parseInt(r[3]);
            double[] rounds = new double[AB_ROUNDS], refs = new double[AB_ROUNDS], ratios = new double[AB_ROUNDS];
            for (int round = 0; round < AB_ROUNDS; round++) {
                LatencySample s = spawnLatency(cp, r[0], r[1], "inc", warm, frames);
                rounds[round] = s.meanMs();
                refs[round] = s.refMs();
                ratios[round] = s.meanMs() / s.refMs();
                if (!lastStagesLine.isEmpty()) System.out.println("  " + lastStagesLine);
                lastStagesLine = "";
            }
            LatencyResult res = new LatencyResult(median(rounds), median(refs), median(ratios));
            latMeasured.put(key, res);
            System.out.printf(Locale.ROOT, "GATE %-34s median=%.4f ms  ref=%.4f ms  ratio=%.3f%s%n", key, res.ms(), res.refMs(), res.ratio(),
                    newRow(r) ? "  (last round: " + lastLatencyLine.replaceAll(".*mode=\\S+ ", "").replaceAll(" refMs=\\S+", "") + ")" : "");
        }

        if (!baseRef.isEmpty()) {
            runGitBaseAb(cp, baseRef, only, abCur);
        }

        if (update) {
            if (!only.isEmpty()) throw new IllegalArgumentException("gate.only と gate.update は併用不可");
            StringBuilder sb = new StringBuilder();
            sb.append("# MemoryAndLatencyGate 基準値（キー | 基準値 | 上限）。./gradlew :core:memoryAndLatencyGate -Pgate.update で更新。\n");
            sb.append("# 内部カウンタ（memo*）不使用。ヒープは MB、交互 A/B は inc/full 比。\n");
            sb.append("# latency は 基準の仕事（ReferenceWork）との比 | 上限の比 | 記録（1 フレームの ms・基準の仕事の ms）。上限は実測の 2 倍＋3 ms を比に直した値（決定 T）。\n");
            for (var e : heapMeasured.entrySet()) {
                double ceil = Math.max(e.getValue() * (1.0 + DEFAULT_HEAP_SLACK_PCT) + DEFAULT_HEAP_SLACK_MB, e.getValue() + 2.0);
                sb.append(String.format(Locale.ROOT, "%s | %.3f | %.3f%n", e.getKey(), e.getValue(), ceil));
            }
            Map<String, BaselineEntry> old = readBaseline(BASELINE);
            for (var e : pixelsMeasured.entrySet()) { // 上限は手で置いた値を保つ（無い行だけ実測の 1.25 倍 + 2 MB）
                BaselineEntry prev = old.get(e.getKey());
                double ceil = prev != null ? prev.maxAllowed() : e.getValue() * (1.0 + DEFAULT_HEAP_SLACK_PCT) + DEFAULT_HEAP_SLACK_MB;
                sb.append(String.format(Locale.ROOT, "%s | %.3f | %.3f%n", e.getKey(), e.getValue(), ceil));
            }
            for (var e : stagesMeasured.entrySet()) { // 上限は手で置いた値を保つ（無い行だけ実測の 1.1 倍）
                BaselineEntry prev = old.get(e.getKey());
                double ceil = prev != null ? prev.maxAllowed() : Math.ceil(e.getValue() * 11.0) / 10.0;
                sb.append(String.format(Locale.ROOT, "%s | %.3f | %.3f%n", e.getKey(), e.getValue(), ceil));
            }
            for (var e : abCur.entrySet()) {
                double ratio = median(e.getValue()) / median(abBase.get(e.getKey()));
                sb.append(String.format(Locale.ROOT, "%s | %.4f | %.4f%n", e.getKey(), ratio, abMaxRatio.get(e.getKey())));
            }
            for (var e : latMeasured.entrySet()) {
                LatencyResult r = e.getValue();
                sb.append(String.format(Locale.ROOT, "%s | %.4f | %.4f | ms=%.4f ref=%.4f%n",
                        e.getKey(), r.ratio(), latencyCeilingRatio(r), r.ms(), r.refMs()));
            }
            Files.writeString(BASELINE, sb.toString(), StandardCharsets.UTF_8);
            System.out.println("MEMORY_AND_LATENCY_GATE baseline updated: " + BASELINE);
            return;
        }

        Map<String, BaselineEntry> baseline = readBaseline(BASELINE);
        List<String> failures = new ArrayList<>(checkHeap(heapMeasured, baseline));
        failures.addAll(checkHeap(stagesMeasured, baseline));
        failures.addAll(checkHeap(pixelsMeasured, baseline));
        for (var e : abCur.entrySet()) {
            BaselineEntry b = baseline.get(e.getKey());
            double limit = b != null ? b.maxAllowed() : abMaxRatio.get(e.getKey());
            failures.addAll(checkAbComparison(e.getKey(), abBase.get(e.getKey()), e.getValue(), limit));
        }
        failures.addAll(checkLatencyRatios(latMeasured, baseline));
        if (failures.isEmpty()) {
            System.out.println("MEMORY_AND_LATENCY_GATE OK");
            return;
        }
        System.out.println("MEMORY_AND_LATENCY_GATE FAILED (" + failures.size() + ")");
        for (String f : failures) System.out.println("  " + f);
        System.exit(1);
    }

    private static void runGitBaseAb(String curCp, String baseRef, String only, Map<String, double[]> curCache)
            throws IOException, InterruptedException {
        Path worktree = Files.createTempDirectory("efl-gate-ab-");
        Files.deleteIfExists(worktree);
        try {
            runChecked(List.of("git", "worktree", "add", "--detach", worktree.toString(), baseRef), Path.of("."));
            String gradlew = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win") ? "gradlew.bat" : "./gradlew";
            runChecked(List.of(worktree.resolve(gradlew).toString(), ":core:testClasses", ":core:profileClasspath", "-q"), worktree);
            String baseCp = String.join(File.pathSeparator,
                    Files.readAllLines(worktree.resolve("core/build/profile-classpath.txt"), StandardCharsets.UTF_8))
                    + File.pathSeparator + worktree.resolve("core/build/classes/java/test");
            double maxRatio = 1.0 + DEFAULT_AB_MAX_REGRESSION_PCT / 100.0;
            for (String[] r : LATENCY_RUNS) {
                String key = "git-ab:" + r[0] + ":" + r[1];
                if (newRow(r)) continue;
                if (!only.isEmpty() && !key.contains(only)) continue;
                int warm = Integer.parseInt(r[2]), frames = Integer.parseInt(r[3]);
                double[] baseRounds = new double[AB_ROUNDS], curRounds = new double[AB_ROUNDS];
                for (int round = 0; round < AB_ROUNDS; round++) {
                    if ((round & 1) == 0) {
                        baseRounds[round] = spawnLatency(baseCp, r[0], r[1], "inc", warm, frames).meanMs();
                        curRounds[round] = spawnLatency(curCp, r[0], r[1], "inc", warm, frames).meanMs();
                    } else {
                        curRounds[round] = spawnLatency(curCp, r[0], r[1], "inc", warm, frames).meanMs();
                        baseRounds[round] = spawnLatency(baseCp, r[0], r[1], "inc", warm, frames).meanMs();
                    }
                }
                List<String> bad = checkAbComparison(key, baseRounds, curRounds, maxRatio);
                System.out.printf(Locale.ROOT, "GIT-AB %-32s base=%.4f ms  cur=%.4f ms%n",
                        key, median(baseRounds), median(curRounds));
                if (!bad.isEmpty()) throw new IllegalStateException(String.join("\n", bad));
            }
        } finally {
            try { runChecked(List.of("git", "worktree", "remove", "--force", worktree.toString()), Path.of(".")); }
            catch (Exception ignored) { /* ベストエフォート削除 */ }
        }
    }

    private static void runChecked(List<String> cmd, Path dir) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) throw new IllegalStateException("コマンド失敗: " + cmd + "\n" + out);
    }
}
