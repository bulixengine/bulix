package io.github.bulixengine.wpt;

import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.TransformList;
import io.github.bulixengine.test_support.page_samples.TestBoxes;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * WPT の reftest の判定の道具（BX-324 で古い版の 300 組のコーパスを外し、判定の道具と単体だけにした）: 描画・画素の比較・許容の範囲の読み取り・
 * 診断の PNG と、判定の論理の単体。WPT の段の判定は {@link WptTierRun}、常時回す組は {@link WptSmokeTest}。
 *
 * <ul>
 *   <li>「空白どうしで一致」は合格にしない（何も描けていないのを見逃さない）。</li>
 *   <li>参照が描くはずの箱（地の色）を描いていなければ、合っても・違っても {@link Verdict#SUSPECT}（BX-324）: {@code rel=match} なら
 *       両方が描き損ねて説明の文だけで合った疑い、{@code rel=mismatch} なら参照の描き損ねで違っただけの空振り（{@code blank.html} の
 *       ように何も描かない参照は、描くはずの箱が無いので空振りにしない）。</li>
 * </ul>
 * 描画は渡された書体・800×600・等倍・白い地。許容差は {@code <meta name=fuzzy>} に従う（無ければ完全一致）。
 */
public class WptReftestRatchetTest {
    public static final int W = 800, H = 600;
    /**
     * レイアウトの書体。描画はシステム書体の字形で描くので、測定もシステム書体でないと、文字列の区切り方が違うテストと参照
     * （{@code un<span></span>bro} と {@code unbro}）で字の位置が食い違う（{@link FontResolver#FALLBACK} は概算の幅しか返さない）。
     */
    public static final FontResolver FONTS = io.github.bulixengine.core.l1_base.text.font.SystemFonts.system();
    public static final long T0 = 10_000L;
    private static final Pattern FUZZY = Pattern.compile("<meta[^>]+name=[\"']?fuzzy[\"']?[^>]*content=[\"']([^\"']*)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern MAXDIFF = Pattern.compile("maxDifference=(\\d+)(?:-(\\d+))?");
    private static final Pattern TOTALPX = Pattern.compile("totalPixels=(\\d+)(?:-(\\d+))?");

    /**
     * 結果: 合格 / 不一致 / 空白 / 例外 / 時間切れ（レイアウトが終わらない）/ 判定しない（JS が要る。{@link WptLayoutCheck}）/
     * 合ったが参照が描くはずの箱を描いていない（説明の文だけで合った疑い。合格に数えない）。
     */
    public enum Verdict { PASS, MISMATCH, BLANK, ERROR, HANG, UNJUDGED, SUSPECT }

    /** 描いた絵と、その絵の箱の木（{@link #paintedAsRequested} が読む）。 */
    record Drawn(Pixmap pixmap, TestBoxes.Box boxes) {}

    /** 文書を描く（箱の木 → 断片木 → 描画用の木 → 表示リスト → ソフトウェア描画。テストも参照も同じ経路）。 */
    public static Pixmap render(String html) {
        return render(html, FONTS, null);
    }

    /**
     * {@link #render(String)} の書体と画像を渡す形（WPT の木から資源を読む {@link WptTierRun}）。画像の画素数の解決など文脈の値は
     * 呼び手が入れる。{@code images} が null なら背景の画像などを描かない。
     */
    public static Pixmap render(String html, FontResolver fonts, io.github.bulixengine.core.l4_paint.image_resources.ImageProvider images) {
        return drawn(html, fonts, images).pixmap();
    }

    /** {@link #render(String, FontResolver, io.github.bulixengine.core.l4_paint.image_resources.ImageProvider)} の絵と箱の木。 */
    static Drawn drawn(String html, FontResolver fonts, io.github.bulixengine.core.l4_paint.image_resources.ImageProvider images) {
        Drawn onWhite = draw(html, fonts, images, 0xFFFFFFFF);
        Pixmap p = onWhite.pixmap();
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) if (p.get(x, y) != 0xFFFFFFFF) return onWhite;
        Drawn bare = draw(html, fonts, images, 0);
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) if (bare.pixmap().get(x, y) != 0) return onWhite;
        return bare;
    }

    /**
     * 地の色 {@code base}（事前乗算の前の ARGB）に描く。{@link #render} はブラウザと同じく白い地に描く: 透明な地に描いて後から白に重ねると、
     * 半透明の塗りが 2 つ重なる画素（字の縁と下線）で 8 ビットの丸めの順が変わり、作者が白い背景を置いた文書と置かない文書が 1 違う
     * （WPT の {@code selectors/not-links}。M3g の完了ゲートで直した）。白い地しか無い絵だけ透明な地で描き直し、何も描いていなければ
     * 透明な絵を返す（{@link #compare} は透明な絵を「何も描けていない」と見る。白い地に白を描いた文書は描いたものとして数える）。
     */
    private static Drawn draw(String html, FontResolver fonts, io.github.bulixengine.core.l4_paint.image_resources.ImageProvider images, int base) {
        io.github.bulixengine.core.l5_host.document_loading.Document doc = DocumentLoader.parseDocument(html, "", W, H);
        io.github.bulixengine.core.l2_document.dom.InteractionState state = new io.github.bulixengine.core.l2_document.dom.InteractionState();
        if (doc.root instanceof io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument hd) hd.setInteractionState(state);
        SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f).fonts(fonts).clearColor(base); // 字の形も同じ書体から引く
        if (images != null) b.images(images);
        // 画像は描く前に読み終えている（ブラウザは load の後に撮る）: <img> と背景の層の固有の大きさを木の画像から引く（BX-323B）
        io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.Frame frame = io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, W, H, Map.of(),
                new io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState(), fonts, state, images == null ? null : io.github.bulixengine.core.l2_document.box_tree.box_types.ViewImages.of(images::intrinsicSize, images::svg,
                        src -> { var img = images.load(src, 0, 0); return img == null ? null : img.pixmap(); }),
                false); // ブラウザの WPT の撮り方（スクロールバーを隠す）と同じく、ビューポートのスクロールバーは描かない（BX-356）
        b.render(frame.renderFrameAt(T0));
        return new Drawn(b.pixmap(), TestBoxes.root(frame));
    }

    /**
     * {@code <meta name=fuzzy>} の許容の範囲（wptrunner と同じ）: 色の成分ごとの差の最大 {@code [minDiff, maxDiff]} と、差のある画素の数
     * {@code [minTotal, maxTotal]}。
     */
    record Fuzzy(int minDiff, int maxDiff, int minTotal, int maxTotal) {
        static final Fuzzy NONE = new Fuzzy(0, 0, 0, 0);
    }

    /**
     * {@code <meta name=fuzzy content="maxDifference=0-2;totalPixels=0-20">}（短い形 {@code "0-2;0-20"}・1 つの値 {@code "2"} も）の範囲。
     * 参照の URL を前に置いたもの（{@code "ref.html:0-2;0-20"}）は、{@code refName} がその URL で終わるときだけ使う。無ければ {@link Fuzzy#NONE}。
     */
    static Fuzzy fuzzy(String html, String refName) {
        Matcher m = FUZZY.matcher(html);
        Fuzzy any = null, keyed = null;
        while (m.find()) {
            String c = m.group(1).trim();
            String key = null;
            int colon = c.indexOf(':');
            if (colon > 0 && !c.substring(0, colon).contains("=") && !c.substring(0, colon).matches("[\\d\\s-]+")) {
                key = c.substring(0, colon).trim();
                c = c.substring(colon + 1);
            }
            Fuzzy f = parseFuzzy(c);
            if (f == null) continue;
            if (key == null) any = f;
            else if (refName != null && refName.endsWith(key.startsWith("/") ? key : key.replaceFirst("^\\./", ""))) keyed = f;
        }
        return keyed != null ? keyed : any != null ? any : Fuzzy.NONE;
    }

    static Fuzzy fuzzy(String html) {
        return fuzzy(html, null);
    }

    private static Fuzzy parseFuzzy(String c) {
        Matcher a = MAXDIFF.matcher(c), b = TOTALPX.matcher(c);
        int[] d, t;
        if (a.find() || b.find()) {
            a.reset();
            b.reset();
            d = a.find() ? range(a.group(1), a.group(2)) : new int[]{0, 0};
            t = b.find() ? range(b.group(1), b.group(2)) : new int[]{0, 0};
        } else {
            String[] parts = c.split(";");
            if (parts.length != 2) return null;
            try {
                d = range(parts[0].trim());
                t = range(parts[1].trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return new Fuzzy(d[0], d[1], t[0], t[1]);
    }

    /** 1 つの値はちょうどその値（WPT の docs/writing-tests/reftests.md。範囲は両端を含む）。 */
    private static int[] range(String lo, String hi) {
        int a = Integer.parseInt(lo.trim());
        return hi == null ? new int[]{a, a} : new int[]{a, Integer.parseInt(hi.trim())};
    }

    /** 短い形の 1 つの範囲（{@code "0-2"} か {@code "2"}）。 */
    private static int[] range(String s) {
        int dash = s.indexOf('-');
        return dash < 0 ? range(s, null) : range(s.substring(0, dash).trim(), s.substring(dash + 1).trim());
    }

    /** premultiplied ARGB を白い地（ブラウザのキャンバスの既定）へ合成した不透明色。 */
    public static int overWhite(int pm) {
        int ia = 255 - (pm >>> 24);
        int r = Math.min(255, ((pm >>> 16) & 0xFF) + ia), g = Math.min(255, ((pm >>> 8) & 0xFF) + ia), b = Math.min(255, (pm & 0xFF) + ia);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    /**
     * 両者を白い地に合成して比べる（WPT はキャンバスが白い状態で画面を撮る）。合否は wptrunner と同じ: 差の無い画素だけなら
     * 許容の下限が 0 のとき合格、そうでなければ色の成分の差の最大と差のある画素の数がどちらも範囲の内。「何も描けていない」の判定は
     * 合成前に取る: テストが何も描いていなければ {@link Verdict#BLANK}（白地に白を描いた組は描いたものとして数える）。
     */
    static Verdict compare(Pixmap test, Pixmap ref, Fuzzy f) {
        boolean anyInk = false;
        int differing = 0, maxDiff = 0;
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int a0 = test.get(x, y), r0 = ref.get(x, y);
                if (a0 != 0) anyInk = true;
                int a = overWhite(a0), r = overWhite(r0);
                if (a == r) continue;
                int d = 0;
                for (int sh = 0; sh < 32; sh += 8) d = Math.max(d, Math.abs(((a >>> sh) & 0xFF) - ((r >>> sh) & 0xFF)));
                maxDiff = Math.max(maxDiff, d);
                differing++;
            }
        }
        if (!anyInk) return Verdict.BLANK;
        boolean pass = (differing == 0 && f.minTotal() == 0) || (maxDiff == 0 && f.minDiff() == 0)
                || (f.minDiff() <= maxDiff && maxDiff <= f.maxDiff() && f.minTotal() <= differing && differing <= f.maxTotal());
        return pass ? Verdict.PASS : Verdict.MISMATCH;
    }

    /**
     * {@code rel=mismatch}: 1 画素でも違えば合格（テストが何も描けていなければ {@link Verdict#BLANK}。何も描かない参照
     * {@code blank.html} と比べて「何かを描いた」を確かめるテストがあるので、参照の空白は咎めない。参照の描き損ねは
     * {@link #paintedAsRequested}）。
     */
    static Verdict compareMismatch(Pixmap test, Pixmap ref) {
        boolean anyInk = false, differs = false;
        for (int y = 0; y < H && !(anyInk && differs); y++) {
            for (int x = 0; x < W; x++) {
                int a0 = test.get(x, y);
                if (a0 != 0) anyInk = true;
                if (overWhite(a0) != overWhite(ref.get(x, y))) differs = true;
            }
        }
        return !anyInk ? Verdict.BLANK : differs ? Verdict.PASS : Verdict.MISMATCH;
    }

    /**
     * 参照の文書が、地の色を宣言した見える箱を描いたか（BX-324）: 不透明に近い・白でない地の色を持ち、変形・透明・隠す指定の無い、
     * 画面の内の大きさのある箱の矩形に、白でない画素が 1 つも無ければ描き損ねた。不透明な地の色を持つ子孫が覆うかもしれない箱
     * （表のセルの中の白い {@code div}）は見ない。描き損ねた参照との比較は合っても違っても当てにならないので、合格に数えない
     * （{@link Verdict#SUSPECT}）。
     */
    static boolean paintedAsRequested(Drawn d) {
        return d.boxes() == null || firstUnpainted(d.boxes(), d.pixmap(), 0) == null;
    }

    private static TestBoxes.Box firstUnpainted(TestBoxes.Box b, Pixmap p, int depth) {
        var st = b.style() == null ? null : b.style().typed();
        if (st == null || st.visual.opacity < 1f || st.inherited.visibility != io.github.bulixengine.core.l2_document.css.keyword_types.Visibility.VISIBLE
                || !TransformList.isNone(st.visual.transform) || !TransformList.isNone(st.visual.translate)
                || !TransformList.isNone(st.visual.rotate) || !TransformList.isNone(st.visual.scale)) {
            return null; // 隠す・動かす・透かす部分木の画素は箱の矩形から読めない
        }
        int bg = st.backgroundColor();
        if (depth >= 2 && !b.isAnonymous && (bg >>> 24) >= 0xC0 && (bg & 0xFFFFFF) != 0xFFFFFF && !hasOpaqueDescendant(b)) {
            int x0 = Math.max(0, (int) Math.ceil(b.x())), y0 = Math.max(0, (int) Math.ceil(b.y()));
            int x1 = Math.min(W, (int) Math.floor(b.x() + b.w())), y1 = Math.min(H, (int) Math.floor(b.y() + b.h()));
            if (x1 - x0 >= 2 && y1 - y0 >= 2 && !inked(p, x0, y0, x1, y1)) return b;
        }
        // 中身は切り抜かれる（overflow・paint containment）か動く。ビューポート（根の箱。BX-356 からスクロールの箱）は撮るときにスクロールせず、
        // 箱の矩形を画面の縁で切って読むので下りる
        if (depth > 0 && (b.isScrollContainer() || st.facts.overflowX != io.github.bulixengine.core.l2_document.css.keyword_types.Overflow.VISIBLE
                || st.facts.overflowY != io.github.bulixengine.core.l2_document.css.keyword_types.Overflow.VISIBLE)) {
            return null;
        }
        for (TestBoxes.Box c : b.paintChildren()) {
            TestBoxes.Box hit = firstUnpainted(c, p, depth + 1);
            if (hit != null) return hit;
        }
        return null;
    }

    private static boolean hasOpaqueDescendant(TestBoxes.Box b) {
        for (TestBoxes.Box c : b.paintChildren()) {
            var st = c.style() == null ? null : c.style().typed();
            if (st != null && (st.backgroundColor() >>> 24) >= 0xC0 || hasOpaqueDescendant(c)) return true;
        }
        return false;
    }

    private static boolean inked(Pixmap p, int x0, int y0, int x1, int y1) {
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) if (overWhite(p.get(x, y)) != 0xFFFFFFFF) return true;
        return false;
    }

    static TreeSet<String> readList(Path file) throws IOException {
        TreeSet<String> out = new TreeSet<>();
        if (!Files.exists(file)) return out;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) if (!line.isBlank() && !line.startsWith("#")) out.add(line.trim());
        return out;
    }

    public static void writePng(Pixmap p, Path file) throws IOException {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(W, H, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        int[] px = new int[W * H];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) px[y * W + x] = overWhite(p.get(x, y));
        img.setRGB(0, 0, W, H, px, 0, W);
        javax.imageio.ImageIO.write(img, "png", file.toFile());
    }

    // ---- 判定ロジックの単体 ----

    private static Pixmap solid(int argb) {
        Pixmap p = new Pixmap(W, H);
        for (int y = 0; y < 10; y++) for (int x = 0; x < 10; x++) p.set(x, y, argb);
        return p;
    }

    @Test
    void identicalInkPasses() {
        assertEquals(Verdict.PASS, compare(solid(0xFF00FF00), solid(0xFF00FF00), Fuzzy.NONE));
    }

    @Test
    void differenceFailsUnlessFuzzyAllowsIt() {
        assertEquals(Verdict.MISMATCH, compare(solid(0xFF00FF00), solid(0xFF00FE00), Fuzzy.NONE));
        assertEquals(Verdict.PASS, compare(solid(0xFF00FF00), solid(0xFF00FE00), new Fuzzy(0, 1, 0, 100)));
        assertEquals(Verdict.MISMATCH, compare(solid(0xFF00FF00), solid(0xFF00FE00), new Fuzzy(0, 1, 0, 99)), "差のある画素数が上限を超える");
        // 範囲は下限も見る（wptrunner）: 差が下限に届かなければ不合格。ただし差が全く無く下限が 0 なら合格
        assertEquals(Verdict.MISMATCH, compare(solid(0xFF00FF00), solid(0xFF00FE00), new Fuzzy(2, 5, 0, 100)), "差の最大が下限より小さい");
        assertEquals(Verdict.PASS, compare(solid(0xFF00FF00), solid(0xFF00FF00), new Fuzzy(0, 5, 10, 100)), "差が無く色の下限が 0");
        assertEquals(Verdict.MISMATCH, compare(solid(0xFF00FF00), solid(0xFF00FF00), new Fuzzy(1, 5, 10, 100)), "差が無いが両方の下限が 0 でない");
    }

    @Test
    void blankAgainstBlankIsNotAPass() {
        assertEquals(Verdict.BLANK, compare(new Pixmap(W, H), new Pixmap(W, H), Fuzzy.NONE));
        assertEquals(Verdict.BLANK, compareMismatch(new Pixmap(W, H), solid(0xFF00FF00)));
    }

    @Test
    void whiteInkMatchesTheWhiteCanvas() {
        // ブラウザのキャンバスは白い。白地に白を描いたテストは何も描かない参照と一致する（描いているので空白扱いにはしない）
        assertEquals(Verdict.PASS, compare(solid(0xFFFFFFFF), new Pixmap(W, H), Fuzzy.NONE));
        assertEquals(Verdict.BLANK, compare(new Pixmap(W, H), solid(0xFFFFFFFF), Fuzzy.NONE));
    }

    /**
     * 文書はブラウザと同じく白い地に描く: 半透明の塗りが 2 つ重なる画素（字の縁と下線。WPT の {@code selectors/not-links}）は、透明な地に描いて
     * 後から白に重ねると 8 ビットの丸めの順が変わり、作者が白い背景を置いた文書と 1 違った（M3g の完了ゲートで直した）。何も描かない文書は
     * 今までどおり透明な絵（{@link Verdict#BLANK}）で、白い地に白を描いた文書は描いたものとして数える。
     */
    @Test
    void documentsAreDrawnOnTheWhiteCanvas() {
        String boxes = "<div style='position:absolute;left:0;top:0;width:40px;height:40px;background:rgba(0,0,238,0.5)'></div>"
                + "<div style='position:absolute;left:20px;top:20px;width:40px;height:40px;background:rgba(0,0,238,0.6)'></div>";
        String onWhite = "<html><body style='margin:0'><div style='background:white;height:80px'>" + boxes + "</div></body></html>";
        String bare = "<html><body style='margin:0'><div style='height:80px'>" + boxes + "</div></body></html>";
        assertEquals(Verdict.PASS, compare(render(onWhite), render(bare), Fuzzy.NONE), "作者の白い背景の有無で重なりの色が変わる");
        assertEquals(Verdict.BLANK, compare(render("<html><body></body></html>"), render(bare), Fuzzy.NONE), "何も描かない文書");
        assertEquals(Verdict.PASS, compare(render("<html><body style='background:white'></body></html>"), render("<html><body></body></html>"),
                Fuzzy.NONE), "白い地に白を描いた文書は描いたものとして数える");
    }

    @Test
    void fuzzyMetaIsParsed() {
        assertEquals(new Fuzzy(0, 2, 0, 20), fuzzy("<meta name=fuzzy content=\"maxDifference=0-2;totalPixels=0-20\">"));
        assertEquals(Fuzzy.NONE, fuzzy("<html></html>"));
        assertEquals(new Fuzzy(15, 15, 300, 300), fuzzy("<meta name=fuzzy content=\"15;300\">"), "1 つの値はちょうどその値");
        assertEquals(new Fuzzy(10, 15, 200, 300), fuzzy("<meta name=\"fuzzy\" content=\"10-15;200-300\">"));
        assertEquals(new Fuzzy(0, 3, 0, 9), fuzzy("<meta name=fuzzy content=\"maxDifference=0-3;totalPixels=0-9\">"
                + "<meta name=fuzzy content=\"b-ref.html:0-1;0-5\">", "css/x/a-ref.html"), "参照の名前つきは、その参照のときだけ");
        assertEquals(new Fuzzy(0, 1, 0, 5), fuzzy("<meta name=fuzzy content=\"maxDifference=0-3;totalPixels=0-9\">"
                + "<meta name=fuzzy content=\"b-ref.html:0-1;0-5\">", "css/x/b-ref.html"));
    }

    @Test
    void theEngineDistinguishesDifferentRenderings() {
        String a = "<html><body style='margin:0'><div style='width:50px;height:50px;background:green'></div></body></html>";
        String b = "<html><body style='margin:0'><div style='width:60px;height:50px;background:green'></div></body></html>";
        assertEquals(Verdict.PASS, compare(render(a), render(a), Fuzzy.NONE));
        assertEquals(Verdict.MISMATCH, compare(render(a), render(b), Fuzzy.NONE));
        assertEquals(Verdict.PASS, compareMismatch(render(a), render(b)));
    }
}
