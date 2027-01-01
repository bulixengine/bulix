package io.github.bulixengine.chrome_comparison.layout_and_text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * flex・グリッドの余りの配り方が、実機の Chrome と 1/64 px まで同じ（BX-390）。表は {@code chrome_comparison/flex/shares.html} を Chrome 143 で開いて取った
 * 項目の左上で、向き（reverse・rtl）・折り返し・auto 余白・間隔・割り切れない大きさ・はみ出す大きさを組み合わせる。
 */
class FreeSpaceChromeParityTest {
    @Test
    void everyShareMatchesChrome() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> rows = Files.readAllLines(Path.of("core/src/test/resources/chrome_comparison/flex/shares.txt"));
        for (String row : rows) {
            String[] f = row.split("\\|", -1);
            StringBuilder html = new StringBuilder("<style>body{margin:0;font:13px/20px sans-serif}.b{position:relative;width:101px;height:101px}"
                    + ".i{width:10px;height:10px;flex:none}</style><div id=b class=b style='").append(f[0]).append("'>");
            for (int i = Integer.parseInt(f[1]); i > 0; i--) html.append("<div class=i style='").append(f[2]).append("'></div>");
            String now = positions(new SpikeView(html.append("</div>").toString(), 300, 300).frame());
            if (!now.equals(f[3])) bad.add(row + "\n    今 " + now);
        }
        assertTrue(rows.size() > 900, "表が短い: " + rows.size());
        assertEquals("", String.join("\n", bad.subList(0, Math.min(60, bad.size()))), bad.size() + " / " + rows.size() + " 行が Chrome と違う");
    }

    /** 余りを 2 つに分ける他の所（絶対配置の auto 余白・静的位置・表のセル・legend・文字の揃え）も同じ丸め。 */
    @Test
    void everyHalfMatchesChrome() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> rows = Files.readAllLines(Path.of("core/src/test/resources/chrome_comparison/flex/halves.txt"));
        for (String row : rows) {
            int cut = row.lastIndexOf('|');
            LayoutFragment root = new SpikeView("<style>body{margin:0;font:13px/20px sans-serif}#b{position:relative}#i{width:10px;height:10px}"
                    + "table{border-spacing:0}td{padding:0}</style>" + row.substring(0, cut), 300, 300).frame();
            float[] b = SpikeView.find(root, "b"), i = SpikeView.find(root, "i");
            String now = unit(i[0] - b[0]) + "," + unit(i[1] - b[1]);
            if (!now.equals(row.substring(cut + 1))) bad.add(row + "\n    今 " + now);
        }
        assertTrue(rows.size() > 25, "表が短い: " + rows.size());
        assertEquals("", String.join("\n", bad), bad.size() + " / " + rows.size() + " 行が Chrome と違う");
    }

    /** {@code id=b} の箱の子の左上（1/64 px）。 */
    private static String positions(LayoutFragment f) {
        if (f.box != null && f.box.node instanceof HtmlElement e && "b".equals(e.getAttribute("id"))) {
            StringBuilder sb = new StringBuilder();
            f.flow.forEach((c, x, y) -> sb.append(sb.isEmpty() ? "" : " ").append(unit(x)).append(',').append(unit(y)));
            return sb.toString();
        }
        String[] found = {null};
        if (f.flow != null) f.flow.forEach((c, x, y) -> { if (found[0] == null) found[0] = positions(c); });
        return found[0];
    }

    private static String unit(float px) {
        float u = px * 64;
        return u == Math.rint(u) ? Integer.toString((int) u) : Float.toString(u);
    }
}
