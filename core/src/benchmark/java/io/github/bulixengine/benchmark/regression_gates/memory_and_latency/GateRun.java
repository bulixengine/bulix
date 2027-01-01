package io.github.bulixengine.benchmark.regression_gates.memory_and_latency;

import java.util.List;
import java.util.stream.Stream;

/**
 * 検査が測る場面 1 つ。文書の中身は {@link GateDocuments}、毎フレームの変化は {@link GateScenario} が持つ。
 *
 * @param warmup   数えないフレームの数（時間の場面だけ）
 * @param frames   測るフレームの数（時間の場面だけ）
 * @param maxRatio 増分 ÷ 全再計算の上限（{@link Kind#INCREMENTAL_VS_FULL} だけ。基準の表に行があればそちらが勝つ）
 */
public record GateRun(Kind kind, String doc, String scenario, int warmup, int frames, double maxRatio) {

    /** 何を測るか。{@code label} は基準の表の行の名前の頭。 */
    public enum Kind {
        /** 文書とビューの保持ヒープ（MB）。 */
        HEAP("heap"),
        /** CPU の描画器で層を保って描いた後の、文書・ビュー・描画器の保持ヒープ（MB）。 */
        HEAP_WITH_PIXELS("heap-pixels"),
        /** DOM・ビュー・箱の木・断片木の段だけの保持ヒープの合計（MB）。 */
        HEAP_OF_STAGES("heap-stages"),
        /** 増分のフレームと、毎フレーム全てを作り直すフレームの時間の比。 */
        INCREMENTAL_VS_FULL("ab-inc-vs-full"),
        /** 1 フレームの時間と、基準の仕事の時間の比。 */
        LATENCY("latency");

        final String label;

        Kind(String label) { this.label = label; }
    }

    /** 基準の表の行の名前。 */
    public String key() { return kind.label + ":" + doc + ":" + scenario; }

    /** 名前に {@code only} を含む場面（空なら全て）。 */
    static List<GateRun> matching(List<GateRun> runs, String only) { return runs.stream().filter(r -> r.key().contains(only)).toList(); }

    private static GateRun heap(String doc, String scenario) { return new GateRun(Kind.HEAP, doc, scenario, 0, 0, 0); }

    private static GateRun pixels(String doc, String scenario) { return new GateRun(Kind.HEAP_WITH_PIXELS, doc, scenario, 0, 0, 0); }

    private static GateRun stages(String doc, String scenario) { return new GateRun(Kind.HEAP_OF_STAGES, doc, scenario, 0, 0, 0); }

    private static GateRun versus(String doc, String scenario, int warmup, int frames, double maxRatio) {
        return new GateRun(Kind.INCREMENTAL_VS_FULL, doc, scenario, warmup, frames, maxRatio);
    }

    private static GateRun latency(String doc, String scenario, int warmup, int frames) {
        return new GateRun(Kind.LATENCY, doc, scenario, warmup, frames, 0);
    }

    private static final List<GateRun> HEAP = List.of(
            heap("showcase", "open"),
            heap("voidwave.html", "open"),
            heap("large-list-2000", "open"),
            heap("varied-list-2000", "open"),
            heap("large-list-2000", "child"),
            heap("varied-list-2000", "hover"),
            heap("showcase", "text"),
            // 段組の入れ子（BX-309 ⑦）: 上から組む断片化（⑧〜⑪）で保持する断片の量を見る
            heap("multicol-nested-400", "text"));

    /**
     * 動くページを CPU の描画器で層を保って描いた後（BX-301。計画書 §3.5d）。画面は 800×600。{@code demo-showcase-nobackdrop} はデモの
     * showcase から {@code backdrop-filter} を外した版（あると層を保たない）。
     */
    private static final List<GateRun> HEAP_WITH_PIXELS = List.of(
            pixels("animation_test.html", "animate"),
            pixels("demo-showcase-nobackdrop", "animate"));

    /** 段の外し方は {@code V3HeapBreakdownMain} と同じ（BX-221。計画書 §3.7・§4.1）。 */
    private static final List<GateRun> HEAP_OF_STAGES = List.of(
            stages("varied-list-2000", "open"),
            stages("large-list-2000", "open"));

    /** 保持ヒープの場面の全て。 */
    public static final List<GateRun> ALL_HEAP = Stream.of(HEAP, HEAP_WITH_PIXELS, HEAP_OF_STAGES).flatMap(List::stream).toList();

