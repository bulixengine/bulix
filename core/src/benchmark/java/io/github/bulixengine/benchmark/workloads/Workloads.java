package io.github.bulixengine.benchmark.workloads;

import io.github.bulixengine.benchmark.engine_comparison.BenchScenarios;
import io.github.bulixengine.benchmark.engine_comparison.CompareRunMain;
import io.github.bulixengine.test_support.TestDocuments;
import io.github.bulixengine.core.l2_document.dom.html_parser.MarkdownParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 計測の代表文書。{@code PerformanceBenchmarkTest} と同じ 3 文書を使い、数値を見比べられるようにする。
 * 作業ディレクトリはリポジトリ直下（Gradle タスクが設定する）。
 */
public final class Workloads {

    public static final int VIEWPORT_W = 800;
    public static final int VIEWPORT_H = 600;
    public static final String SHOWCASE = "showcase";
    public static final String GUIDEBOOK = "guidebook";
    public static final String LARGE_LIST = "large-list";
    /** 行ごとにデザイン（余白・色・枠・文字サイズ・文章の長さ・入れ子）が違う {@code varied-list-N}。共有できるスタイルがほぼ無い最悪側の比較用。 */
    public static final String VARIED_LIST = "varied-list";
    /**
     * 3 つの class が順に並ぶ {@code uniform-list-N}（長さは {@code em}）。照合の結果が同じ要素が多い良い側の比較用（BX-289。同じ照合の結果の
     * 要素は 1 回の組み立ての間、算出スタイルを共有する）。
     */
    public static final String UNIFORM_LIST = "uniform-list";
    /**
     * 共通の {@code position:relative} の下に兄弟 N 個、各兄弟に 2×2 の absolute を 1 個置いた {@code oof-siblings-N}（計画書 §4.2。BX-313B）。偶数番目の
     * 兄弟は不透明度 .5（流れの外の箱を兄弟の層へ通す項を 1 つずつ受ける）、奇数番目は 1（包含ブロックが置いて子の並びへ差し込む）。
     */
    public static final String OOF_SIBLINGS = "oof-siblings";
    /**
     * {@link #LARGE_LIST} と同じ行を {@code #scroller} に入れず、文書の全体（ビューポート）でスクロールする {@code page-list-N}（BX-356）。
     * 内側の箱のスクロールと比べる行。
     */
    public static final String PAGE_LIST = "page-list";
    /**
     * 大きな表・grid・flex（BX-353。計画書 BX-354 の負荷と同じ 560px のスクロールの箱）。{@code table-N} は 4 列の行 N 本、{@code grid-N} は
     * 4 列の grid の項目 N 個、{@code flex-N} は縦の flex の項目 N 個。行・項目の id は {@code item-N}、hover で背景が変わる。
     */
    public static final String TABLE = "table";
    public static final String GRID = "grid";
    public static final String FLEX = "flex";

    private Workloads() { }

    public static String html(String name) {
        try {
            return switch (name) {
                case SHOWCASE -> read("showcase.html");
                case GUIDEBOOK -> MarkdownParser.toHtml(read("guidebook.md"));
                case LARGE_LIST -> largeList(500);
                default -> {
                    if (name.endsWith(".html")) yield read(name); // 同梱の実文書（voidwave.html など）をそのまま使う
                    if (name.startsWith(UNIFORM_LIST + "-")) yield uniformList(Integer.parseInt(name.substring(UNIFORM_LIST.length() + 1)));
                    if (name.startsWith(VARIED_LIST + "-")) yield variedList(Integer.parseInt(name.substring(VARIED_LIST.length() + 1)));
                    if (name.startsWith(PAGE_LIST + "-")) yield pageList(Integer.parseInt(name.substring(PAGE_LIST.length() + 1)));
                    if (name.startsWith(OOF_SIBLINGS + "-")) yield oofSiblings(Integer.parseInt(name.substring(OOF_SIBLINGS.length() + 1)));
                    if (name.startsWith(TABLE + "-")) yield table(Integer.parseInt(name.substring(TABLE.length() + 1)));
                    if (name.startsWith(GRID + "-")) yield grid(Integer.parseInt(name.substring(GRID.length() + 1)));
                    if (name.startsWith(FLEX + "-")) yield flex(Integer.parseInt(name.substring(FLEX.length() + 1)));
                    if (isList(name)) yield largeList(name.equals(LARGE_LIST) ? 500 : Integer.parseInt(name.substring(LARGE_LIST.length() + 1)));
                    throw new IllegalArgumentException("未知の文書: " + name);
                }
            };
        } catch (IOException e) {
            throw new IllegalStateException("文書を読めない（作業ディレクトリはリポジトリ直下か）: " + name, e);
        }
    }

