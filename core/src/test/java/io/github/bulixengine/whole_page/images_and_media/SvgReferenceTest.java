package io.github.bulixengine.whole_page.images_and_media;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * BX-323B ②: 文書の中の {@code <clipPath>}・{@code <mask>} を指す {@code clip-path: url(#id)}・{@code mask-image: url(#id)}（CSS Masking 1 §6.1・
 * §7.1）。座標は参照する要素の枠の箱が基準（{@code userSpaceOnUse} は左上が原点の CSS px、{@code objectBoundingBox} は 0〜1）。以前は参照を
 * 読まず、{@code clip-path} は切らず、{@code mask-image} は届かない画像として層を描かなかった（マスクを外して素のまま描いた）。
 */
class SvgReferenceTest {
    private static final int W = 200, H = 160, WHITE = 0xFFFFFFFF, RED = 0xFFFF0000;
    /** 50×50 の不透明な黒の正方形の {@code data:} の SVG。 */
    private static final String SQUARE = "data:image/svg+xml,"
            + "<svg xmlns='http://www.w3.org/2000/svg' width='50' height='50'><rect width='50' height='50'/></svg>".replace("<", "%3C").replace(">", "%3E").replace("'", "%27").replace(" ", "%20");
    private static final String BOX = "<div id='d' style='position:absolute;left:20px;top:20px;width:100px;height:100px;background:red;%s'></div>";

    @Test
    void aClipPathReferenceClipsInTheBorderBoxUserSpace() {
        int[] px = render(BOX.formatted("clip-path:url(#c)") + "<svg height='0'><clipPath id='c'><rect x='20' y='20' width='40' height='30'/></clipPath></svg>");
        assertEquals(40 * 30, count(px, RED), "子の矩形だけが残る");
        assertEquals(RED, px[(20 + 20) * W + 20 + 20], "矩形の左上（枠の箱の左上から 20px）");
        assertEquals(WHITE, px[(20 + 10) * W + 20 + 10], "矩形の外は切る");
    }

    @Test
    void objectBoundingBoxUnitsScaleWithTheBorderBoxAndQuotedUrlsWork() {
        int[] px = render(BOX.formatted("clip-path:url(\"#c\")")
                + "<svg height='0'><clipPath id='c' clipPathUnits='objectBoundingBox'><rect width='.5' height='.25'/></clipPath></svg>");
        assertEquals(50 * 25, count(px, RED));
        int[] circle = render(BOX.formatted("clip-path:url(#c)")
                + "<svg height='0'><clipPath id='c' clipPathUnits='objectBoundingBox'><circle cx='.5' cy='.5' r='.5'/></clipPath></svg>");
        assertEquals(Math.PI * 50 * 50, count(circle, RED), 200, "単位の円は箱の大きさで平らにする（0〜1 の座標のまま辺にすると角張る）");
    }

    /** 子は和集合。向きの逆な 2 つの多角形を {@code nonzero} の巻き数でそのまま重ねると、重なりが 0 になって穴が開く。 */
    @Test
    void childrenAreUnitedWhateverTheirWinding() {
        int[] px = render(BOX.formatted("clip-path:url(#c)") + "<svg height='0'><clipPath id='c'>"
                + "<polygon points='0,0 60,0 60,60 0,60'/><polygon points='40,40 40,100 100,100 100,40'/></clipPath></svg>");
        assertEquals(60 * 60 * 2 - 20 * 20, count(px, RED));
        assertEquals(RED, px[(20 + 50) * W + 20 + 50], "重なりも残る");
    }

    /** 子が 1 つならその子の {@code clip-rule}（{@code <clipPath>} から継ぐ）で塗る。 */
    @Test
    void theClipRuleOfTheChildDecidesTheHole() {
        String hole = "<polygon points='0 0, 100 0, 100 100, 0 100, 0 20, 80 20, 80 80, 20 80, 20 20, 0 20'%s/>";
        int[] even = render(BOX.formatted("clip-path:url(#c)") + "<svg height='0'><clipPath id='c'>" + hole.formatted(" clip-rule='evenodd'") + "</clipPath></svg>");
        assertEquals(WHITE, even[(20 + 50) * W + 20 + 50], "evenodd は内側の輪を穴にする");
        int[] inherited = render(BOX.formatted("clip-path:url(#c)") + "<svg height='0'><clipPath id='c' clip-rule='evenodd'>" + hole.formatted("")
                + "</clipPath></svg>");
        assertEquals(WHITE, inherited[(20 + 50) * W + 20 + 50], "clipPath の clip-rule を継ぐ");
        int[] nonzero = render(BOX.formatted("clip-path:url(#c)") + "<svg height='0'><clipPath id='c'>" + hole.formatted("") + "</clipPath></svg>");
        assertEquals(RED, nonzero[(20 + 50) * W + 20 + 50], "nonzero は同じ向きの輪を塗る");
    }

    /**
     * {@code <clipPath>} の子の CSS の変換は {@code transform-origin} のまわりに掛ける（{@code clip-path-svg-child-transform-origin}。文書の要素の
     * {@code clip-path: url(#id)} を解く {@code SvgClipPaths} も {@code SvgTransforms#of} を通る）。以前は原点を 0 0 に置いた。
     */
    @Test
    void aChildRotatesAboutItsTransformOrigin() {
        String clip = "<style>#r { transform: rotate(90deg); transform-origin: %s }</style><svg height='0'>"
                + "<clipPath id='c'><rect id='r' x='10' width='40' height='40'/></clipPath></svg>";
        // (40,0) を中心に回す: 矩形 x 10〜50・y 0〜40 は x 0〜40・y -30〜10 へ。箱の中は 40×10
        int[] about = render(BOX.formatted("clip-path:url(#c)") + clip.formatted("40px 0"));
        assertEquals(40 * 10, count(about, RED));
        assertEquals(RED, about[(20 + 5) * W + 20 + 20]);
        assertEquals(0, count(render(BOX.formatted("clip-path:url(#c)") + clip.formatted("0 0")), RED), "0 0 で回すと箱の左の外");
    }

    @Test
    void aMissingOrNonClipPathReferenceDoesNotClipButAnEmptyClipPathClipsEverything() {
        assertEquals(100 * 100, count(render(BOX.formatted("clip-path:url(#nothing)")), RED), "無い要素は切らない");
        assertEquals(100 * 100, count(render(BOX.formatted("clip-path:url(#m)") + "<svg height='0'><mask id='m'><rect width='10' height='10'/></mask></svg>"),
                RED), "clipPath でない要素は切らない");
        assertEquals(0, count(render(BOX.formatted("clip-path:url(#c)") + "<svg height='0'><clipPath id='c'></clipPath></svg>"), RED),
                "形の無い clipPath は全てを切る");
    }

    /** {@code <mask>} は既定で明るさ × 不透明度（{@code mask-type: luminance}）。白は通し、50% の灰色は半分通す。 */
    @Test
    void aMaskReferenceUsesLuminanceByDefault() {
        int[] px = render(BOX.formatted("mask-image:url(#m)") + "<svg height='0'><mask id='m'><rect width='50' height='100' fill='white'/>"
                + "<rect x='50' width='50' height='100' fill='rgb(128,128,128)'/></mask></svg>");
        assertEquals(RED, px[70 * W + 40], "白い所は通す");
        int half = px[70 * W + 100];
        assertTrue(((half >> 8) & 0xFF) > 100 && ((half >> 8) & 0xFF) < 160, "灰色は半分通す: " + Integer.toHexString(half));
        assertEquals(0, count(render(BOX.formatted("mask-image:url(#m)") + "<svg height='0'><mask id='m'><rect width='100' height='100' fill='black'/></mask></svg>"),
                RED), "黒は通さない（不透明でも明るさが 0）");
    }

    /** {@code mask-type: alpha} は中身の不透明度だけを使い、{@code mask-mode} の {@code alpha}・{@code luminance} は {@code mask-type} より先。 */
    @Test
    void maskTypeAndMaskModeChooseAlphaOrLuminance() {
        String black = "<svg height='0'><mask id='m'%s><rect width='100' height='100' fill='black'/></mask></svg>";
        assertEquals(100 * 100, count(render(BOX.formatted("mask-image:url(#m)") + black.formatted(" style='mask-type:alpha'")), RED));
        assertEquals(100 * 100, count(render(BOX.formatted("mask-image:url(#m);mask-mode:alpha") + black.formatted("")), RED));
        assertEquals(0, count(render(BOX.formatted("mask-image:url(#m);mask-mode:luminance") + black.formatted(" style='mask-type:alpha'")), RED));
    }

    /**
     * 領域は {@code <mask>} の {@code x}・{@code y}・{@code width}・{@code height}（{@code maskUnits} の既定は {@code objectBoundingBox} の −10%・−10%・
     * 120%・120%）。{@code userSpaceOnUse} の領域は枠の箱の外の影にも掛かり、{@code mask-clip}・{@code mask-repeat} は使わない。
     */
    @Test
    void theMaskRegionComesFromTheMaskElementNotFromTheLayerProperties() {
        String shadowed = BOX.formatted("box-shadow:0 0 0 15px red;mask-image:url(#m);mask-repeat:repeat;mask-size:10px 10px");
        int[] px = render(shadowed + "<svg height='0'><mask id='m' maskUnits='userSpaceOnUse' x='-15' y='-15' width='50' height='130'>"
                + "<rect x='-15' y='-15' width='200' height='200' fill='white'/></mask></svg>");
        assertEquals(RED, px[60 * W + 10], "左の影（枠の箱の外）は領域の中");
        assertEquals(WHITE, px[60 * W + 100], "領域の外は通さない（mask-size の敷き詰めを使わない）");
        assertEquals(50 * 130, count(px, RED));
        int[] defaults = render(shadowed + "<svg height='0'><mask id='m'><rect x='-50' y='-50' width='300' height='300' fill='white'/></mask></svg>");
        assertEquals(120 * 120, count(defaults, RED), "既定の領域は枠の箱の −10%〜110%（影の 15px のうち 10px）");
    }

    /** {@code <mask>} でない要素・無い要素を指す層は透明な黒（何も通さない）。以前はマスクを外して素のまま描いた。 */
    @Test
    void aLayerThatPaintsNothingLetsNothingThrough() {
        assertEquals(0, count(render(BOX.formatted("mask-image:url(#c)") + "<svg height='0'><clipPath id='c'><rect width='50' height='50'/></clipPath></svg>"),
                RED));
        assertEquals(0, count(render(BOX.formatted("mask-image:url(#nothing)") + "<p>x</p>"), RED));
        assertEquals(100 * 50, count(render(BOX.formatted("mask-image:url(#nothing), linear-gradient(black 50%, transparent 50%)")), RED),
                "ほかの層が描けばその層だけで透かす");
    }

    /** 参照先の中身が変わったら、参照する要素は作り直され、最初から変えた後の文書で開いた面と同じ画素になる。 */
    @Test
    void changingTheReferencedContentRedrawsTheReferrer() {
        String clip = BOX.formatted("clip-path:url(#c)") + "<svg height='0'><clipPath id='c'><rect id='r' width='%s' height='30'/></clipPath></svg>";
        assertIncrementalMatchesFresh(clip.formatted("40"), clip.formatted("70"), v -> element(v, "r").setAttribute("width", "70"));
        String mask = BOX.formatted("mask-image:url(#m)") + "<svg height='0'><mask id='m'><rect id='r' width='%s' height='30' fill='white'/></mask></svg>";
        assertIncrementalMatchesFresh(mask.formatted("40"), mask.formatted("70"), v -> element(v, "r").setAttribute("width", "70"));
    }

    /**
     * inline の {@code <svg>} の要素が別の {@code <svg>} の {@code <mask>} を引く（WPT mask-image-3i の形）。引いた要素の中身・id の付け替えで
     * {@code <svg>} を写し直す（箱の組み立てが写しの引いた id を参照の表へ載せる）。以前は部分木の id だけを引き、マスクを無いものとして描いた。
     */
    @Test
    void anInlineSvgFollowsAMaskInAnotherSvg() {
        String page = "<svg height='0'><mask id='%s'><rect id='r' width='%s' height='30' fill='white'/></mask></svg>"
                + "<svg width='100' height='100' style='position:absolute;left:20px;top:20px'><rect width='100' height='100' fill='red' mask='url(#m)'/></svg>";
        assertEquals(40 * 30, count(render(page.formatted("m", "40")), RED));
        assertIncrementalMatchesFresh(page.formatted("m", "40"), page.formatted("m", "70"), v -> element(v, "r").setAttribute("width", "70"));
        assertIncrementalMatchesFresh(page.formatted("x", "40"), page.formatted("m", "40"), v -> element(v, "x").setAttribute("id", "m"));
    }

    /** inline の SVG の要素のマスクの層の文書の外の画像（箱の組み立てがビューの読み方から引いて写しに載せる）を、位置・繰り返しで敷いて透かす。 */
    @Test
    void anInlineSvgElementMasksWithAnImage() {
        String page = "<svg width='100' height='100' style='position:absolute;left:20px;top:20px'><rect width='100' height='100' fill='red'"
                + " style=\"mask-image:url(" + SQUARE + ");mask-repeat:no-repeat;mask-position:50px 50px\"/></svg>";
        int[] px = render(page);
        assertEquals(50 * 50, count(px, RED));
        assertEquals(RED, px[(20 + 75) * W + 20 + 75]);
        assertEquals(WHITE, px[(20 + 25) * W + 20 + 25]);
    }

    /** inline の SVG の要素のマスクの層の勾配は、描き手を呼ぶ描画が渡す口（Gradients#tile）が HTML の層と同じく塗る（以前は数えなかった）。 */
    @Test
    void anInlineSvgElementMasksWithAGradient() {
        String page = "<svg width='100' height='100' style='position:absolute;left:20px;top:20px'><rect width='100' height='100' fill='red'"
                + " style='mask-image:linear-gradient(to right, black 50%, transparent 50%)'/></svg>";
        int[] px = render(page);
        assertEquals(50 * 100, count(px, RED));
        assertEquals(RED, px[(20 + 50) * W + 20 + 25]);
        assertEquals(WHITE, px[(20 + 50) * W + 20 + 75]);
    }

    /**
     * HTML の要素が引く {@code <mask>} の中の要素のマスクの層の文書の外の画像も、ビューの画像の読み方から引く（以前は写しが画像の口を持たず、
     * 層が 1 つだけで解けないとしてマスクしなかった）。
     */
    @Test
    void aReferencedMaskDrawsTheImageLayersOfItsContents() {
        String page = BOX.formatted("mask-image:url(#m)") + "<svg height='0'><mask id='m'><rect width='100' height='100' fill='white'"
                + " style=\"mask-image:url(" + SQUARE + ");mask-repeat:no-repeat\"/></mask></svg>";
        int[] px = render(page);
        assertEquals(50 * 50, count(px, RED));
        assertEquals(RED, px[(20 + 25) * W + 20 + 25]);
    }

    /**
     * HTML の要素が引く {@code <mask>} が部分木の外の要素（別の {@code <svg>} の図形を {@code <use>}）を引くとき、その要素の変化と id の付け替えでも
     * 参照する要素を作り直す（以前は参照先の部分木だけを見て、前の形のまま描いた）。
     */
    @Test
    void aReferencedMaskFollowsTheElementsItUsesFromOutside() {
        String page = BOX.formatted("mask-image:url(#m)") + "<svg height='0'><mask id='m'><use href='#shape'/></mask></svg>"
                + "<svg height='0'><rect id='%s' width='%s' height='30' fill='white'/></svg>";
        assertEquals(40 * 30, count(render(page.formatted("shape", "40")), RED));
        assertIncrementalMatchesFresh(page.formatted("shape", "40"), page.formatted("shape", "70"),
                v -> element(v, "shape").setAttribute("width", "70"));
        assertIncrementalMatchesFresh(page.formatted("x", "40"), page.formatted("shape", "40"), v -> element(v, "x").setAttribute("id", "shape"));
    }

    /**
     * 参照先の {@code <mask>} の中の要素のマスクの層の画像が後から届いたら、参照の表が写し直して参照する要素を作り直す。{@code display:none} の
     * {@code <svg>} の中の {@code <mask>} も参照できる（CSS Masking 1 §7.2。中の要素は箱を持たないので、参照の表が参照先を知らせる）。
     */
    @Test
    void aReferencedMaskRedrawsWhenTheImageOfItsContentsArrives() {
        String html = "<style>html,body{margin:0;background:#fff}</style>" + BOX.formatted("mask-image:url(#m)")
                + "<svg style='display:none'><mask id='m'><rect width='100' height='100' fill='white'"
                + " style='mask-image:url(late.png);mask-repeat:no-repeat'/>"
                + "</mask></svg>";
        io.github.bulixengine.core.l1_base.raster.Pixmap square = new io.github.bulixengine.core.l1_base.raster.Pixmap(50, 50);
        java.util.Arrays.fill(square.pixels(), 0xFF000000);
        boolean[] ready = {false};
        ImageProvider late = (src, w, h) -> ready[0] && "late.png".equals(src) ? new ImageProvider.Image(square, 50, 50) : null;
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            v.images(late);
            v.frame(1000, cpu, true);
            assertEquals(100 * 100, count(java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H), RED), "届く前は層が 1 つだけで解けずマスクしない");
            ready[0] = true;
            v.ui().imagesArrived();
            v.frame(1016, cpu, true);
            assertEquals(50 * 50, count(java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H), RED), "届いた画像で切る");
        }
    }

    /** 参照の id の要素が後から現れた・外れた（{@code id} の付け替え・削除）ときも作り直す。 */
    @Test
    void theReferenceFollowsTheIdThatResolves() {
        String page = BOX.formatted("clip-path:url(#c)") + "<svg height='0'><clipPath id='%s'><rect width='40' height='30'/></clipPath></svg>";
        assertIncrementalMatchesFresh(page.formatted("x"), page.formatted("c"), v -> element(v, "x").setAttribute("id", "c"));
        assertIncrementalMatchesFresh(page.formatted("c"), page.formatted("x"), v -> element(v, "c").setAttribute("id", "x"));
        String removed = BOX.formatted("clip-path:url(#c)") + "<svg id='s' height='0'></svg>";
        assertIncrementalMatchesFresh(page.formatted("c"), removed, v -> {
            HtmlNode cp = element(v, "c");
            cp.parent().removeChild(cp);
        });
    }

    /**
     * 参照する要素を足しては外す画面（一覧の行など）で、外れた要素を参照の表が覚え続けない。参照先が変わらない間は表の掃除の機会が無く、
     * 外した要素が文書ごと残った。
     */
    @Test
    void removedReferrersAreNotRetained() {
        String html = "<style>html,body{margin:0}</style><div id='list'></div><svg height='0'><clipPath id='c'><rect width='9' height='9'/></clipPath></svg>";
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            long now = 1000;
            v.frame(now, cpu, true);
            java.lang.ref.WeakReference<HtmlNode> first = null;
            for (int i = 0; i < 300; i++) {
                var doc = (HtmlDocument) v.root().nodeDocument();
                HtmlNode row = (HtmlNode) doc.createElement("div");
                row.setAttribute("style", "width:20px;height:20px;background:red;clip-path:url(#c)");
                element(v, "list").appendChild(row);
                v.frame(now += 16, cpu, true);
                if (first == null) first = new java.lang.ref.WeakReference<>(row);
                element(v, "list").removeChild(row);
                v.frame(now += 16, cpu, true);
            }
            for (int i = 0; i < 50 && first.get() != null; i++) {
                System.gc();
                Thread.onSpinWait();
            }
            org.junit.jupiter.api.Assertions.assertNull(first.get(), "外した参照する要素は回収される");
            assertEquals(0, count(java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H), RED));
        }
    }

    /** {@code <svg height="0">} は高さ 0（以前は寸法 0 を「無い」として 150 で埋め、{@code <defs>} だけの svg が 150px を取った）。 */
    @Test
    void anSvgWithAZeroHeightTakesNoHeight() {
        TestBoxes.Box root = TestBoxes.layout("<style>body{margin:0}svg{display:block}</style><svg id='s' height='0'></svg><div id='d'>x</div>", 300, 200);
        assertEquals(0f, TestBoxes.find(root, "s").h(), 0.01f);
        assertEquals(300f, TestBoxes.find(root, "s").w(), 0.01f, "幅は既定の物の大きさの 300");
        assertEquals(0f, TestBoxes.find(root, "d").y(), 0.01f);
    }

    /** GPU の描画器も同じ形と画素になる（クリップは同じ多角形の図形、マスクは同じ画素の項目）。 */
    @Test
    void theGpuRendererDrawsTheSameReferences() {
        String html = "<html><body style='margin:0;background:#fff'>" + BOX.formatted("clip-path:url(#c)")
                + BOX.formatted("left:120px;mask-image:url(#m)").replace("id='d'", "id='e'")
                + "<svg height='0'><clipPath id='c'><circle cx='50' cy='50' r='40'/></clipPath>"
                + "<mask id='m'><rect width='50' height='100' fill='white'/></mask></svg></body></html>";
        io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend gl;
        try {
            gl = io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends.gl(W + 60, H, 1f);
        } catch (Throwable t) {
            org.junit.jupiter.api.Assumptions.abort("OpenGL を使えない: " + t);
            return;
        }
        try {
            io.github.bulixengine.core.l5_host.live_view.frame_pipeline.SoftwareRendering.renderHtml(html, W + 60, H, 10_000L, gl);
            SoftwareRenderBackend ref = io.github.bulixengine.core.l5_host.live_view.frame_pipeline.SoftwareRendering.renderHtml(html, W + 60, H, 1f, 10_000L);
            for (int[] at : new int[][]{{70, 70}, {25, 25}, {140, 70}, {200, 70}}) {
                assertEquals(ref.pixmap().get(at[0], at[1]), gl.pixmap().get(at[0], at[1]), "(" + at[0] + ", " + at[1] + ")");
            }
            assertEquals(RED, gl.pixmap().get(70, 70) | 0xFF000000);
            assertEquals(WHITE, gl.pixmap().get(200, 70) | 0xFF000000, "マスクの白の外は通さない");
        } finally {
            gl.close();
        }
    }

    private static HtmlNode element(StandaloneHost v, String id) {
        return ((HtmlDocument) v.root().nodeDocument()).getElementById(id);
    }

    private static void assertIncrementalMatchesFresh(String before, String after, Consumer<StandaloneHost> change) {
        String head = "<style>html,body{margin:0;background:#fff}</style>";
        try (StandaloneHost v = new StandaloneHost(head + before, W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            v.frame(1000, cpu, true);
            change.accept(v);
            v.frame(1016, cpu, true);
            assertArrayEquals(render(after), java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H), "変えた後の文書で開いた面と同じ: " + after);
        }
    }

    private static int[] render(String body) {
        String html = "<style>html,body{margin:0;background:#fff}</style>" + body;
        try (StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            return java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H);
        }
    }

    private static int count(int[] px, int argb) {
        int n = 0;
        for (int p : px) if (p == argb) n++;
        return n;
    }
}
