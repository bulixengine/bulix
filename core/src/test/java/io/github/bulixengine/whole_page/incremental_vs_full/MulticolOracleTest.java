package io.github.bulixengine.whole_page.incremental_vs_full;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * BX-185: 段組（multicol）は中身を列の幅で組み、行と分けない箱を列に詰め、列をまたぐ箱を列ごとの断片に切り出す（{@code Multicol}）。
 * 切り出した断片は同じ箱の断片が列の数だけあり、制約に印を持つので、次のフレームの照合で箱の全体の断片として使われない。
 *
 * <ul>
 *   <li>増分と全再計算の一致: 乱数の段組の文書（列の数・幅・間隔・{@code column-fill}・{@code column-span: all}〔入れ子の箱の中も。余白つき・
 *       子をスパナーにする手も〕・入れ子の
 *       分けられる箱・枠線とパディングを持つ箱・{@code min-height} の箱・入れ子の段組〔BX-309 ①。⑤ で中の高さ auto の column-fill: auto・min-height・字を持つスパナー〕・float・位置指定の子を持つ箱・外側の
 *       マーカー〔BX-309 ②〕・flex〔行・列・折り返し〕・grid・表〔BX-309 ③〕・容器自身の行）に、1 フレーム 1〜3 手の変更（子の挿入・削除・文字の行の増減・容器の段組を外す / 戻す・列の数）を
 *       重ねて、毎フレーム最初から作った面（{@link FrameOracle}）と比べる。段組を外すフレームは、前のフレームの切り出した断片を箱の全体の断片として
 *       使い回すと割れる。</li>
 *   <li>行の保存: 列に分けても、文字の行は失われも重なりもしない（同じ文書を段組なしで列の幅で組んだ行の数と、段組の断片の行の数が一致し、
 *       列の中で行が重ならない）。</li>
 * </ul>
 */
class MulticolOracleTest {
    private static final String CSS = "<style>body{margin:0;font:16px/20px monospace} p{margin:0 0 6px} .b{height:14px;margin:3px 0}"
            + " .d{border:2px solid #333;padding:3px} .s{column-span:all;height:12px;background:#ccc} .n{margin:0}</style>";

    @Test
    void randomMulticolDocumentsMatchAFreshLayoutUnderEdits() {
        for (int seed = 1; seed <= 40; seed++) {
            Random rnd = new Random(seed);
            String container = containerStyle(rnd);
            String html = CSS + "<div id=pre>pre</div><div id=m style='" + container + "'>" + content(rnd, 3 + rnd.nextInt(8)) + "</div><div id=post>post</div>";
            try (StandaloneHost v = new StandaloneHost(html, 420, 900, FontResolver.FALLBACK)) {
                v.ui().flushInvalidation();
                assertNull(FrameOracle.firstDifference(v), "seed " + seed + " initial " + container);
                HtmlNode m = v.root().getNodeById("m");
                for (int frame = 0; frame < 6; frame++) {
                    StringBuilder ops = new StringBuilder();
                    for (int k = 0, moves = 1 + rnd.nextInt(3); k < moves; k++) ops.append(mutate(m, rnd)).append(' ');
                    v.ui().flushInvalidation();
                    assertNull(FrameOracle.firstDifference(v), "seed " + seed + " frame " + frame + " " + container + " / " + ops);
                }
            }
        }
    }

