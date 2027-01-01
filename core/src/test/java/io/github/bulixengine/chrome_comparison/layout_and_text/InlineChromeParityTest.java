package io.github.bulixengine.chrome_comparison.layout_and_text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.BidiText;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.UnaryOperator;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * 行の中の配置が、実機の Chrome と 1/64 px まで同じ（BX-345）。表は {@code scripts/chrome-recordings/inline-chrome.mjs} が Chrome で測った、要素の border box
 * （行に割れた箱は行ごと）・スクロールの範囲・文字の続きごとの左上。
 */
class InlineChromeParityTest {
    static final FontResolver AHEM = new SystemFonts(List.of(new SystemFonts.Face(Path.of("core/src/test/resources/wpt/smoke/tree/fonts/Ahem.ttf"), 0,
            Set.of("ahem"), "Ahem", 400, false, 5)), Locale.ROOT);

    /** 行の中の float（{@code LineFloats}）・float の横の文字・float を含む縮小して合わせる幅（⑱）。 */
    @Test
    void everyFloatAndWordSitsWhereChromePutsIt() throws IOException {
        compare("floats", 300, InlineChromeParityTest::sorted, PLACES);
    }

    /** 空白・タブ・改行・行末の空白・揃えて折り返す行（⑲）。 */
    @Test
    void everySpaceAndTabTakesTheRoomChromeGivesIt() throws IOException {
        compare("white-space", 1000, InlineChromeParityTest::sorted, PLACES);
    }

    /** 右から左の字・数字・{@code unicode-bidi} の分離と埋め込みと上書きを混ぜた行の、字の並び（㉑）。 */
    @Test
    void mixedDirectionsReadInTheOrderChromeShows() throws IOException {
        compare("order", 500, s -> s, (v, root) -> {
            List<Glyph> glyphs = new ArrayList<>();
            glyphs(root, 0, glyphs);
            glyphs.sort(Comparator.comparingDouble(Glyph::x));
            return '"' + String.join("", glyphs.stream().map(Glyph::text).toList()) + '"';
        });
    }

    /** あふれた行の切り方（{@code LineEllipsis}。㉒）を、描いた画素の 5px おきの色で。 */
    @Test
    void overflowingLinesAreCutWhereChromeCutsThem() throws IOException {
        compare("ellipsis", 500, s -> s, (v, root) -> '"' + colors(v.html) + '"');
    }

    /** 行の箱の飾り（{@code ::first-line}・{@code ::first-letter} の背景、縦の揃え、引用符、マーカー、効果。㉓）を、描いた画素の 5px おきの色で。 */
    @Test
    void boxesOnALineArePaintedWhereChromePaintsThem() throws IOException {
        compare("decor", 300, s -> s, (v, root) -> '"' + colors(v.html) + '"');
    }

