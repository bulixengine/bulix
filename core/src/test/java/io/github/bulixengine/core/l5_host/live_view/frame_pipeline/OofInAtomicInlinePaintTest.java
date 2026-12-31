package io.github.bulixengine.core.l5_host.live_view.frame_pipeline;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHitTest;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 計画書 §1.1 の 重さ「重大」の不具合（BX-332）: 白い 160×120 の画面で、静的な 80×80 の親の中に青い 40×40 の流れの外の子（左・上 10px）を置く。親が
 * {@code block} なら描けて、原子的インライン（{@code inline-block}・{@code inline-flex}・{@code inline-grid}）だと子が消えていた（非白色 0 画素）。
 * 行に置いた原子の断片の未解決の位置指定を行の持ち主へ渡していなかったため（{@code OofThroughAtomTest}）。6 通りとも、白地の非白色 1,600 画素・
 * 位置・当たり判定の先が {@code block} の親と同じになる。親の不透明度 .5 は流れの外の箱も受ける（BX-313C。道が原子を通る）。
 */
class OofInAtomicInlinePaintTest {
    private static final int W = 160, H = 120, BLUE = 0xFF0000FF, HALF_BLUE = 0xFF8080FF, WHITE = 0xFFFFFFFF;
    private static final String CSS = "<style>html,body{margin:0}html{background:#fff}</style>";
    private static final String[] KINDS = {"block", "inline-block", "inline-flex", "inline-grid"};
    private static final String[] POSITIONS = {"absolute", "fixed"};

    private static String doc(String kind, String position) {
        return CSS + "<div id=p style='display:" + kind + ";width:80px;height:80px'><div id=c style='position:" + position
                + ";left:10px;top:10px;width:40px;height:40px;background:#00f'></div></div>";
    }

    @Test
    void theBlueChildIsPaintedForEveryParentKindAndPosition() {
        for (String kind : KINDS) {
            for (String position : POSITIONS) {
                int[] px = render(doc(kind, position));
                String what = kind + " / " + position;
                int nonWhite = 0;
                for (int v : px) if (v != WHITE) nonWhite++;
                assertEquals(1600, nonWhite, what + ": 非白色の画素");
                assertEquals(BLUE, px[10 * W + 10], what + ": 左上の角");
                assertEquals(BLUE, px[49 * W + 49], what + ": 右下の角");
                assertEquals(WHITE, px[9 * W + 9], what + ": 角の外");
                assertEquals(WHITE, px[50 * W + 50], what + ": 角の外");
            }
        }
    }

    @Test
    void theBlueChildIsHitForEveryParentKindAndPosition() {
        for (String kind : KINDS) {
            for (String position : POSITIONS) {
                DisplayScene s = scene(doc(kind, position));
                String what = kind + " / " + position;
                assertEquals("c", hit(s, 30, 30), what);
                assertEquals("p", hit(s, 70, 70), what + ": 子の外は親");
            }
        }
    }

    /** 原子の中の inset が auto の流れの外の箱は、原子の中の静的位置に描く（行の中の原子の位置と原子の padding を一度ずつ足す）。 */
    @Test
    void theStaticPositionInsideAnInlineBlockIsPaintedAtTheAtom() {
        int[] px = render(CSS + "<div style='padding-left:20px;line-height:0'><span style='display:inline-block;padding:5px;width:60px;"
                + "height:60px;vertical-align:top'><i style='position:absolute;width:10px;height:10px;background:#00f'></i></span></div>");
        assertEquals(BLUE, px[5 * W + 25], "原子の内容ボックスの左上（20 + 5, 5）");
        assertEquals(BLUE, px[14 * W + 34], "右下");
        assertEquals(WHITE, px[15 * W + 35], "外");
        assertEquals(WHITE, px[4 * W + 24], "外");
    }

    /**
     * 親の不透明度 .5 でも子は消えず、同じ 40×40 に描き（配置の保存。BX-332）、親の不透明度を受けて {@code #8080FF} になる（BX-313C。以前は
     * 道が原子で止まり、原子的インラインの親では青のままだった）。
     */
    @Test
    void theBlueChildUnderATranslucentParentKeepsItsPlace() {
        for (String kind : KINDS) {
            for (String position : POSITIONS) {
                int[] px = render(doc(kind, position).replace("height:80px'", "height:80px;opacity:.5'"));
                String what = kind + " / " + position + " / opacity .5";
                int inside = 0, outside = 0;
                for (int y = 0; y < H; y++) {
                    for (int x = 0; x < W; x++) {
                        if (px[y * W + x] == WHITE) continue;
                        if (x >= 10 && x < 50 && y >= 10 && y < 50) inside++;
                        else outside++;
                    }
                }
                assertEquals(1600, inside, what + ": 子の範囲の非白色の画素");
                assertEquals(0, outside, what + ": 子の範囲の外の非白色の画素");
                for (int[] at : new int[][]{{10, 10}, {30, 30}, {49, 49}}) {
                    int v = px[at[1] * W + at[0]];
                    for (int sh = 0; sh < 32; sh += 8) {
                        assertEquals((HALF_BLUE >>> sh) & 0xFF, (v >>> sh) & 0xFF, 3, what + ": 半透明の青 " + Integer.toHexString(v));
                    }
                }
            }
        }
    }

    private static int[] render(String html) {
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            assertEquals(0, view.ui().v3().emitter().routeMisses(), "道の上の重ねの文脈に届かなかった層");
            return java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H);
        } finally {
            view.close();
        }
    }

    private static DisplayScene scene(String html) {
        Document doc = DocumentLoader.parseDocument(html, "", W, H);
        InteractionState ist = doc.root instanceof HtmlDocument hd && hd.interactionState() instanceof InteractionState s ? s : new InteractionState();
        return FrameRender.document(doc, W, H, Map.of(), new ScrollState(), FontResolver.FALLBACK, ist).scene();
    }

    private static String hit(DisplayScene s, double x, double y) {
        SceneHit h = SceneHitTest.hitTest(s, SceneHitTest.Context.of(PropertyTrees.of(null, W, H)), x, y);
        SceneHit linear = SceneHitTest.hitTestLinear(s, SceneHitTest.Context.of(PropertyTrees.of(null, W, H)), x, y);
        assertEquals(linear == null ? null : linear.baseId(), h == null ? null : h.baseId(), "カリングした当たり判定と線形の走査が違う");
        return h == null ? null : h.baseId();
    }
}