    /** {@code large-list} または {@code large-list-N}（N 行）か。 */
    public static boolean isList(String name) { return name.equals(LARGE_LIST) || name.startsWith(LARGE_LIST + "-") || name.startsWith(VARIED_LIST + "-")
            || name.startsWith(UNIFORM_LIST + "-") || name.startsWith(PAGE_LIST + "-"); }

    private static String read(String file) throws IOException {
        return TestDocuments.read(file);
    }

    /**
     * 文書の全要素へ同じ書体を強制する規則を足す（エンジン間で書体を揃えた比較用）。最初の {@code <style>} の先頭に入れ、
     * 無ければ末尾に {@code <style>} を足す。Chrome との比較（{@link BenchScenarios#documentText}）はこの結果の本文をそのまま Chrome へ渡す。
     */
    public static String withFont(String html, String family) {
        String rule = "* { font-family: " + family + " !important; } ";
        int i = html.indexOf("<style>");
        if (i >= 0) return html.substring(0, i + 7) + rule + html.substring(i + 7);
        return html + "<style>" + rule + "</style>";
    }

    /** {@code count} 行のリストを {@code #scroller}（スクロールコンテナ）に入れた高密度文書。行の id は {@code item-N}。 */
    public static String largeList(int count) {
        StringBuilder sb = new StringBuilder();
        sb.append("<html><head><style>body { margin: 8px; } ul { list-style: none; padding: 0; } li { padding: 4px; border-bottom: 1px solid #ccc; }</style></head><body>");
        sb.append("<div id=\"scroller\" style=\"height: 400px; overflow-y: auto;\"><ul>");
        for (int i = 1; i <= count; i++) {
            sb.append("<li id=\"item-").append(i).append("\">Row item #").append(i).append(" with description text</li>");
        }
        sb.append("</ul></div></body></html>");
        return sb.toString();
    }

    /** {@link #PAGE_LIST} の文書: {@link #largeList} の行を body の直下に置く（スクロールするのはビューポート）。 */
    public static String pageList(int count) {
        return largeList(count).replace("<div id=\"scroller\" style=\"height: 400px; overflow-y: auto;\">", "<div id=\"scroller\">");
    }

    /** {@link #TABLE}・{@link #GRID}・{@link #FLEX} の文書か。 */
    public static boolean isContainer(String name) {
        return name.startsWith(TABLE + "-") || name.startsWith(GRID + "-") || name.startsWith(FLEX + "-");
    }

    private static StringBuilder container(String css, String open) {
        return new StringBuilder().append("<html><head><style>body { margin: 8px; } ").append(css)
                .append("</style></head><body><div id=\"scroller\" style=\"height: 560px; overflow-y: auto;\">").append(open);
    }

    /**
     * {@link #TABLE} の文書: 4 列の表（{@code border-collapse}、自動の列の幅）。最初の列は 120px を下限にし、文字の場面の短い値で列の幅が
     * 変わらないようにする（1 件の変更が全体の列の幅を変える場面は別に測る）。
     */
    public static String table(int count) {
        StringBuilder sb = container("table { border-collapse: collapse; width: 100%; } td { padding: 3px 6px; border-bottom: 1px solid #ccc; }"
                + " td:first-child { width: 120px; } tr:hover { background: #eef; } ", "<table><tbody>");
        for (int i = 1; i <= count; i++) {
            sb.append("<tr id=\"item-").append(i).append("\"><td>Row #").append(i).append("</td><td>name ").append(i % 97).append("</td><td>")
              .append(i * 37 % 1000).append("</td><td>").append((i & 1) == 0 ? "open" : "closed").append("</td></tr>");
        }
        return sb.append("</tbody></table></div></body></html>").toString();
    }