    public static final List<GateRun> INCREMENTAL_VS_FULL = List.of(
            versus("showcase", "hover", 200, 300, 0.90),
            versus("showcase", "text", 200, 300, 0.98),
            versus("large-list-2000", "child", 100, 200, 1.05),
            versus("varied-list-2000", "hover", 100, 200, 0.60),
            // 段組の中の 1 か所の編集（BX-309 ⑨）: 列に分ける仕事は中身の大きさに比例するが、段落の組み直し・シーンは編集した所だけ
            // 200 フレームの暖機では翻訳の途中を測り、同じコードが 0.13〜0.32 倍に散った（Windows は 1,000 でも途中。BX-390）。定常を測り、上限を締めた
            versus("multicol-400", "text", 3000, 300, 0.15),
            // 入れ子の段組の釣り合わせの器ごとの組み直し（NestedRows）は増分のフレームだけが通る。ゲートの JDK 21 では 200 フレームの暖機では
            // まだ翻訳されず、増分が全組みの 0.45 倍前後に見えた（定常は 0.13〜0.20 倍。JDK 25 は 200 でも定常）。暖機を延ばして定常を測り、
            // 上限は実測 0.18〜0.19 倍に合わせて 0.40 から締めた（BX-322）
            versus("multicol-nested-400", "text", 1000, 300, 0.30),
            // 文書の全体（ビューポート）のスクロール（BX-356）: 1 段 30px ずつ下へ。増分は見える帯だけを組み直す
            versus("page-list-8000", "scroll", 40, 200, 1.00));

    /** 1 フレームの時間を基準の仕事と比べる場面。版どうしの比較（{@link VersionComparison}）もこの表を使う。 */
    public static final List<GateRun> LATENCY = List.of(
            latency("showcase", "open", 60, 100),
            latency("showcase", "resizeexact", 150, 300),
            latency("voidwave.html", "open", 40, 60),
            latency("varied-list-2000", "fontsize", 40, 80),
            // 継承する色の変更（BX-243）: body の color を毎フレーム替える。宣言が色に依らない子孫は継承する群だけを作り直す
            latency("varied-list-2000", "inherited", 40, 80),
            latency("large-list-8000", "child", 40, 80),
            // 連続スクロール（BX-227。描くフレームは見えるチャンクだけを組み、スクロールしたら組み直す）: 内側のコンテナと文書全体。
            // 1 段 30px ずつ下へ、32 行のチャンクの境目を何度もまたぐ。中央値と p99 を出す（旧版の子 JVM はこの場面を知らないので -Pgate.base の比較から外す）
            latency("large-list-8000", "scroll", 40, 200),
            latency("page-list-8000", "scroll", 40, 200),
            // 補間と切り抜きを持つカードの格子（2026-11-28。デモの CatalogApp の形）: 全てのカードが transition と overflow: hidden を持つ。
            // 宣言だけの補間でカリングが止まり、切り抜きのたびに保持層の範囲ができ、flex の 3,000 枚が 1 つのチャンクだった場面を固定する
            // （計画書 §1.4 の 13・§3.4 の BX-235・BX-236。BX-236 で large-list と同じフレーム数に戻した）
            latency("card-grid-3000", "scroll", 40, 200),
            latency("page-card-grid-3000", "scroll", 40, 200),
            // デモの CatalogApp で測った形（BX-237）: ポインタをカードの上に置いたままのスクロールと毎秒の書き換え（CardGridLive）
            latency("card-grid-3000", "scrolllive", 60, 300),
            // 変形と不透明度の補間だけが動くフレーム（BX-281）: 見える 24 枚のカードの遷移を 20 フレームごとに替え、間のフレームは論理の側が渡した
            // 錨の曲線を走査器がフレームの時刻で引くだけ（シーンは作り直さない）。描画まで含めた 1 フレーム
            latency("card-grid-3000", "animate", 60, 300),
            // 断片の挿入（BX-239）: 偶数のフレームで 1,000 個の子を持つ DocumentFragment を 1 回で挿入し（台帳・記録・無効化は 1 組）、
            // 奇数のフレームで 1 つずつ外す。1 フレームは 2 つの平均
            latency("large-list-8000", "fragment", 40, 80),
            // 兄弟の規則がある 1 万行の一覧の先頭近く（250 行目）の 1 個の挿入・削除（BX-265）: 台帳は親の 1 件で、箱の木が親の子を解き直す
            latency("sibling-list-10000", "child", 40, 80),
            // 台帳のあふれ（BX-289）: 8,000 行の一覧で、偶数のフレームに先頭の N 行へ class を足し、奇数のフレームで外す。1 行の書き換えは台帳に
            // 2 件（ATTR と STYLE）なので、2,000 行は 4,000 件で台帳に収まり（節ごとに解き直す）、2,100 行は 4,096 件を超えてあふれる（全ての節を
            // 解き直し、箱・断片・シーンは == で使い回す）。2 行の比が境目の費用
            latency("class-list-8000", "class2000", 20, 40),
            latency("class-list-8000", "class2100", 20, 40),
            latency("class-list-32000", "class2000", 10, 20),
            latency("class-list-32000", "class2100", 10, 20),
            // 文字の準備（BX-215）: 毎フレーム見える字を全て新しい大きさで塗る（純 Java の sfnt の読み・輪郭・縦の合わせ・塗り）
            latency("glyph-text", "glyphsize", 40, 60),
            // 段組（BX-309 ⑦）: 400 段落の 3 列の段組と、その中身を 2 列の段組に入れた入れ子。真ん中の段落の文字を毎フレーム替える（列の切れ目が動く）。
            // 上から組む断片化（BX-309 ⑧）の判定に使う
            latency("multicol-400", "text", 40, 80),
            latency("multicol-nested-400", "text", 40, 80));
}