    @Test
    void columnsNeitherLoseNorOverlapLines() {
        for (int seed = 1; seed <= 40; seed++) {
            Random rnd = new Random(seed);
            int count = 2 + rnd.nextInt(3);
            // 全幅の子は列の幅が変わるので外す。外側のマーカーは直前の float の字と（段組でなくても）重なるので消し、入れ子の段組は float の横で
            // 狭まって字がはみ出すので float の下へ
            String body = content(rnd, 3 + rnd.nextInt(8)).replace("class=s", "class=x").replace("<li>", "<li style='list-style:none'>")
                    .replace("<div style='columns:2", "<div style='clear:both;columns:2");
            String multi = CSS + "<div id=m style='column-count:" + count + ";column-gap:12px;width:" + (count * 100 + (count - 1) * 12) + "px'>"
                    + body + "</div>";
            String single = CSS + "<div id=m style='width:100px'>" + body + "</div>";
            List<float[]> cols = lines(multi);
            List<float[]> flat = lines(single);
            assertEquals(flat.size(), cols.size(), "seed " + seed + " の行の数");
            for (int i = 0; i < cols.size(); i++) {
                for (int j = i + 1; j < cols.size(); j++) {
                    float[] a = cols.get(i), b = cols.get(j);
                    boolean overlap = a[0] < b[0] + b[2] - 0.01f && b[0] < a[0] + a[2] - 0.01f
                            && a[1] < b[1] + b[3] - 0.01f && b[1] < a[1] + a[3] - 0.01f;
                    assertTrue(!overlap, "seed " + seed + " の行 " + i + " と " + j + " が重なる");
                }
            }
        }
    }

    // ==========================================

    private static String containerStyle(Random rnd) {
        StringBuilder s = new StringBuilder();
        if (rnd.nextBoolean()) s.append("column-count:").append(2 + rnd.nextInt(3)).append(';');
        else s.append("column-width:").append(70 + rnd.nextInt(60)).append("px;");
        if (rnd.nextBoolean()) s.append("column-gap:").append(rnd.nextInt(20)).append("px;");
        if (rnd.nextInt(3) == 0) s.append("column-rule:").append(1 + rnd.nextInt(4)).append("px solid red;");
        if (rnd.nextInt(4) == 0) s.append("column-fill:auto;height:").append(60 + rnd.nextInt(80)).append("px;");
        if (rnd.nextInt(3) == 0) s.append("padding:").append(rnd.nextInt(8)).append("px;");
        s.append("width:").append(240 + rnd.nextInt(160)).append("px");
        return s.toString();
    }

    /** 段組の中身（{@code n} 個の子）。容器自身の行だけの中身も混ぜる。 */
    private static String content(Random rnd, int n) {
        if (rnd.nextInt(6) == 0) return words(rnd, 3 + rnd.nextInt(8));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(child(rnd, 2));
        return sb.toString();
    }

    private static String child(Random rnd, int depth) {
        int kind = rnd.nextInt(depth > 0 ? 15 : 4);
        if (kind >= 8) return parallel(rnd, kind);
        return switch (kind) {
            case 0 -> "<div class=b></div>";
            case 1 -> "<p>" + words(rnd, 1 + rnd.nextInt(6)) + "</p>";
            case 2 -> "<div class=d>" + words(rnd, 1 + rnd.nextInt(3)) + "</div>"; // 枠線とパディング（行の間で分ける。BX-309）
            case 3 -> "<div class=s" + spannerMargins(rnd) + "></div>"; // 余白はスパナーどうしだけで相殺する（BX-309 ④）
            case 4 -> {
                StringBuilder sb = new StringBuilder("<div class=n>");
                for (int i = 0, k = 1 + rnd.nextInt(3); i < k; i++) sb.append(child(rnd, depth - 1));
                yield sb.append("</div>").toString();
            }
            case 6 -> { // 枠線とパディングを持つ入れ子の箱（列でまたいで分ける。中のスパナーで前後に分かれる。BX-309）
                StringBuilder sb = new StringBuilder("<div style='border:").append(1 + rnd.nextInt(3)).append("px solid #000;padding:")
                        .append(rnd.nextInt(5)).append("px'>");
                for (int i = 0, k = 1 + rnd.nextInt(3); i < k; i++) sb.append(child(rnd, depth - 1));
                yield sb.append("</div>").toString();
            }
            case 5 -> { // 入れ子の段組（外側の列の高さで列の並びに分かれ、外側の列をまたぐ。BX-309 ①）。中の列が字より狭くならないよう 1 段だけ
                // BX-309 ⑤: 高さ auto の column-fill: auto・min-height の余り・器の切れ目で分かれる字を持つスパナー
                StringBuilder sb = new StringBuilder("<div style='columns:2;column-gap:4px")
                        .append(rnd.nextBoolean() ? ";border-top:3px solid #000" : "")
                        .append(rnd.nextInt(3) == 0 ? ";column-fill:auto" : "")
                        .append(rnd.nextInt(4) == 0 ? ";min-height:" + (40 + rnd.nextInt(160)) + "px" : "").append("'>");
                for (int i = 0, k = 1 + rnd.nextInt(4); i < k; i++) {
                    sb.append(rnd.nextInt(5) == 0 ? "<div class=s style='height:auto'><p>" + words(rnd, 2 + rnd.nextInt(8)) + "</p></div>" : child(rnd, 0));
                }
                yield sb.append("</div>").toString();
            }
            case 7 -> "<div style='min-height:" + (20 + rnd.nextInt(90)) + "px'>" + words(rnd, 1 + rnd.nextInt(2)) + "</div>"; // 中身の下の余りを列の下端で切る
            default -> "<span>" + words(rnd, 1 + rnd.nextInt(3)) + "</span>";
        };
    }

