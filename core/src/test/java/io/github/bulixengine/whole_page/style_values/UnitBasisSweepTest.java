package io.github.bulixengine.whole_page.style_values;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.whole_page.style_values.UnitBasisPages.Case;
import io.github.bulixengine.whole_page.style_values.UnitBasisPages.Context;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static io.github.bulixengine.whole_page.style_values.UnitBasisPages.CASES;
import static io.github.bulixengine.whole_page.style_values.UnitBasisPages.CELL_H;
import static io.github.bulixengine.whole_page.style_values.UnitBasisPages.CELL_W;
import static io.github.bulixengine.whole_page.style_values.UnitBasisPages.H;
import static io.github.bulixengine.whole_page.style_values.UnitBasisPages.W;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-399A 手順 1: 長さと色が、どの単位・どの文脈でも正しく解かれ、基準（ビューの大きさ・字の大きさ・コンテナほか）の変化に付いていくかを、
 * 絵で見る（決定: 値は基準の揃った最初の段で px に落とし、使い回しの鍵に理由を残す）。
 * <ul>
 *   <li>{@link #everyUnitMatchesThePixelPage}: 同じ長さを {@code vw}・{@code em}・{@code calc()} ほかで書いた頁が、px で書いた頁と同じ絵か
 *       （増分と最初から作った絵が同じ誤りを返す場合を捕まえる）。</li>
 *   <li>{@link #everyChangedBasisIsFollowed}: 基準を 1 つだけ変えた増分の絵と、変えた後の頁を最初から作った絵が同じか。</li>
 *   <li>{@link #everyLengthOrColorPropertyIsSwept}: 長さか色を取るプロパティが、見本の表（{@link UnitBasisPages}）に全てあるか。</li>
 * </ul>
 * 今ある違いは {@code unit-basis-exceptions.txt} に理由を付けて持つ。表に無い違いが出れば落ち、直ったのに表に残っていても落ちる。
 */
class UnitBasisSweepTest {
    private static final Path EXCEPTIONS = Path.of("core/src/test/resources/architecture_guards/unit-basis-exceptions.txt");

    /** 同じ長さ（10px）の書き方。頁の基準: ビュー 1000×1250・字 20px・根の字 40px・行 25px・根の行 50px・コンテナ 100×80。 */
    private static final String[][] UNITS = {{"vw", "1vw"}, {"vh", ".8vh"}, {"vmin", "1vmin"}, {"vmax", ".8vmax"}, {"vi", "1vi"}, {"svh", ".8svh"},
            {"em", ".5em"}, {"rem", ".25rem"}, {"lh", ".4lh"}, {"rlh", ".2rlh"}, {"cqw", "10cqw"}, {"cqh", "12.5cqh"}, {"pt", "7.5pt"},
            {"calc(em+px)", "calc(.25em + 5px)"}, {"calc(vw+px)", "calc(.5vw + 5px)"}, {"calc(px*2)", "calc(5px * 2)"}, {"max()", "max(.25em,10px)"},
            {"var()", "var(--x)"}};

    /** 変える基準: 名前・長さの書き方・頁に足す宣言（{@code .z} が変えた後）。 */
    private static final String[][] BASES = {{"ビューの幅", "1vw", ""}, {"ビューの高さ", ".8vh", ""},
            {"親の字", ".5em", ".cell{font-size:12px}.z .cell{font-size:20px}"}, {"根の字", ".25rem", "html{font-size:24px}html.z{font-size:40px}"},
            {"親の行", ".4lh", ".cell{line-height:15px}.z .cell{line-height:25px}"}, {"根の行", ".2rlh", "html{line-height:30px}html.z{line-height:50px}"},
            {"コンテナの幅", "10cqw", ".cell{width:60px}.z .cell{width:100px}"}, {"コンテナの高さ", "12.5cqh", ".cell{height:50px}.z .cell{height:80px}"},
            {"%", "10%", ".cell{width:60px;height:50px}.z .cell{width:100px;height:80px}"}, {"変数", "var(--x)", "html{--x:4px}html.z{--x:10px}"},
            {"文字色", "10px", ".cell{color:red}.z .cell{color:blue}"}, {"向き", "10px", ".z .cell{direction:rtl}"},
            {"書字方向", "10px", ".z .cell{writing-mode:vertical-rl}"}, {"画素の比", "10px", ""}};

    /** 文脈ごとの、px の値の違いが絵に出る項目の数の下限（見本の頁が値を映さなくなったら落とす。項目は足せば増える）。 */
    private static final Map<Context, Integer> LIVE_AT_LEAST = new EnumMap<>(Map.of(Context.SELF, 90, Context.BEFORE, 65, Context.FIRST_LINE, 12,
            Context.FIRST_LETTER, 25, Context.MARKER, 40, Context.PLACEHOLDER, 0, Context.INHERIT, 15, Context.KEYFRAMES, 45, Context.TRANSITION, 60));

    @Test
    void everyUnitMatchesThePixelPage() throws IOException {
        List<String> found = new ArrayList<>();
        for (Context ctx : Context.values()) {
            BitSet live = new BitSet();
            int[] want = still(ctx, UnitBasisPages.page(ctx, UnitBasisPages.PX, "blue", "", false));
            int[] other = still(ctx, UnitBasisPages.page(ctx, UnitBasisPages.OTHER_PX, "red", "", false));
            for (int i = 0; i < CASES.size(); i++) if (differs(want, other, i)) live.set(i);
            assertTrue(live.cardinality() >= LIVE_AT_LEAST.get(ctx), ctx + " で値の違いが絵に出る項目が減った: " + live.cardinality());
            for (int i = 0; i < CASES.size(); i++) if (ctx == Context.SELF && !live.get(i)) found.add("blind|self|" + CASES.get(i).name() + "|px");
            if (ctx == Context.PLACEHOLDER && live.isEmpty()) found.add("blind|placeholder|all|px");
            for (int u = 0; u < UNITS.length; u++) {
                int[] got = still(ctx, UnitBasisPages.page(ctx, UNITS[u][1], "currentcolor", "html{--x:.25rem}", false));
                for (int i = live.nextSetBit(0); i >= 0; i = live.nextSetBit(i + 1)) {
                    Case c = CASES.get(i);
                    if (c.color() && u > 0 || !differs(got, want, i)) continue; // 色は 1 度だけ見る
                    found.add("unit|" + ctx.css() + "|" + c.name() + "|" + (c.color() ? "currentcolor" : UNITS[u][0]));
                }
            }
        }
        checkAgainstExceptions(found, List.of("blind|", "unit|"));
    }

    @Test
    void everyChangedBasisIsFollowed() throws IOException {
        List<String> found = new ArrayList<>();
        for (Context ctx : Context.values()) {
            if (ctx == Context.TRANSITION) continue; // 遷移は変わる前の値から動くので、最初から作った頁と同じにならない（px の頁とだけ比べる）
            for (String[] basis : BASES) {
                String id = ctx.css() + "|%s|" + basis[0];
                try {
                    changed(ctx, basis, found);
                } catch (RuntimeException | AssertionError e) {
                    found.add("change|" + id.replace("%s", "all") + " (" + e.getClass().getSimpleName() + ")");
                }
            }
        }
        checkAgainstExceptions(found, List.of("change|"));
    }

    /** 基準 {@code basis} を変えたフレーム（変わった所だけを描く）と、その次に全部を描いたフレームを、変えた後の頁の絵と比べる。 */
    private static void changed(Context ctx, String[] basis, List<String> found) {
        String before = UnitBasisPages.page(ctx, basis[1], "currentcolor", basis[2], false);
        String after = UnitBasisPages.page(ctx, basis[1], "currentcolor", basis[2], true);
        boolean dpr = basis[0].equals("画素の比");
        int w0 = basis[0].equals("ビューの幅") ? 600 : W, h0 = basis[0].equals("ビューの高さ") ? 500 : H, scale = dpr ? 2 : 1;
        boolean resized = w0 != W || h0 != H;
        try (SoftwareRenderBackend first = new SoftwareRenderBackend(w0, h0, 1f); SoftwareRenderBackend last = new SoftwareRenderBackend(W, H, scale);
             SoftwareRenderBackend whole = new SoftwareRenderBackend(W, H, scale);
             StandaloneHost inc = open(before, w0, h0); StandaloneHost fresh = open(after, W, H)) {
            inc.frame(1000, first, true);
            if (dpr) {
                inc.resize(W, H, 2f);
                fresh.resize(W, H, 2f);
            } else if (resized) {
                inc.resize(W, H);
            } else {
                rootClass(inc, "z");
            }
            int[] partial = null;
            if (!resized && !dpr) {
                inc.frame(1016, first, false);
                partial = pixels(first, 1);
            }
            inc.frame(1032, last, true);
            fresh.frame(1032, whole, true);
            int[] got = pixels(last, scale), want = pixels(whole, scale);
            for (int i = 0; i < CASES.size(); i++) {
                String at = "|" + ctx.css() + "|" + CASES.get(i).name() + "|" + basis[0];
                if (differs(got, want, i)) found.add("change" + at);
                else if (partial != null && differs(partial, want, i)) found.add("change" + at + " (描き直しの漏れ)");
            }
        }
    }

    @Test
    void everyLengthOrColorPropertyIsSwept() throws IOException {
        // 長さか色を取る値の見本。どれかを受け取るロングハンドは、見本の表に要る
        String[] probes = {"3vw", "3vw 3vw", "currentcolor", "linear-gradient(red 3vw, blue)", "3vw 3vw red", "translateX(3vw)", "blur(3vw)",
                "inset(3vw)", "rect(3vw 3vw 3vw 3vw)"};
        Set<String> swept = new LinkedHashSet<>();
        for (Case c : CASES) {
            for (String name : c.properties()) {
                if (PropertyRegistry.get(name) == null) continue; // SVG だけのプロパティ（登録表に無い）
                Set<String> longhands = PropertyRegistry.subproperties(name);
                swept.addAll(longhands.isEmpty() ? Set.of(name) : longhands);
            }
        }
        List<String> found = new ArrayList<>();
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            if (p.isShorthand() || p.name().matches("(.*-)?(inline|block)(-.*)?|border-(start|end)-.*")) continue; // 論理のプロパティは、物理へ写ってから解かれる
            boolean takes = false;
            if (PropertyRegistry.acceptsDeclaration(p.name(), "unit-basis-sweep")) continue; // 名前を取る（currentcolor も名前として通る）
            for (String probe : probes) takes |= PropertyRegistry.acceptsDeclaration(p.name(), probe);
            if (takes && !swept.contains(p.name())) found.add("missing|all|" + p.name() + "|all");
        }
        checkAgainstExceptions(found, List.of("missing|"));
    }

    // ------------------------------------------------------------------

    /**
     * 見つけた違い {@code found}（「検査|文脈|項目|基準」）を例外の表と比べる。表の行は {@code *} で欄を省ける。見るのは {@code kinds} で始まる行。
     */
    private static void checkAgainstExceptions(List<String> found, List<String> kinds) throws IOException {
        List<String> patterns = new ArrayList<>();
        for (String line : Files.readAllLines(EXCEPTIONS, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            int reason = line.indexOf(" # ");
            assertTrue(reason > 0, "理由（「 # …」）が無い: " + line);
            String pattern = line.substring(0, reason).trim();
            assertEquals(4, pattern.split("\\|").length, "欄の数（検査|文脈|項目|基準）: " + line);
            for (String kind : kinds) if (pattern.startsWith(kind)) patterns.add(pattern);
        }
        TreeSet<String> unknown = new TreeSet<>();
        Set<String> used = new LinkedHashSet<>();
        for (String f : found) {
            boolean hit = false;
            for (String p : patterns) {
                if (!matches(p, f)) continue;
                hit = true;
                used.add(p);
            }
            if (!hit) unknown.add(f);
        }
        TreeSet<String> fixed = new TreeSet<>(patterns);
        fixed.removeAll(used);
        assertEquals("", String.join("\n", unknown), "基準の違いで絵が狂う組（" + EXCEPTIONS.getFileName() + " に無い）");
        assertEquals("", String.join("\n", fixed), "直った組が表に残っている（" + EXCEPTIONS.getFileName() + " から消す）");
    }

    private static boolean matches(String pattern, String found) {
        String[] p = pattern.split("\\|"), f = found.split("\\|");
        for (int i = 0; i < 4; i++) if (!p[i].equals("*") && !p[i].equals(f[i])) return false;
        return true;
    }

    private static StandaloneHost open(String html, int w, int h) {
        return new StandaloneHost(html, w, h, FontResolver.FALLBACK);
    }

    private static void rootClass(StandaloneHost host, String name) {
        ((HtmlElement) ((HtmlDocument) host.root().nodeDocument()).getElementById("r")).setAttribute("class", name);
    }

    /** 頁 {@code html} の絵（遷移の文脈は、始めてから半分だけ進めた絵）。 */
    private static int[] still(Context ctx, String html) {
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(W, H, 1f); StandaloneHost host = open(html, W, H)) {
            host.frame(1000, sw, true);
            if (ctx == Context.TRANSITION) {
                rootClass(host, "t");
                host.frame(1016, sw, true);
                host.frame(1516, sw, true);
            }
            return pixels(sw, 1);
        }
    }

    private static int[] pixels(SoftwareRenderBackend sw, int scale) {
        int[] out = new int[W * H];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) out[y * W + x] = sw.pixmap().get(x * scale, y * scale);
        return out;
    }

    /** 項目 {@code i} の区画の絵が違うか。 */
    private static boolean differs(int[] a, int[] b, int i) {
        int x0 = UnitBasisPages.cellX(i), y0 = UnitBasisPages.cellY(i);
        for (int y = y0; y < y0 + CELL_H; y++) for (int x = x0; x < x0 + CELL_W; x++) if (a[y * W + x] != b[y * W + x]) return true;
        return false;
    }
}
