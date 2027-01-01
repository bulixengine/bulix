package io.github.bulixengine.benchmark.regression_gates.memory_and_latency;

import io.github.bulixengine.benchmark.workloads.Workloads;
import io.github.bulixengine.test_support.TestDocuments;

import java.io.IOException;
import java.util.function.IntFunction;

/**
 * 検査が測る文書。名前の終わりの数は行（段落・カード）の数。基準値は文書の中身ごとの値なので、中身を変えたら基準値も取り直す。
 * 一覧（{@code large-list}・{@code varied-list}）はほかの計測と同じ {@link Workloads} のもの。
 */
public final class GateDocuments {
    private GateDocuments() { }

    public static String html(String doc) throws IOException {
        return switch (doc) {
            case "showcase" -> TestDocuments.read("showcase.html");
            case "voidwave.html", "animation_test.html" -> TestDocuments.read(doc);
            case "demo-showcase-nobackdrop" -> TestDocuments.read("demo-showcase.html")
                    .replace("</head>", "<style>*{backdrop-filter:none !important}</style></head>");
            case "glyph-text" -> glyphText();
            default -> {
                int dash = doc.lastIndexOf('-');
                IntFunction<String> made = switch (doc.substring(0, Math.max(0, dash))) {
                    case "large-list" -> Workloads::largeList;
                    case "varied-list" -> GateDocuments::variedList;
                    case "sibling-list" -> GateDocuments::siblingList;
                    case "class-list" -> GateDocuments::classList;
                    case "page-list" -> GateDocuments::pageList;
                    case "card-grid" -> GateDocuments::cardGrid;
                    case "page-card-grid" -> GateDocuments::pageCardGrid;
                    case "multicol" -> n -> multicol(n, false);
                    case "multicol-nested" -> n -> multicol(n, true);
                    default -> throw new IllegalArgumentException("未知の文書: " + doc);
                };
                yield made.apply(Integer.parseInt(doc.substring(dash + 1)));
            }
        };
    }

    /**
     * 文字の準備（BX-215）の文書: Latin と日本語の段落を、sans-serif・serif・太字・斜体・大きさ違い（em）で並べる。
     * 場面 {@code glyphsize} が body の font-size を毎フレーム 1/16 px ずつ替えるので、見える字は全て新しい大きさで塗り直す。
     */
    private static String glyphText() {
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
    private static String multicol(int count, boolean nested) {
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

    /** {@link Workloads#variedList} から、他のエンジンとの比較だけが使う規則を除いた文書（規則の数が再スタイルの費用を変える）。 */
    private static String variedList(int count) {
        return Workloads.variedList(count).replace(" li.fh { color: #c00 !important; }", "");
    }

    /**
     * {@link Workloads#largeList} に兄弟・位置の規則（{@code + :first-child :last-child}）を足した文書（BX-265）。途中の 1 個の挿入・削除で
     * 他の行の見た目は変わらない（{@code :nth-child(odd)} の縞は後ろの行が全部変わるので、ここでは測らない）。
     */
    private static String siblingList(int count) {
        return Workloads.largeList(count).replace("li { padding", "li + li { margin-top: 1px } li:first-child { border-top: 1px solid #ccc }"
                + " li:last-child { border-bottom: 0 } li { padding");
    }

    /** {@link Workloads#largeList} に class で掛かる規則を足した文書（BX-289 の台帳のあふれ。class の書き換えが台帳へ節ごとに届く）。 */
    private static String classList(int count) {
        return Workloads.largeList(count).replace("li { padding", "li.on { color: #a00; background: #fee } li { padding");
    }

    /** {@link Workloads#largeList} と同じ行を、内側のスクロールコンテナでなく文書（body）のスクロールに入れた文書。 */
    private static String pageList(int count) {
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
                    .append(Workloads.rowColor(i)).append("\"></div><div class=\"body\"><div class=\"name\">Item #").append(1000 + i)
                    .append("</div><div class=\"desc\">Item ").append(i).append(": a sturdy tool crafted for long expeditions, with enough text here to wrap across several lines.</div>")
                    .append("<div class=\"row\"><span class=\"price\">$").append(5 + (i * 37) % 995).append("</span><span class=\"badge\">stock ")
                    .append((i * 13) % 50).append("</span></div></div></div>");
        }
        return sb.append("</div></div></body></html>").toString();
    }

    /** {@link #cardGrid} を、内側のスクロールコンテナでなく文書のスクロールに入れた文書。 */
    private static String pageCardGrid(int count) {
        return cardGrid(count).replace(" #scroller { height: 600px; overflow-y: auto; overflow-x: hidden; }", " #scroller { }");
    }
}