    /**
     * BX-309 ②: 列でまたいで分ける float（中身は外の流れと並ぶ）・位置指定の子を持つ相対位置の箱（子は上端の入る列の断片へ）・外側のマーカーを
     * 持つ項目（マーカーは最初の断片へ）。BX-309 ③: flex（行の項目は平行の流れ・列の項目は縦に並ぶ）・grid・表（行とセル）も列でまたいで分ける。
     */
    private static String parallel(Random rnd, int kind) {
        return switch (kind) {
            case 11 -> "<div style='display:flex;" + (rnd.nextBoolean() ? "flex-wrap:wrap;" : "") + "gap:" + rnd.nextInt(6) + "px'>"
                    + items(rnd, 2, "<div style='width:" + (40 + rnd.nextInt(6)) + "px'>", "</div>") + "</div>"; // 字（3 字）より広く、2 つで列に収まる
            case 12 -> "<div style='display:flex;flex-direction:column" + (rnd.nextBoolean() ? ";border:2px solid #000" : "") + "'>"
                    + items(rnd, 3, "<div>", "</div>") + "</div>";
            case 13 -> "<div style='display:grid;grid-template-columns:1fr 1fr;row-gap:" + rnd.nextInt(6) + "px'>"
                    + items(rnd, 3, "<div>", "</div>") + "</div>";
            case 14 -> {
                StringBuilder sb = new StringBuilder("<table style='border-spacing:2px'>");
                for (int r = 0, rows = 1 + rnd.nextInt(3); r < rows; r++) sb.append("<tr>").append(items(rnd, 2, "<td>", "</td>")).append("</tr>");
                yield sb.append("</table>").toString();
            }
            case 8 -> "<div style='float:" + (rnd.nextBoolean() ? "left" : "right") + ";width:40px'>" + words(rnd, 1 + rnd.nextInt(5)) + "</div>";
            case 9 -> "<div style='position:relative'>" + words(rnd, 1 + rnd.nextInt(4)) + "<div style='position:absolute;top:" + rnd.nextInt(60)
                    + "px;left:4px;width:10px;height:6px;background:#00f'></div></div>";
            default -> "<ul style='margin:0;padding-left:20px'><li>" + words(rnd, 1 + rnd.nextInt(4)) + "</li></ul>";
        };
    }

