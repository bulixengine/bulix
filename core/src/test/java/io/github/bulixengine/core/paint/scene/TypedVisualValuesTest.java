package io.github.bulixengine.core.paint.scene;

import static io.github.bulixengine.common.view.TestBoxes.find;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.common.host.StandaloneHost;
import io.github.bulixengine.common.view.TestBoxes;
import io.github.bulixengine.core.css.ClipPath;
import io.github.bulixengine.core.css.FilterList;
import io.github.bulixengine.core.css.ImageLayers;
import io.github.bulixengine.core.css.TransformList;
import io.github.bulixengine.core.css.VisualStyle;
import io.github.bulixengine.core.paint.model.ClipShape;
import io.github.bulixengine.core.paint.model.FilterOp;
import io.github.bulixengine.core.css.Transforms;
import io.github.bulixengine.core.paint.software.SoftwareRenderBackend;
import io.github.bulixengine.core.text.model.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * M9-3A: 合成と費用の見積もりが読む視覚値（{@code transform}・個別の変形・{@code filter}・{@code backdrop-filter}・{@code clip-path}・
 * {@code mask-image}・{@code background-image} の種類）は、スタイルを組むときに 1 回だけ型付きの値に読み、寸法に依る長さは式と基準のまま
 * 持って箱の寸法で解く。等価な書き方（大文字・小文字・単位・{@code url()} の引用符・複数の層）は同じ入力になる。以前は算出値を文字列のまま
 * 持ち、層を組むたびに読み直し、層の費用は {@code "linear-gradient("} などを大文字・小文字を区別して数えた（{@code LINEAR-GRADIENT(} は単色）。
 */
class TypedVisualValuesTest {
    private static final FilterOp.Context FILTER = new FilterOp.Context(800, 600, 16, 16, 0xFF112233);

    @Test
    void equivalentFilterSpellingsGiveTheSameOperations() {
        String[][] same = {
                {"blur(2px) sepia(50%) drop-shadow(1px 2px 3px red)", "BLUR(2PX)   Sepia(0.5) DROP-SHADOW(red 1px 2px 3px)"},
                {"hue-rotate(90deg)", "HUE-ROTATE(0.25turn)"},
                {"blur(1.5em)", "blur(24px)"},
                {"drop-shadow(1px 2px)", "drop-shadow(1px 2px currentcolor)"},
        };
        for (String[] p : same) {
            List<FilterOp> a = FilterOp.resolve(FilterList.parse(p[0]), FILTER), b = FilterOp.resolve(FilterList.parse(p[1]), FILTER);
            assertFalse(a.isEmpty(), p[0]);
            assertEquals(a, b, p[0] + " と " + p[1]);
        }
        assertEquals(0xFF112233, FilterOp.resolve(FilterList.parse("drop-shadow(1px 2px)"), FILTER).getFirst().color(), "省略した色は要素の色");
        assertEquals(12.5f, FilterOp.resolve(FilterList.parse("blur(0.5em)"), new FilterOp.Context(800, 600, 25, 16, 0)).getFirst().amount(),
                1e-6f, "字の単位はレイアウトの単位へ丸めない");
        assertEquals(8f, FilterOp.resolve(FilterList.parse("blur(1vw)"), FILTER).getFirst().amount(), 1e-6f, "ビューポートの単位は描くときに解く");
    }

    @Test
    void unreadableFiltersPaintNothingButAreNotNone() {
        for (String v : new String[]{"url(#f)", "blur(2px) wibble(1)", "brightness(-1)", "hue-rotate(10)"}) {
            FilterList f = FilterList.parse(v);
            assertFalse(f.isNone(), v + " は none ではない（重ねの文脈と固定配置の包含ブロックを作る）");
            assertTrue(FilterOp.resolve(f, FILTER).isEmpty(), v + " は描かない");
        }
        assertTrue(FilterList.parse(" NONE ").isNone());
        assertTrue(FilterOp.resolve(FilterList.parse("blur(calc(1px - 2px))"), FILTER).isEmpty(), "解いて負になるぼかしは値全体を捨てる");
        assertEquals("BLUR(2PX)", FilterList.parse("BLUR(2PX)").cssText(), "算出値の書き方は宣言のまま");
    }

    @Test
    void imageKindsIgnoreCaseAndSpelling() {
        ImageLayers l = ImageLayers.parse("LINEAR-GRADIENT(red, blue), -webkit-radial-gradient(red, blue), Repeating-Conic-Gradient(red, blue),"
                + " URL(\"a.png\"), url(b.png), image-set(\"c.png\" 1x), none, cross-fade(url(a.png), url(b.png))");
        assertEquals(List.of(ImageLayers.Kind.LINEAR_GRADIENT, ImageLayers.Kind.RADIAL_GRADIENT, ImageLayers.Kind.CONIC_GRADIENT,
                ImageLayers.Kind.URL, ImageLayers.Kind.URL, ImageLayers.Kind.IMAGE_SET, ImageLayers.Kind.NONE, ImageLayers.Kind.OTHER), kinds(l));
        assertEquals(8, l.texts().size(), "層の書き方は描画の層の表と同じ区切り");
        assertTrue(l.anyImage());
        assertTrue(l.paints());
        assertFalse(ImageLayers.parse("none, NONE").anyImage(), "none だけの層は画像を持たない");
        assertFalse(ImageLayers.parse("cross-fade(url(a.png), url(b.png))").paints(), "描けない層だけならマスクを作らない");
        assertEquals(List.of("none"), ImageLayers.texts(null));
    }

    @Test
    void backgroundCostCountsEveryLayerByKind() {
        assertEquals(LayerCost.Weights.CPU.of(LayerCost.LINEAR), LayerCost.background(ImageLayers.parse("LINEAR-GRADIENT(red, blue)"), 0, LayerCost.Weights.CPU), "大文字の勾配も線形の重み");
        assertEquals(LayerCost.background(ImageLayers.parse("linear-gradient(red, blue)"), 0, LayerCost.Weights.CPU),
                LayerCost.background(ImageLayers.parse("Linear-Gradient(RED, BLUE)"), 0, LayerCost.Weights.CPU));
        assertEquals(LayerCost.Weights.CPU.of(LayerCost.IMAGE), LayerCost.background(ImageLayers.parse("image-set(\"a.png\" 1x)"), 0, LayerCost.Weights.CPU), "image-set() は画像の重み");
        assertEquals(LayerCost.background(ImageLayers.parse("url(a.png)"), 0, LayerCost.Weights.CPU), LayerCost.background(ImageLayers.parse("URL( 'a.png' )"), 0, LayerCost.Weights.CPU));
        assertEquals(2 * LayerCost.Weights.CPU.of(LayerCost.RADIAL) + LayerCost.Weights.CPU.of(LayerCost.IMAGE),
                LayerCost.background(ImageLayers.parse("radial-gradient(red, blue), url(a.png), repeating-radial-gradient(red, blue 5px)"), 0, LayerCost.Weights.CPU),
                1e-6f, "複数の層は種類ごとに足す");
        assertEquals(LayerCost.Weights.CPU.of(LayerCost.SOLID), LayerCost.background(ImageLayers.parse("none"), 0xFF000000, LayerCost.Weights.CPU), "画像の無い不透明な背景は単色");
    }

    @Test
    void transformsResolvePercentagesAgainstTheBoxSize() {
        TransformList t = TransformList.parse("translate(50%, 10%) ROTATE(0.25TURN)");
        float[] small = Transforms.toTrs(Transforms.compose(null, null, null, t, new Transforms.Context(100, 40, 800, 600, 16, 16)));
        float[] big = Transforms.toTrs(Transforms.compose(null, null, null, t, new Transforms.Context(200, 80, 800, 600, 16, 16)));
        assertEquals(50f, small[0], 1e-4f);
        assertEquals(4f, small[1], 1e-4f);
        assertEquals(100f, big[0], 1e-4f, "同じ値を大きい箱で解く");
        assertEquals(90f, small[4], 1e-3f);
        Transforms.Context ctx = new Transforms.Context(100, 40, 800, 600, 16, 16);
        assertEquals(Transforms.compose(null, null, null, TransformList.parse("rotate(90deg) translateX(1em)"), ctx),
                Transforms.compose(null, null, null, TransformList.parse("ROTATE(1.5707963267948966rad)  TRANSLATEX(16px)"), ctx));
        // 個別の変形は translate → rotate → scale → transform の順
        float[] ind = Transforms.toTrs(Transforms.compose(TransformList.translate("10px 25%"), TransformList.rotate("z 30deg"),
                TransformList.scale("50%"), null, ctx));
        assertEquals(10f, ind[0], 1e-4f);
        assertEquals(10f, ind[1], 1e-4f);
        assertEquals(0.5f, ind[2], 1e-4f);
        assertEquals(30f, ind[4], 1e-3f);
        assertTrue(TransformList.parse("none").isNone());
        assertFalse(TransformList.parse("wibble(1)").isNone(), "読めない関数だけでも none ではない（重ねの文脈を作る）");
        assertEquals(0, TransformList.parse("wibble(1)").size());
    }

    @Test
    void clipPathsResolveAgainstTheReferenceBox() {
        ClipShape.Context ctx = ClipShape.Context.of(new float[]{0, 0, 200, 100}, new float[]{10, 10, 180, 80}, new float[]{20, 20, 160, 60}, new float[4], null,
                800, 600, 16, 16);
        assertShape(ClipShape.of(ClipPath.parse("inset(10% round 5px)"), ctx), ClipShape.of(ClipPath.parse("INSET(10%   ROUND 5PX)"), ctx));
        assertShape(ClipShape.of(ClipPath.parse("circle(50px at right 10px top 20px)"), ctx),
                ClipShape.of(ClipPath.parse("Circle(50PX AT Right 10PX Top 20PX)"), ctx));
        assertArrayEquals(new float[]{190, 20, 50}, ClipShape.of(ClipPath.parse("circle(50px at right 10px top 20px)"), ctx).data(), 1e-4f);
        assertArrayEquals(new float[]{20, 10, 180, 90}, ClipShape.of(ClipPath.parse("inset(10% 10%)"), ctx).bounds(), 1e-4f);
        assertArrayEquals(new float[]{28, 18, 172, 82}, ClipShape.of(ClipPath.parse("inset(10% 10%) padding-box"), ctx).bounds(), 1e-4f,
                "基準の箱の寸法で割合を解き、箱の左上から置く");
        assertArrayEquals(new float[]{100, 50, 100, 50}, ClipShape.of(ClipPath.parse("ellipse()"), ctx).data(), 1e-4f);
        assertArrayEquals(new float[]{125, 50, 60, 25}, ClipShape.of(ClipPath.parse("ellipse(60px 25% at 125px 50%)"), ctx).data(), 1e-4f,
                "楕円の半径の長さは近い辺ではなく書いた長さ（% は軸の寸法に対して）");
        assertArrayEquals(new float[]{100, 50, 100, 30}, ClipShape.of(ClipPath.parse("ellipse(farthest-side 30px)"), ctx).data(), 1e-4f);
        assertArrayEquals(new float[]{40, 50, 25}, ClipShape.of(ClipPath.parse("circle(25px at 40px)"), ctx).data(), 1e-4f);
        ClipShape poly = ClipShape.of(ClipPath.parse("polygon(evenodd, 0 0, 100% 0, 50% 100%)"), ctx);
        assertEquals(ClipShape.Kind.POLYGON, poly.kind());
        assertTrue(poly.evenOdd());
        assertArrayEquals(new float[]{0, 0, 200, 100}, poly.bounds(), 1e-4f);
        assertNotNull(ClipShape.of(ClipPath.parse("path('M 0 0 L 10 0 L 10 10 Z')"), ctx));
        for (String v : new String[]{"circle(banana)", "url(#c)", "inset(1px) circle()"}) {
            ClipPath c = ClipPath.parse(v);
            assertFalse(c.isNone(), v + " は none ではない（重ねの文脈を作る）");
            assertNull(ClipShape.of(c, ctx), v + " は切らない");
        }
        assertNull(ClipShape.of(ClipPath.parse("circle(calc(10px - 20px))"), ctx), "解いて負になる半径は切らない");
        assertArrayEquals(new float[]{20, 90, 180, 100, 20, 20, 0, 0, 10, 10, 0, 0},
                ClipShape.of(ClipPath.parse("inset(90% 10% 0 round 10% 10% 0 0)"), ctx).data(), 1e-4f, "半径の % は基準の箱に対して");
    }

    /** {@code rect()}・{@code xywh()} と箱だけの値（CSS Shapes 1 §3.1・Masking 1 §5.1。M9-3B の 5。以前は切らなかった）。 */
    @Test
    void rectanglesAndBoxesResolveToInsets() {
        ClipShape corners = new ClipShape(ClipShape.Kind.INSET, new float[]{0, 0, 200, 100, 30, 5, 0, 0, 30, 5, 0, 0}, false);
        ClipShape.Context ctx = ClipShape.Context.of(new float[]{0, 0, 200, 100}, new float[]{10, 10, 180, 80}, new float[]{20, 20, 160, 60},
                new float[]{1, 2, 3, 4}, corners, 800, 600, 16, 16);
        assertArrayEquals(new float[]{20, 10, 150, 90}, ClipShape.of(ClipPath.parse("rect(10px 150px 90% 10%)"), ctx).bounds(), 1e-4f,
                "どの値も箱の左上から測る");
        assertArrayEquals(new float[]{0, 0, 200, 100}, ClipShape.of(ClipPath.parse("rect(auto auto auto auto)"), ctx).bounds(), 1e-4f);
        ClipShape empty = ClipShape.of(ClipPath.parse("rect(50px 20px 10px 80px)"), ctx);
        assertArrayEquals(new float[]{80, 50, 80, 50}, empty.bounds(), 1e-4f, "右が左より手前なら大きさ 0（入れ替えない）");
        assertArrayEquals(new float[]{15, 14, 65, 46}, ClipShape.of(ClipPath.parse("xywh(5px 5% 50px 40%) padding-box"), ctx).bounds(), 1e-4f);
        assertArrayEquals(new float[]{0, 0, 200, 100, 30, 5, 0, 0, 30, 5, 0, 0}, ClipShape.of(ClipPath.parse("border-box"), ctx).data(), 1e-4f,
                "箱だけの値は border-radius の角を含む");
        assertArrayEquals(new float[]{10, 10, 190, 90, 20, 0, 0, 0, 20, 0, 0, 0}, ClipShape.of(ClipPath.parse("padding-box"), ctx).data(), 1e-4f,
                "内側の箱の角は、枠の太さだけ小さい");
        assertArrayEquals(new float[]{-4, -1, 202, 103}, ClipShape.of(ClipPath.parse("margin-box"), ctx).bounds(), 1e-4f);
    }

    /** 算出値は文字列を持たず型付きの値。重ねの文脈は none でない値で作り、描けない値は効果を持たない。 */
    @Test
    void styleFactsAndSceneLayersReadTheTypedValues() {
        TestBoxes.Box root = TestBoxes.layout("<style>div{width:100px;height:50px}</style>"
                + "<div id=f style='filter:url(#x)'></div><div id=c style='clip-path:url(#c)'></div><div id=m style='mask-image:none, NONE'></div>"
                + "<div id=t style='transform:none;translate:none'></div><div id=g style='filter:Blur(2PX);clip-path:Inset(10PX)'></div>", 400, 300);
        assertTrue(find(root, "f").style().typed().facts.stackingByStyle);
        assertNull(find(root, "f").layer.effects, "読めないフィルターは効果を持たない");
        assertTrue(find(root, "c").style().typed().facts.stackingByStyle);
        assertNull(find(root, "c").layer.clip);
        assertFalse(find(root, "m").style().typed().facts.stackingByStyle, "none だけのマスクは重ねの文脈を作らない");
        assertFalse(find(root, "t").style().typed().facts.stackingByStyle);
        assertNull(find(root, "t").layer.transform);
        TestBoxes.Box g = find(root, "g");
        VisualStyle v = g.style().typed().visual;
        assertEquals("Blur(2PX)", v.filter.cssText());
        assertEquals("Blur(2PX)", g.style().get("filter"), "算出値の書き方は変わらない");
        assertEquals(List.of(FilterOp.blur(2f)), g.layer.effects.filters());
        assertArrayEquals(new float[]{10, 10, 90, 40}, g.layer.clip.bounds(), 1e-4f);
    }

    /** 大文字・小文字だけが違う文書は同じ画素に描く（合成の入力が同じ）。 */
    @Test
    void equivalentSpellingsPaintTheSamePixels() {
        String doc = "<style>html,body{margin:0;background:#fff}div{position:absolute;width:60px;height:40px}</style>"
                + "<div style='left:10px;top:10px;background:linear-gradient(red, blue);filter:sepia(50%) blur(1px)'></div>"
                + "<div style='left:90px;top:10px;background:#0a0;clip-path:circle(15px at right 10px top 20px)'></div>"
                + "<div style='left:10px;top:70px;background:#00f;transform:rotate(20deg) translate(10%, 0)'></div>"
                + "<div style='left:90px;top:70px;background:url(missing.png), conic-gradient(red, blue);translate:5px 10%;scale:90%'></div>";
        String upper = doc.replace("linear-gradient", "LINEAR-GRADIENT").replace("sepia(50%) blur(1px)", "SEPIA(0.5)  BLUR(1PX)")
                .replace("circle(15px at right 10px top 20px)", "CIRCLE(15PX AT RIGHT 10PX TOP 20PX)")
                .replace("rotate(20deg) translate(10%, 0)", "ROTATE(20DEG) TRANSLATE(10%, 0)").replace("conic-gradient", "Conic-Gradient")
                .replace("url(missing.png)", "URL(\"missing.png\")");
        assertNotEquals(doc, upper);
        int[] a = render(doc), b = render(upper);
        int inked = 0;
        for (int i = 0; i < a.length; i++) {
            assertEquals(a[i], b[i], "画素 " + (i % 200) + "," + (i / 200));
            if (a[i] != 0xFFFFFFFF) inked++;
        }
        assertTrue(inked > 4000, "4 つの箱が描かれている: " + inked);
    }

    private static int[] render(String html) {
        StandaloneHost view = new StandaloneHost(html, 200, 140, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(200, 140, 1f)) {
            view.frame(1000, cpu, true);
            return java.util.Arrays.copyOf(cpu.pixmap().pixels(), 200 * 140);
        } finally {
            view.close();
        }
    }

    private static List<ImageLayers.Kind> kinds(ImageLayers l) {
        List<ImageLayers.Kind> out = new java.util.ArrayList<>();
        for (int i = 0; i < l.size(); i++) out.add(l.kind(i));
        return out;
    }

    private static void assertShape(ClipShape a, ClipShape b) {
        assertNotNull(a);
        assertEquals(a.kind(), b.kind());
        assertArrayEquals(a.data(), b.data(), 1e-5f);
        assertEquals(a.evenOdd(), b.evenOdd());
    }
}