    /** {@link #GRID} の文書: 4 列の grid（{@code repeat(4, 1fr)}・隙間 4px）。 */
    public static String grid(int count) {
        StringBuilder sb = container("#grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 4px; } .cell { padding: 4px;"
                + " background: #f6f6f6; border: 1px solid #ddd; } .cell:hover { background: #eef; } ", "<div id=\"grid\">");
        for (int i = 1; i <= count; i++) sb.append("<div id=\"item-").append(i).append("\" class=\"cell\">Cell #").append(i).append(" text</div>");
        return sb.append("</div></div></body></html>").toString();
    }

    /** {@link #FLEX} の文書: 縦の flex（{@code flex-direction: column}）。 */
    public static String flex(int count) {
        StringBuilder sb = container("#list { display: flex; flex-direction: column; } .row { padding: 4px; border-bottom: 1px solid #ccc; }"
                + " .row:hover { background: #eef; } ", "<div id=\"list\">");
        for (int i = 1; i <= count; i++) {
            sb.append("<div id=\"item-").append(i).append("\" class=\"row\">Row #").append(i).append(" with description text</div>");
        }
        return sb.append("</div></div></body></html>").toString();
    }

    /** {@link #UNIFORM_LIST} の文書: 行は 3 つの class の繰り返しで、余白と行の高さを {@code em} で書く。 */
    public static String uniformList(int count) {
        StringBuilder sb = new StringBuilder(count * 90 + 512);
        sb.append("<html><head><style>body { margin: 8px; } ul { list-style: none; padding: 0; } li { padding: .3em .5em; margin-bottom: .2em;"
                + " border-bottom: 1px solid #ccc; line-height: 1.4em; } li.r1 { background: #eef; } li.r2 { color: #224; } b { margin-left: .5em; }"
                + "</style></head><body><div id=\"scroller\" style=\"height: 400px; overflow-y: auto;\"><ul>");
        for (int i = 1; i <= count; i++) {
            sb.append("<li id=\"item-").append(i).append("\" class=\"r").append(i % 3).append("\">Row item #").append(i)
                    .append(" with description text <b>b</b></li>");
        }
        return sb.append("</ul></div></body></html>").toString();
    }

    /** {@link #OOF_SIBLINGS} の文書。 */
    public static String oofSiblings(int count) {
        StringBuilder sb = new StringBuilder(count * 110 + 128).append("<html><body style=\"margin:0\"><div style=\"position:relative\">");
        for (int i = 0; i < count; i++) {
            sb.append("<div style=\"opacity:").append(i % 2 == 0 ? ".5" : "1")
              .append("\"><div style=\"position:absolute;width:2px;height:2px;background:blue\"></div></div>");
        }
        return sb.append("</div></body></html>").toString();
    }

    private static final String[] PALETTE = {"#fff", "#eef", "#fee", "#efe", "#ffe", "#eff", "#fef", "#dde", "#edd", "#ded", "#eed"};
    private static final String[] BORDER = {"#ccc", "#99c", "#c99", "#9c9", "#cc9", "#9cc", "#c9c", "#888"};
    /** 行（カード）{@code i} の色。淡い色を順に使う。 */
    public static String rowColor(int i) { return PALETTE[i % PALETTE.length]; }

    private static final String LOREM = "alpha beta gamma delta epsilon zeta eta theta iota kappa ";

    /**
     * 行ごとにデザインが違う {@code count} 行のリスト。インラインの style だけで決め（クラスでスタイルを共有しない）、
     * 余白・背景・左の枠・下の枠・文字サイズ（em で相対）・文章の長さ（折り返す行もある）・入れ子（バッジ・太字・サブ行）を行の番号から決める。
     * 行の先頭は文字（text シナリオが先頭の文字の節を書き換える）。Chrome 側（{@code chrome-trial.js}）は {@code CompareRunMain export} が書いたこの関数の出力のファイルを読む。
     */
    public static String variedList(int count) {
        StringBuilder sb = new StringBuilder();
        sb.append("<html><head><style>body { margin: 8px; } ul { list-style: none; padding: 0; } li { border-bottom: 1px solid #ccc; } li:hover { color: #c00 !important; } li.fh { color: #c00 !important; }</style></head><body>");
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
        sb.append("</ul></div></body></html>");
        return sb.toString();
    }

    /** {@code varied-list-N} などの文書を HTML ファイルに書く（ブラウザ側の計測が読む）。引数: 文書名 出力先。 */
    public static void main(String[] args) throws IOException {
        Files.writeString(Path.of(args[1]), html(args[0]), StandardCharsets.UTF_8);
    }
}