    /** 1〜{@code max} 個の項目（それぞれ 1〜4 行の文字か、高さの箱。表のセル・flex の行の項目は列の幅を横へはみ出さないよう 2 つまで）。 */
    private static String items(Random rnd, int max, String open, String close) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0, k = 1 + rnd.nextInt(max); i < k; i++) {
            sb.append(open).append(rnd.nextInt(4) == 0 ? "<div class=b></div>" : words(rnd, 1 + rnd.nextInt(4))).append(close);
        }
        return sb.toString();
    }

    /** スパナーの上下の余白（無し・正・負を混ぜる。BX-309 ④）。 */
    private static String spannerMargins(Random rnd) {
        return rnd.nextBoolean() ? "" : " style='margin:" + rnd.nextInt(16) + "px 0 " + (rnd.nextInt(20) - 4) + "px'";
    }

    /** {@code n} 行の文字（{@code <br>} で区切る。字の幅に依らない）。 */
    private static String words(Random rnd, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            if (i > 0) sb.append("<br>");
            sb.append("w").append(rnd.nextInt(100));
        }
        return sb.toString();
    }

    /** 段組の容器への 1 手。 */
    private static String mutate(HtmlNode m, Random rnd) {
        List<HtmlNode> kids = m.children();
        int n = kids.size();
        switch (rnd.nextInt(7)) {
            case 0 -> {
                HtmlElement p = HtmlElement.create("p");
                for (int i = 0, k = 1 + rnd.nextInt(4); i < k; i++) {
                    if (i > 0) p.appendChild(HtmlElement.create("br"));
                    p.appendChild(new HtmlText("n" + i));
                }
                int at = rnd.nextInt(n + 1);
                m.insertBefore(p, at < n ? kids.get(at) : null);
                return "insert@" + at;
            }
            case 1 -> {
                if (n == 0) return "remove-none";
                int at = rnd.nextInt(n);
                m.removeChild(kids.get(at));
                return "remove@" + at;
            }
            case 2 -> { // 段組を外す・戻す（前のフレームの切り出した断片が箱の全体として使われないこと）
                String st = m.getAttribute("style");
                if (st.startsWith("display:block;column-count:auto;column-width:auto;")) {
                    m.setAttribute("style", st.substring("display:block;column-count:auto;column-width:auto;".length()));
                    return "multicol-on";
                }
                m.setAttribute("style", "display:block;column-count:auto;column-width:auto;" + st);
                return "multicol-off";
            }
            case 3 -> {
                String st = m.getAttribute("style");
                m.setAttribute("style", st + ";column-count:" + (1 + rnd.nextInt(4)));
                return "count";
            }
            case 4 -> { // 子孫の文字の行を増やす
                HtmlNode p = firstParagraph(m);
                if (p == null) return "lines-none";
                p.appendChild(HtmlElement.create("br"));
                p.appendChild(new HtmlText("x"));
                return "lines+";
            }
            case 5 -> { // 子をスパナーにする・戻す（列の幅で組む流れへ余白を出すかが変わる。前のフレームの断片の余白を持ち越さない。BX-309 ④）
                if (n == 0) return "span-none";
                HtmlNode c = kids.get(rnd.nextInt(n));
                if (!(c instanceof HtmlElement e)) return "span-text";
                String st = e.getAttribute("style");
                boolean on = st != null && st.contains("column-span:all");
                e.setAttribute("style", on ? "margin:" + rnd.nextInt(16) + "px 0" : "column-span:all;margin:" + rnd.nextInt(16) + "px 0");
                return on ? "span-off" : "span-on";
            }
            default -> {
                if (n == 0) return "height-none";
                HtmlNode c = kids.get(rnd.nextInt(n));
                if (!(c instanceof HtmlElement e)) return "height-text";
                e.setAttribute("style", "min-height:" + (10 + rnd.nextInt(50)) + "px");
                return "height";
            }
        }
    }

    private static HtmlNode firstParagraph(HtmlNode n) {
        for (HtmlNode c : n.children()) {
            if (c instanceof HtmlElement e && "p".equals(e.tag)) return c;
            HtmlNode hit = firstParagraph(c);
            if (hit != null) return hit;
        }
        return null;
    }

    /** {@code m} の下の文字の行の矩形 {x, y, w, h}（絶対位置。空白だけの断片は除く）。 */
    private static List<float[]> lines(String html) {
        TestBoxes.Box root = TestBoxes.layout(html, 520, 900);
        List<float[]> out = new ArrayList<>();
        for (TestBoxes.Box b : TestBoxes.findAll(root, "m")) collect(b, out);
        return out;
    }

    private static void collect(TestBoxes.Box box, List<float[]> out) {
        float bx = box.runsX(), by = box.runsY();
        for (var f : box.runs()) {
            if (f.isText() && !f.text().isBlank()) out.add(new float[]{f.x() + bx, f.y() + by, f.w(), f.h()});
        }
        for (TestBoxes.Box c : box.paintChildren()) collect(c, out);
    }
}
