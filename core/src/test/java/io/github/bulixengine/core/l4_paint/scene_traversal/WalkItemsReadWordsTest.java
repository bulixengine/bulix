package io.github.bulixengine.core.l4_paint.scene_traversal;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.test_support.SceneWalkAccess;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.OpItem;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.SceneWalkAccess;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * BX-208: 走査が描画側へ渡す項目は、層の命令を語から直接読む使い回しの読み口（{@link OpItem}）で、メタ・描画 ID の文字列・項目の
 * オブジェクトをフレームごとに作らない。
 * <ul>
 *   <li>描く項目は 1 回の走査で 1 つの実体を使い回し、テストの値（{@link TestItem}）ではない。節の錨も値の項目でない</li>
 *   <li>描く項目の欄（矩形・メタ・付帯情報・ID）は、同じ走査を値の項目に写したもの（テストの道具 {@link TestItems#walk}）と同じ</li>
 * </ul>
 */
class WalkItemsReadWordsTest {
    private static final int W = 360, H = 260;

    private static final String DOC = "<style>body{margin:0;font:13px sans-serif}"
            + ".card{margin:6px;padding:4px;border:2px solid #345;border-radius:6px;box-shadow:2px 3px 4px #0006;"
            + "background:linear-gradient(90deg,#fde,#def)}"
            + ".fade{opacity:.5;background:#c33;height:14px;margin:4px}"
            + "#s{overflow:auto;height:60px;width:200px}</style>"
            + "<div class=card id=a>first <b>bold</b> <span style='color:#a00'>red</span></div>"
            + "<div class=fade id=f1></div><div style='height:10px;background:#33c' id=after></div>"
            + "<div class=card id=b style='transform:rotate(3deg)'>second card</div>"
            + "<div id=s>" + "<p>row</p>".repeat(8) + "</div>"
            + "<input value='field' id=i><div class=fade id=f2>one text item</div>";

    /**
     * 描く項目の欄を値で写したもの（描いたときに読む。使い回す読み口なので、後で読むと次の項目の中身になる）。読み口が別に渡す自分のクリップと
     * 基準のずれ（BX-209F）は、値の項目と同じ規則で積んで比べる（{@link TestItem#of}）。
     */
    private record Seen(String id, ElementType type, int x, int y, int w, int h, int color, int bgColor, String text, float fontHeight,
                        float baseline, Object clip, Object radii, float shadowBlur, Object shadow, Object gradient, String parentId) {
        static Seen of(PaintItem item) {
            TestItem p = TestItem.of(item);
            return new Seen(p.id(), p.type(), p.x(), p.y(), p.width(), p.height(), p.color(), p.bgColor(), p.text(), p.fontHeight(),
                    p.baseline(), p.clipRect() == null ? null : java.util.Arrays.toString(p.clipRect().toArray()) + p.clipRect().chain().size(), p.borderRadii(), p.shadowBlur(), p.shadowShape(), p.shaderGradient(), p.parentId());
        }
    }

    @Test
    void drawnItemsAreOneReusedWordReaderAndMatchTheValueItems() {
        try (StandaloneHost v = new StandaloneHost(DOC, W, H, FontResolver.FALLBACK)) {
            Set<PaintItem> instances = Collections.newSetFromMap(new IdentityHashMap<>());
            List<Seen> drawn = new ArrayList<>();
            Painter rec = new Painter() {
                @Override public void syncLayers(List<SceneWalker.Group> want, io.github.bulixengine.core.l4_paint.scene_traversal.LayerContext at) { }
                @Override public void drawItem(PaintItem el, LayerContext.Item item, float flat) {
                    assertInstanceOf(OpItem.class, el, "シーンの描く項目は語から読む読み口");
                    instances.add(el);
                    drawn.add(Seen.of(el));
                }
            };
            SceneWalkAccess.walk(v, new SceneWalker(), 1000L, Matrix2D.IDENTITY, rec);
            assertTrue(drawn.size() > 20, "前提: 項目を描いた: " + drawn.size());
            // 項目は組み立ての 1 つの実体を使い回す（BX-209F。写しを作らない）。部品が 1 つのグループも待たせない（層にするかはシーンの値。BX-322）
            assertEquals(1, instances.size(), "描く項目を項目ごとに作った・項目の写しを作った: " + instances.size() + " 個の実体");

            var f = v.ui().renderFrame(null, null, 0L);
            float[] cull = {0f, 0f, W, H};
            List<Seen> expected = new ArrayList<>();
            for (TestItem it : TestItems.walk(f.scene(), cull).items()) {
                if (it.type() != ElementType.NODE) expected.add(Seen.of(it));
            }
            assertEquals(expected, drawn, "描く項目の欄は、同じ走査を値に写した項目と同じ");
            assertTrue(drawn.stream().anyMatch(s -> s.id().equals("f2_bg")), "前提: 部品が 1 つのグループの後に項目がある");
            assertTrue(drawn.stream().anyMatch(s -> s.shadowBlur() > 0f), "前提: 影の部品を描いた");
            assertTrue(drawn.stream().anyMatch(s -> s.gradient() != null), "前提: グラデーションを描いた");
            assertTrue(drawn.stream().anyMatch(s -> s.clip() != null), "前提: クリップのある項目を描いた");
        }
    }

    @Test
    void anchorsAreNotValueItems() {
        try (StandaloneHost v = new StandaloneHost(DOC, W, H, FontResolver.FALLBACK)) {
            var f = v.ui().renderFrame(null, null, 0L);
            var source = f.scene();
            SceneTraversal t = new SceneTraversal(W, H, source.keyframes());
            List<PaintItem> anchors = new ArrayList<>();
            t.walk(source.scene(), source.properties(), null, new SceneTraversal.Visitor() {
                @Override public void anchor(WalkAnchor a) { anchors.add(a.item()); }
                @Override public void item(OpItem item, WalkAnchor parent, boolean mask) { }
            });
            assertFalse(anchors.isEmpty());
            for (PaintItem a : anchors) assertInstanceOf(OpItem.class, a, "錨も語から読む（値の項目を作らない）: " + a);
            Set<PaintItem> distinct = Collections.newSetFromMap(new IdentityHashMap<>());
            distinct.addAll(anchors);
            assertEquals(anchors.size(), distinct.size(), "錨は走査の間だけ持つので、錨ごとに別の実体");
        }
    }
}
