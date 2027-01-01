package io.github.bulixengine.benchmark.regression_gates.cost_per_frame;

import java.util.List;
import java.util.stream.Stream;

/**
 * 費用を測る場面: 文書・シナリオ・描画器（{@code null} はパイプラインだけ、{@code cpu} はソフトウェア描画）。シナリオの中身は
 * {@link io.github.bulixengine.benchmark.stage_profiling.FineProfileMain} が持つ。
 */
public record CostScenario(String doc, String scenario, String backend) {
    private static final String[][] ALL = {
            {"showcase", "idle"}, {"showcase", "hover"}, {"showcase", "text"}, {"showcase", "style"},
            {"showcase", "scroll"}, {"showcase", "inherited"}, {"showcase", "resizeexact"}, {"showcase", "open"},
            {"large-list", "hover"}, {"large-list", "text"}, {"large-list", "style"}, {"large-list", "scroll"},
            {"large-list", "child"}, {"large-list", "fontsize"},
            // 文書の全体（ビューポート）のスクロール（BX-356）: large-list と同じ行を body の直下に置く。内側の箱のスクロール（large-list scroll）と
            // 同じ桁で、行の数（500・4,000）に比例しない
            {"page-list-500", "scroll"}, {"page-list-4000", "scroll"},
            // BX-132: 行ごとに見た目が違う 500 行（B8a で 2,000 行を調べた問題の再現。同じ仕組みなので子 JVM が速い 500 行で回る）
            {"varied-list-500", "inherited"}, {"varied-list-500", "child"}, {"varied-list-500", "fontsize"},
            // 大量の流れの外の箱（計画書 §4.2。BX-313B）: 幅を変えるたびに 1,000 個を兄弟の層へ通し・子の並びへ差し込み直す（以前は兄弟の数の二乗）
            {"oof-siblings-1000", "resizeexact"},
            // ソフトウェア描画（cpu バックエンド。損傷範囲・タイルのラスタ）。確保量は実行ごとに ±0.1% 以内で安定する
            {"showcase", "hover", "cpu"}, {"showcase", "text", "cpu"}, {"showcase", "style", "cpu"},
            {"showcase", "scroll", "cpu"}, {"large-list", "hover", "cpu"},
            {"large-list", "scroll", "cpu"}, {"page-list-500", "scroll", "cpu"}, {"page-list-4000", "scroll", "cpu"},
            // BX-133: 同梱の実文書（BX-100 で差分の経路に乗せたもの）。変化の起きない組み合わせ（hover の規則が無い・(50,50) にスクロールする箱が無い）は除く。
            // 描画なし: 経路の回数と確保量。voidwave の 3 行は BX-100（部分木の組み直し・sticky を含むスクロールの節）、ほかは文字・ホバーの局所パッチ
            {"voidwave.html", "hover"}, {"voidwave.html", "scroll"}, {"voidwave.html", "text"},
            {"surface_test.html", "hover"}, {"surface_test.html", "scroll"}, {"surface_test.html", "text"},
            {"animation_test.html", "hover"}, {"animation_test.html", "text"},
            {"media_test.html", "text"}, {"hud_test.html", "text"}, {"item_block_test.html", "text"},
            {"machine_ui.html", "scroll"}, {"machine_ui.html", "text"}, {"guidebook", "text"},
            // 開く（解析 + 初回フレーム。BX-110 の確保量）
            {"voidwave.html", "open"}, {"surface_test.html", "open"}, {"animation_test.html", "open"}, {"media_test.html", "open"},
            {"hud_test.html", "open"}, {"item_block_test.html", "open"}, {"machine_ui.html", "open"}, {"guidebook", "open"},
            // 起動: 新しい JVM で最初に開いて 1 フレーム組むまで（暖機なし。確保量と、読み込んだクラスの数）。起動の時間は startupGate が測る
            {"showcase", "cold"}, {"voidwave.html", "cold"}, {"large-list", "cold"},
            // ソフトウェア描画（損傷範囲・タイルのラスタ）。voidwave は常時アニメーションで毎フレーム全面（BX-098 の残り②）なので、時間の掛かる 3 行のうち 1 行だけ
            {"voidwave.html", "hover", "cpu"},
            {"surface_test.html", "hover", "cpu"}, {"surface_test.html", "scroll", "cpu"}, {"surface_test.html", "text", "cpu"},
            {"animation_test.html", "hover", "cpu"}, {"animation_test.html", "text", "cpu"},
            {"media_test.html", "text", "cpu"}, {"hud_test.html", "text", "cpu"}, {"item_block_test.html", "text", "cpu"},
            {"machine_ui.html", "scroll", "cpu"}, {"machine_ui.html", "text", "cpu"}, {"guidebook", "text", "cpu"},
    };

    /** 名前に {@code only} を含む場面（空なら全て）。 */
    public static List<CostScenario> matching(String only) {
        return Stream.of(ALL).map(r -> new CostScenario(r[0], r[1], r.length > 2 ? r[2] : "null")).filter(s -> s.key().contains(only)).toList();
    }

    /** 基準値の表の行の名前。{@code cpu} の行だけ描画器の名前が付く。 */
    public String key() { return doc + " " + scenario + (backend.equals("null") ? "" : " " + backend); }
}