    /** 200×100 に描いた色（x = 2, 7, …、y = 5, 15, …。行は / で切り、末の白は除く。色の名前は表の頭の説明）。 */
    private static String colors(String html) {
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(200, 100, 1f).fonts(AHEM).clearColor(0xFFFFFFFF); StandaloneHost h = new StandaloneHost(html, 200, 100, AHEM)) {
            h.frame(1000, sw, true);
            StringBuilder out = new StringBuilder();
            for (int y = 5; y < 100; y += 10) {
                StringBuilder row = new StringBuilder();
                for (int x = 2; x < 200; x += 5) {
                    int c = sw.pixmap().get(x, y);
                    row.append(switch (c & 0xFFFFFF) {
                        case 0xFF0000 -> 'r';
                        case 0x00FF00 -> 'g';
                        case 0x0000FF -> 'b';
                        case 0xFF00FF -> 'm';
                        case 0xFFFF00 -> 'y';
                        case 0x00FFFF -> 'c';
                        case 0xFFFFFF -> '.';
                        default -> '?';
                    });
                }
                out.append(row.toString().replaceAll("\\.+$", "")).append('/');
            }
            return out.toString().replaceAll("/+$", "");
        }
    }

    /** 1 続きに描く字（描く順。空白は除く）と、その左端。 */
    private record Glyph(float x, String text) { }

    private static void glyphs(LayoutFragment f, float x, List<Glyph> out) {
        float cx = x + f.insetLeft;
        if (f.lines != null) {
            for (LineFragment l : f.lines) {
                for (int i = 0; i < l.pieces().length; i++) {
                    LinePiece p = l.pieces()[i];
                    out.add(new Glyph(cx + l.x() + p.x(), BidiText.visualRun(p.string(), l.rtl(i)).replace(" ", "")));
                }
                for (PlacedFragment a : l.atoms()) glyphs(a.frag(), cx + l.x() + a.x(), out);
            }
        }
        if (f.flow != null) f.flow.forEach((c, x1, y1) -> glyphs(c, cx + x1, out));
    }

    private static final BiFunction<SpikeView, LayoutFragment, String> PLACES = (v, root) -> sorted(String.join(" ", places(v, root)));

    /** 表 {@code name} の全ての行を比べる。わざと違える形は {@code <name>-different.txt} に理由ごとに書く（同じになった形が残っていれば落とす）。 */
    private static void compare(String name, int atLeast, UnaryOperator<String> measured, BiFunction<SpikeView, LayoutFragment, String> laidOut) throws IOException {
        Path file = Path.of("core/src/test/resources/chrome_comparison/inline/" + name + "-different.txt");
        List<String> different = Files.exists(file) ? Files.readAllLines(file).stream().filter(l -> l.startsWith("\"")).toList() : List.of();
        List<String> bad = new ArrayList<>();
        String head = null;
        int rows = 0;
        for (String line : Files.readAllLines(Path.of("core/src/test/resources/chrome_comparison/inline/" + name + ".txt"))) {
            if (line.startsWith("# head ")) head = line.substring(7);
            if (line.startsWith("#")) continue;
            rows++;
            int cut = line.indexOf("\" => ");
            String html = unquoted(line.substring(1, cut));
            SpikeView v = new SpikeView("<!DOCTYPE html>" + head + "<body>" + html, 400, 300, AHEM);
            LayoutFragment root = v.frame();
            String want = measured.apply(line.substring(cut + 5)), now = laidOut.apply(v, root);
            boolean listed = different.contains(line.substring(0, cut + 1));
            if (now.equals(want) == listed) bad.add((listed ? "[同じになった] " : "") + line.substring(1, cut) + "\n    Chrome " + want + "\n    今     " + now);
            assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(root), html);
        }
        assertTrue(rows >= atLeast, "表が短い: " + rows);
        assertEquals("", String.join("\n", bad), bad.size() + " / " + rows + " 行が Chrome と違う");
    }

    /** JSON の文字列の中身を戻す（表の {@code \\"}・{@code \\n}・{@code \\t}・{@code \\\\} だけ）。 */
    private static String unquoted(String s) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\') c = switch (s.charAt(++i)) {
                case 'n' -> '\n';
                case 't' -> '\t';
                default -> s.charAt(i);
            };
            out.append(c);
        }
        return out.toString();
    }

    private static String sorted(String places) {
        String[] f = places.split(" ");
        for (int i = 0; i + 1 < f.length; i += 2) if (f[i].startsWith("#")) f[i + 1] = joined(f[i + 1]);
        return String.join("  ", IntStream.range(0, f.length / 2).mapToObj(i -> f[2 * i] + " " + f[2 * i + 1]).sorted().toList());
    }

    /** 行ごとの箱 {@code x,y,幅,高さ;…} のうち、同じ行で隣り合うものを 1 つにする（ぶら下がる空白を別の箱に分けるかは描いた形に出ない）。 */
    private static String joined(String boxes) {
        List<double[]> out = new ArrayList<>();
        for (String b : boxes.split(";")) {
            double[] r = Arrays.stream(b.split(",")).mapToDouble(Double::parseDouble).toArray();
            double[] p = out.isEmpty() ? null : out.get(out.size() - 1);
            if (p == null || p[1] != r[1] || p[3] != r[3] || p[0] + p[2] != r[0] && r[0] + r[2] != p[0]) {
                out.add(r);
                continue;
            }
            p[0] = Math.min(p[0], r[0]);
            p[2] += r[2];
        }
        return String.join(";", out.stream().map(r -> n((float) r[0]) + "," + n((float) r[1]) + "," + n((float) r[2]) + "," + n((float) r[3])).toList());
    }

    /** {@code #id} と行ごとの {@code x,y,幅,高さ}、{@code %id} とスクロールの範囲、文字の続き（空白で切る）ごとの {@code "文字" x,y}。 */
    private static List<String> places(SpikeView v, LayoutFragment root) {
        List<String> out = new ArrayList<>();
        for (char c = 'a'; c <= 'z'; c++) {
            String id = String.valueOf(c);
            float[] r = SpikeView.find(root, id);
            List<float[]> boxes = r != null ? List.of(r) : SpikeView.spans(root, id);
            if (!boxes.isEmpty()) out.add("#" + id + " " + String.join(";", boxes.stream().map(b -> n(b[0]) + "," + n(b[1]) + "," + n(b[2]) + "," + n(b[3])).toList()));
            float[] scroll = r == null ? null : v.scrollRange(root, id);
            if (scroll != null) out.add("%" + id + " " + Math.round(scroll[0]) + "," + Math.round(scroll[1]));
        }
        words(root, 0, 0, out);
        return out;
    }

    private static void words(LayoutFragment f, float x, float y, List<String> out) {
        float cx = x + f.insetLeft, cy = y + f.insetTop;
        if (f.lines != null) {
            for (LineFragment l : f.lines) {
                for (LinePiece p : l.pieces()) {
                    String t = p.string();
                    float em = p.text().style.facts.fontStyle.fontSizePx();
                    for (int i = 0; i < t.length(); ) {
                        int b = i;
                        while (b < t.length() && " \t\n".indexOf(t.charAt(b)) < 0) b++;
                        if (b > i) out.add('"' + t.substring(i, b) + "\" " + n(cx + l.x() + p.x() + i * em) + "," + n(cy + l.y() + p.top()));
                        i = b + 1;
                    }
                }
                for (PlacedFragment a : l.atoms()) words(a.frag(), cx + l.x() + a.x(), cy + l.y() + a.y(), out);
            }
        }
        if (f.flow != null) f.flow.forEach((c, x1, y1) -> words(c, cx + x1, cy + y1, out));
        if (f.oof != null) for (PlacedFragment p : f.oof) words(p.frag(), x + p.x(), y + p.y(), out);
    }

    private static String n(float v) {
        double u = Math.round(v * 64) / 64.0;
        return u == Math.rint(u) ? Long.toString((long) u) : Double.toString(u);
    }
}
