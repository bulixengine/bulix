package io.github.bulixengine.chrome_comparison.layout_and_text;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ブロックの流れの位置が、実機の Chrome と同じ（BX-369）: 余白が通り抜ける箱と float・行・流れの外の箱の並び、流れの外の箱の静的位置、行と float の順。
 * 表は {@code chrome_comparison/flow/flow.html} を Chrome 159 で開いて取った。{@code flow-different.txt} は今も違う形で、同じになったら落ちるので消す。
 */
class FlowChromeParityTest {
    private static final Path DIR = Path.of("core/src/test/resources/chrome_comparison/flow");
    private static final String HEAD = "<!DOCTYPE html><style>body{margin:0;font-size:0;line-height:0} .t{display:flow-root;width:200px;position:relative}"
            + " i{display:inline-block;height:14px;width:30px} li{list-style:none} td,fieldset,legend{padding:0} fieldset{display:flow-root;border:1px solid}</style><div class=t id=T>";

    @Test
    void everyBoxIsWhereChromePutsIt() throws IOException {
        List<String> bad = new ArrayList<>(), rows = Files.readAllLines(DIR.resolve("flow.txt"));
        List<String> different = Files.readAllLines(DIR.resolve("flow-different.txt")).stream().filter(l -> !l.isEmpty() && !l.startsWith("#")).toList();
        int known = 0;
        for (String row : rows) {
            int cut = row.lastIndexOf('|');
            String html = row.substring(0, cut), wrong = compare(html, row.substring(cut + 1));
            if (different.contains(html)) {
                known++;
                if (wrong == null) bad.add(html + "\n    Chrome と同じになった（flow-different.txt から消す）");
            } else if (wrong != null) {
                bad.add(html + "\n    " + wrong);
            }
        }
        assertTrue(rows.size() > 350, "表が短い: " + rows.size());
        assertEquals(different.size(), known, "表に無い形がある");
        assertEquals("", String.join("\n", bad), bad.size() + " / " + rows.size() + " 行が Chrome と違う");
    }

    /** 違う箱の並び（無ければ null）。{@code expected} は Chrome の {@code id x,y 幅,高さ} の並び。 */
    private static String compare(String html, String expected) {
        LayoutFragment root = new SpikeView(HEAD + html + "</div>", 420, 500).frame();
        float[] o = SpikeView.find(root, "T");
        StringBuilder out = new StringBuilder();
        for (String e : expected.split(";")) {
            String[] f = e.split("[ ,]");
            float[] r = SpikeView.find(root, f[0]);
            if (r == null) continue; // 行に跡を残さない箱（中身の無いインラインの箱）
            float[] now = {r[0] - o[0], r[1] - o[1], r[2], r[3]};
            for (int i = 0; i < 4; i++) {
                if (Math.abs(now[i] - Float.parseFloat(f[i + 1])) <= 1 / 64f) continue;
                out.append(out.isEmpty() ? "" : "; ").append(e).append(" 今 ").append(java.util.Arrays.toString(now));
                break;
            }
        }
        return out.isEmpty() ? null : out.toString();
    }
}
