package io.github.bulixengine.chrome_comparison.input_and_editing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.cssom.ScrollIntoViewOptions;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * {@code scrollIntoView} の引数ごとの着く所を、実機の Chrome の表（{@code chrome_comparison/activation/chrome-scroll-into-view.txt}。{@code scripts/chrome-recordings/scroll-into-view.mjs}）と突き合わせる
 * （BX-376）。頁の形は表の {@code page} の行にある。
 */
class ScrollIntoViewChromeParityTest {
    private static final Path TABLE = Path.of("core/src/test/resources/chrome_comparison/activation/chrome-scroll-into-view.txt");

    /** わざと違える形と理由。 */
    private static final Map<String, String> DIFFERENT = new LinkedHashMap<>();

    static {
        DIFFERENT.put("rtlbox", "右から左の箱のスクロールの原点は左（計画書 §1.4 の制限。Chrome は右を 0 とし、左へ負に進む）");
        DIFFERENT.put("vrlbox", "縦書きの、右から積む箱も同じ");
    }

    @Test
    void everyAlignmentLandsWhereChromeDoes() throws IOException {
        TreeMap<String, List<String>> wrong = new TreeMap<>();
        Set<String> differs = new HashSet<>();
        int rows = 0;
        View view = null;
        try {
            for (String line : Files.readAllLines(TABLE)) {
                if (line.startsWith("#")) continue;
                if (line.startsWith("page ")) {
                    if (view != null) view.close();
                    view = BulixEngine.html(line.substring(line.indexOf(' ', 5) + 1)).size(400, 300).systemFonts(false).manualTime().build();
                    view.frame(0, true);
                    continue;
                }
                rows++;
                int arrow = line.indexOf(" => ");
                String key = line.substring(0, arrow), want = line.substring(arrow + 4), shape = key.substring(0, key.indexOf(' ')), got = go(view.window().getDocument(), key);
                if (got.equals(want)) continue;
                if (DIFFERENT.containsKey(shape)) differs.add(shape);
                else wrong.computeIfAbsent(shape, k -> new ArrayList<>()).add(key + "\n      Chrome " + want + "\n      今     " + got);
            }
        } finally {
            if (view != null) view.close();
        }
        assertTrue(rows >= 900, "表の件数が少ない: " + rows);
        StringBuilder out = new StringBuilder();
        wrong.forEach((name, list) -> out.append("\n").append(name).append(" ").append(list.size()).append("\n    ").append(String.join("\n    ", list)));
        assertEquals("", out.toString());
        assertEquals(DIFFERENT.keySet(), differs, "もう違わない形の理由は消す");
    }

    /** 組 1 つ（{@code 形 x,y (引数)}）を行い、箱ごとの位置を返す。 */
    private static String go(Document d, String key) {
        String[] k = key.split(" ", 3), from = k[1].split(",");
        List<Element> boxes = new ArrayList<>();
        for (Node n : d.querySelectorAll("#o,#s")) boxes.add((Element) n);
        boxes.add(d.getScrollingElement());
        for (Element e : boxes) e.scrollTo(Double.parseDouble(from[0]), Double.parseDouble(from[1]));
        Element t = d.getElementById("t");
        String how = k[2].substring(1, k[2].length() - 1);
        if (how.isEmpty()) t.scrollIntoView();
        else if (how.equals("true") || how.equals("false")) t.scrollIntoView(how.equals("true"));
        else t.scrollIntoView(new ScrollIntoViewOptions().setBlock(how.substring(0, how.indexOf(','))).setInline(how.substring(how.indexOf(',') + 1)));
        StringBuilder out = new StringBuilder();
        for (Element e : boxes) out.append(out.isEmpty() ? "" : " ").append(e.getId().isEmpty() ? "view" : e.getId()).append(' ').append(n(e.getScrollLeft())).append(',').append(n(e.getScrollTop()));
        return out.toString();
    }

    private static String n(double v) { return v == Math.rint(v) ? Long.toString((long) v) : Double.toString(v); }
}
