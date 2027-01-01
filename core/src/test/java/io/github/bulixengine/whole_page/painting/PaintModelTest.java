package io.github.bulixengine.whole_page.painting;

import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipRect;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.RoundedBorderSpec;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ShadowShape;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l4_paint.box_painting.border_and_background.BoxDecorations;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.CssGradient;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Gradients;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradientEmulator;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l1_base.text.*;
import io.github.bulixengine.core.l1_base.text.text_types.*;

/**
 * 描画モデル（BX-010）の検証。
 *
 * スタッキングコンテキストと z-index の前後は忠実度コーパスの z 列がブラウザと突き合わせている。
 * ここでは矩形と描画順の列に出ない振る舞いを固定する: 付録 E の層（ブロックの背景とインライン内容）、
 * キャンバスへの背景の伝播、枠線の幅の算出値と線種、輪郭線、背景のレイヤー。
 * BX-413 の分: 角丸の枠線が枠の領域だけを塗ること、overflow のロングハンドと包含ブロックに沿ったクリップ、
 * 入れ子のクリップの角丸、visibility と pointer-events、box-shadow、linear-gradient の角度と停止点。
 */
public class PaintModelTest {

    private static final int VIEWPORT_W = 320;
    private static final int VIEWPORT_H = 200;

    private static final int RED = 0xFFFF0000;
    private static final int GREEN = 0xFF00FF00;

    @Test
    public void testLaterBlockBackgroundPaintsBelowEarlierInlineContent() {
        // 付録 E: 通常フローのブロックの背景（層 4）はすべてインライン内容（層 7）より下
        Rendered r = render("""
                <div id="a" style="height: 20px; font-size: 0;"><span id="s" style="display: inline-block; width: 10px; height: 10px; background: green;"></span></div>
                <div id="b" style="height: 20px; margin-top: -20px; background-color: red;"></div>
                """);
        List<TestBoxes.Box> order = paintOrder(r.root, r.elements);
        int b = order.indexOf(find(r.root, "b"));
        int s = order.indexOf(find(r.root, "s"));
        assertTrue(b >= 0 && s > b, "後のブロックの背景がインラインブロックを覆っている: b=" + b + " s=" + s);
    }

    @Test
    public void testCanvasTakesRootBackgroundAndRootDoesNotRepaintIt() {
        Rendered r = render("<style>html { background-color: rgb(0, 0, 255); }</style><div style=\"height: 10px;\"></div>");
        TestItem canvas = r.elements.getFirst();
        assertEquals("bg_root", canvas.id());
        assertEquals(0xFF0000FF, canvas.bgColor());
        long repainted = r.elements.stream().filter(e -> e != canvas && e.bgColor() == 0xFF0000FF).count();
        assertEquals(0, repainted, "キャンバスに譲った背景を html の箱がもう一度塗っている");
    }

    @Test
    public void testCanvasIsTransparentWithoutRootBackground() {
        // ゲームの上に重ねる文書は iframe と同じく透明（HUD がゲーム画面を塗りつぶさない）
        Rendered r = render("<div style=\"height: 10px;\"></div>");
        assertTrue(r.elements.stream().noneMatch(e -> "bg_root".equals(e.id())));
    }

    @Test
    public void testBorderWidthDependsOnBorderStyle() {
        Rendered r = render("""
                <div id="a" style="border-width: 2px;"></div>
                <div id="b" style="border-style: solid;"></div>
                <div id="c" style="border: 4px none red;"></div>
                <div id="d" style="border: thin solid;"></div>
                <div id="e" style="border: 2px hidden; border-left-style: dashed;"></div>
                """);
        assertEquals(0, find(r.root, "a").bT(), 0.01f);
        assertEquals(3, find(r.root, "b").bT(), 0.01f);
        assertEquals(0, find(r.root, "c").bT(), 0.01f);
        assertEquals(1, find(r.root, "d").bT(), 0.01f);
        assertEquals(0, find(r.root, "e").bT(), 0.01f);
        assertEquals(2, find(r.root, "e").bL(), 0.01f);
    }

    @Test
    public void testBorderWithoutColorUsesCurrentColor() {
        Rendered r = render("<div id=\"a\" style=\"color: rgb(0, 255, 0); height: 10px; border: 1px solid;\"></div>");
        TestItem top = element(r, "a_b_top");
        assertNotNull(top);
        assertEquals(GREEN, top.bgColor());
    }

    @Test
    public void testDashedAndDottedBordersSplitIntoSegments() {
        Rendered r = render("""
                <div id="a" style="width: 60px; height: 20px; border: 2px dashed rgb(255, 0, 0);"></div>
                <div id="b" style="width: 60px; height: 20px; border: 4px dotted rgb(255, 0, 0);"></div>
                """);
        List<TestItem> dashes = parts(r, "a_b_top");
        assertTrue(dashes.size() > 2, "破線が 1 本の線のまま: " + dashes.size());
        for (TestItem d : dashes) {
            assertEquals(2, d.height());
            assertEquals(6, d.width());
            assertEquals(RED, d.bgColor());
        }
        // 両端が線で終わる
        TestBoxes.Box a = find(r.root, "a");
        assertEquals(Math.round(a.x()), dashes.getFirst().x());
        TestItem last = dashes.getLast();
        assertEquals(Math.round(a.x() + a.w()), last.x() + last.width());

        List<TestItem> dots = parts(r, "b_b_left");
        assertTrue(dots.size() > 2);
        assertEquals(4, dots.getFirst().width());
        assertEquals(4, dots.getFirst().height());
        assertEquals(2, dots.getFirst().borderRadii().topLeft(), "4px の点線の点が丸くない");
    }

    @Test
    public void testDoubleBorderDrawsTwoLinesPerSide() {
        Rendered r = render("<div id=\"a\" style=\"width: 60px; height: 30px; border: 6px double rgb(255, 0, 0);\"></div>");
        List<TestItem> lines = parts(r, "a_b_top");
        assertEquals(2, lines.size());
        TestBoxes.Box a = find(r.root, "a");
        assertEquals(2, lines.get(0).height());
        assertEquals(Math.round(a.y()), lines.get(0).y());
        assertEquals(Math.round(a.y() + 4), lines.get(1).y());
        // 内側の線は左右の辺の内側の線と角で接する（幅 6 の 2/3 = 4 ずつ縮む）
        assertEquals(lines.get(0).width() - 8, lines.get(1).width());
    }

    @Test
    public void testOutlineIsDrawnOutsideTheBorderBoxWithoutAffectingLayout() {
        Rendered r = render("<div id=\"a\" style=\"margin: 10px; width: 50px; height: 20px; outline: 2px solid rgb(255, 0, 0); outline-offset: 3px;\"></div>");
        TestBoxes.Box a = find(r.root, "a");
        assertEquals(50, a.w(), 0.01f);
        TestItem top = TestItems.absolute(r.elements, element(r, "a_o_top"));
        assertNotNull(top);
        assertEquals(Math.round(a.x() - 5), top.x());
        assertEquals(Math.round(a.y() - 5), top.y());
        assertEquals(60, top.width());
        assertEquals(2, top.height());
        assertEquals(RED, top.bgColor());
    }

    @Test
    public void testBackgroundShorthandExpandsIntoLayerLists() {
        Rendered r = render("<div id=\"a\" style=\"height: 10px; background: url(a.png) center / 10px 20px no-repeat, linear-gradient(to right, red, blue) padding-box rgb(0, 255, 0);\"></div>");
        var style = find(r.root, "a").style();
        assertEquals("url(a.png), linear-gradient(to right, red, blue)", style.get("background-image"));
        assertEquals("10px 20px, auto", style.get("background-size"));
        assertEquals("no-repeat, repeat", style.get("background-repeat"));
        assertEquals("center, 0% 0%", style.get("background-position"));
        assertEquals("padding-box, padding-box", style.get("background-origin"));
        assertEquals("border-box, padding-box", style.get("background-clip"));
        assertTrue(style.get("background-color").contains("0, 255, 0") || "#00ff00".equalsIgnoreCase(style.get("background-color")),
                style.get("background-color"));
    }

    @Test
    public void testBackgroundImageTilesFollowRepeatSizeAndPosition() {
        Rendered r = render("""
                <div id="a" style="width: 35px; height: 10px; background: url(a.png) repeat-x; background-size: 10px 10px;"></div>
                <div id="b" style="width: 40px; height: 40px; background: url(b.png) no-repeat center / 10px 10px;"></div>
                """);
        // 層は 4 枚のタイルを敷き詰めの格子で持つ 1 項目（BX-323B ②。以前はタイルを並べた塊）
        List<TestItem> tiles = parts(r, "a_bgl0");
        assertEquals(1, tiles.size());
        TestBoxes.Box a = find(r.root, "a");
        TestItem layer = tiles.getFirst();
        TestItem absLayer = TestItems.absolute(r.elements, layer);
        assertEquals(Math.round(a.x()), absLayer.x());
        assertEquals(35, absLayer.width(), "塗る範囲（4 枚目は途中まで。縁は背景色と同じく画素に揃う）");
        assertEquals(ElementType.IMAGE, absLayer.type());
        assertEquals("a.png", absLayer.text());
        Tiling t = layer.imageTiling();
        assertEquals(layer.x(), t.x(), 0.01f, "最初のタイルは項目の左端");
        assertEquals(10f, t.stepX(), 0.01f);
        assertEquals(0f, t.stepY(), "repeat-x は縦に並べない");
        assertEquals(10f, t.w(), 0.01f);
        assertNull(layer.clipRect(), "項目の箱が描画領域（border-box）で終わるので切り抜かない");

        List<TestItem> centered = parts(r, "b_bgl0");
        assertEquals(1, centered.size());
        TestBoxes.Box b = find(r.root, "b");
        TestItem absCentered = TestItems.absolute(r.elements, centered.getFirst());
        assertEquals(Math.round(b.x() + 15), absCentered.x());
        assertEquals(Math.round(b.y() + 15), absCentered.y());
        assertEquals(10, absCentered.width());
    }

    @Test
    public void testBackgroundClipPaddingBoxKeepsColorOffTheBorder() {
        Rendered r = render("<div id=\"a\" style=\"width: 20px; height: 20px; border: 5px solid rgba(0, 0, 0, 0.5); background-color: rgb(255, 0, 0); background-clip: padding-box;\"></div>");
        TestBoxes.Box a = find(r.root, "a");
        assertNull(element(r, "a_bg"), "内側だけに塗る色のほかに、何も塗らない四角を出さない（BX-399C）");
        TestItem color = element(r, "a_bgl1_0");
        assertNotNull(color);
        assertEquals(RED, color.bgColor());
        assertEquals(Math.round(a.x() + 5), color.x());
        assertEquals(20, color.width());
    }

    // ==========================================
    // BX-413: 角丸の枠線・クリップ・可視性・影・グラデーション
    // ==========================================

    @Test
    public void testTransparentRoundedBorderPaintsOnlyTheBorderArea() {
        Rendered r = render("<div id=\"a\" style=\"width: 40px; height: 20px; border: 2px solid rgb(255, 0, 0); border-radius: 6px; background: transparent;\"></div>");
        // 以前は箱全体を枠の色で塗った下地（_bbg）が出て、透明な背景の箱が赤く塗りつぶされていた
        assertTrue(r.elements.stream().noneMatch(e -> e.id().startsWith("a_") && e.bgColor() == RED),
                "枠の色で塗りつぶす部品が残っている");
        TestItem ring = element(r, "a_b_round");
        assertNotNull(ring);
        assertEquals(ElementType.ROUNDED_BORDER, ring.type());
        RoundedBorderSpec spec = ring.roundedBorder();
        assertEquals(2, spec.widthTop(), 0.01f);
        assertEquals(RED, spec.colorLeft());
        assertEquals(6, ring.borderRadii().topLeft());
        // 枠の領域だけを塗ること（内側が透明のまま）は画素で守る: CpuRasterPartsTest#ringRowsOnlyPromiseWhatTheShaderPaints・3 者画素一致
    }

    @Test
    public void testRoundedBorderDrawsBackgroundUnderTheWholeBorderBox() {
        Rendered r = render("<div id=\"a\" style=\"width: 40px; height: 20px; border: 2px solid rgb(255, 0, 0); border-radius: 6px; background-color: rgba(0, 255, 0, 0.5);\"></div>");
        TestBoxes.Box a = find(r.root, "a");
        TestItem bg = element(r, "a_bg");
        assertNotNull(bg);
        assertEquals(0x8000FF00, bg.bgColor());
        assertEquals(Math.round(a.w()), bg.width());
        // 枠線は背景の後（上）に描く
        assertTrue(r.elements.indexOf(bg) < r.elements.indexOf(element(r, "a_b_round")));
    }

    @Test
    public void testOverflowLonghandsClipChildren() {
        Rendered r = render("""
                <div id="a" style="height: 20px; overflow-y: auto;"><div id="c" style="height: 50px; background-color: rgb(0, 255, 0);"></div></div>
                <div id="b" style="height: 20px; overflow: hidden;"><div id="d" style="height: 50px; background-color: rgb(0, 255, 0);"></div></div>
                <div id="e" style="width: 30px; height: 20px; overflow-x: clip;"><div id="f" style="width: 80px; height: 50px; background-color: rgb(0, 255, 0);"></div></div>
                """);
        TestBoxes.Box a = find(r.root, "a");
        ClipRect c = element(r, "c_bg").clipRect();
        assertNotNull(c, "overflow-y: auto の中身が切られていない");
        assertEquals(a.y() + a.h(), c.maxY(), 0.01f);

        TestBoxes.Box b = find(r.root, "b");
        ClipRect d = element(r, "d_bg").clipRect();
        assertNotNull(d, "overflow: hidden の中身が切られていない");
        assertEquals(b.y() + b.h(), d.maxY(), 0.01f);

        // overflow-x: clip（もう片方は visible）は横だけを切る
        TestBoxes.Box e = find(r.root, "e");
        ClipRect f = element(r, "f_bg").clipRect();
        assertNotNull(f);
        assertEquals(e.x() + e.w(), f.maxX(), 0.01f);
        assertTrue(f.maxY() > e.y() + 1000, "overflow-x: clip が縦も切っている: " + f);
        // スクロールバーは overflow-y: auto の箱にだけ出る
        assertNotNull(element(r, "a_sb_v"));
        assertTrue(r.elements.stream().noneMatch(x -> x.id().startsWith("b_sb_")));
    }

    @Test
    public void testAbsoluteAndFixedDescendantsEscapeOverflowOfNonContainingBlocks() {
        Rendered r = render("""
                <div id="wrap" style="position: relative;">
                  <div id="o" style="height: 10px; overflow: hidden;">
                    <div id="abs" style="position: absolute; top: 0; width: 10px; height: 50px; background-color: rgb(0, 255, 0);"></div>
                    <div id="fix" style="position: fixed; top: 0; width: 10px; height: 50px; background-color: rgb(0, 255, 0);"></div>
                    <div id="flow" style="height: 50px; background-color: rgb(0, 255, 0);"></div>
                  </div>
                </div>
                <div id="o2" style="position: relative; height: 10px; overflow: hidden;">
                  <div id="inner" style="position: absolute; top: 0; width: 10px; height: 50px; background-color: rgb(0, 255, 0);"></div>
                </div>
                """);
        assertNotNull(element(r, "flow_bg").clipRect(), "通常フローの子は切られる");
        assertEquals(null, element(r, "abs_bg").clipRect(), "包含ブロックでない overflow が絶対配置を切っている");
        assertEquals(null, element(r, "fix_bg").clipRect(), "固定配置が祖先の overflow で切られている");
        // 包含ブロック自身の overflow は切る
        TestBoxes.Box o2 = find(r.root, "o2");
        ClipRect inner = element(r, "inner_bg").clipRect();
        assertNotNull(inner);
        assertEquals(o2.y() + o2.h(), inner.maxY(), 0.01f);
    }

    @Test
    public void testNestedClipKeepsParentRoundedCornersAndCollapsesWhenDisjoint() {
        Rendered r = render("""
                <div id="p" style="width: 100px; height: 60px; border-radius: 12px; overflow: hidden;">
                  <div id="s" style="height: 60px; overflow-y: auto;"><div id="c" style="height: 100px; background-color: rgb(0, 255, 0);"></div></div>
                </div>
                """);
        ClipRect c = element(r, "c_bg").clipRect();
        assertEquals(12, c.radiusTopLeft(), 0.01f, "角丸の親の中の角丸の無いスクロール領域で親の角が消えている");
        assertEquals(12, c.radiusBottomRight(), 0.01f);

        float[] disjoint = BoxDecorations.intersectClip(new float[]{0, 0, 10, 10, 0, 0, 0, 0}, new float[]{20, 20, 30, 30, 0, 0, 0, 0});
        assertTrue(disjoint[2] >= disjoint[0] && disjoint[3] >= disjoint[1], "交わらないクリップが負の大きさ");
        assertEquals(0, disjoint[2] - disjoint[0], 0.001f);
    }

    @Test
    public void testVisibilityHiddenSkipsOwnPaintButKeepsVisibleDescendants() {
        Rendered r = render("""
                <div id="h" style="visibility: hidden; height: 30px; background-color: rgb(255, 0, 0); border: 1px solid; box-shadow: 0 0 0 2px rgb(0, 0, 0);">hidden text
                  <div id="v" style="visibility: visible; height: 10px; background-color: rgb(0, 255, 0);"></div>
                  <div id="i" style="height: 10px; background-color: rgb(0, 255, 0);"></div>
                </div>
                <div id="after" style="height: 10px;"></div>
                """);
        assertTrue(r.elements.stream().noneMatch(e -> e.id().startsWith("h_")), "visibility: hidden の箱の部品が出ている");
        assertTrue(r.elements.stream().noneMatch(e -> e.type() == ElementType.TEXT && e.text().contains("hidden")),
                "visibility: hidden の文字が描かれている");
        assertNotNull(element(r, "v_bg"), "visible に戻した子孫が描かれていない");
        assertEquals(null, element(r, "i_bg"), "visibility を継いだ子が描かれている");
        // 場所は取る
        assertTrue(find(r.root, "after").y() >= find(r.root, "h").y() + 30);
    }

    @Test
    public void testBoxShadowReadsOffsetSpreadBlurAndInset() {
        List<BoxDecorations.Shadow> shadows = BoxDecorations.shadows(io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.ShadowList.parse(
                "2px 3px 4px 1px rgba(0, 0, 0, 0.5), inset 0 0 0 2px rgb(255, 0, 0), 1px 1px"), 0xFF00FF00);
        assertEquals(3, shadows.size());
        BoxDecorations.Shadow s = shadows.getFirst();
        assertEquals(2, s.offsetX(), 0.01f);
        assertEquals(3, s.offsetY(), 0.01f);
        assertEquals(4, s.blur(), 0.01f);
        assertEquals(1, s.spread(), 0.01f);
        assertTrue(!s.inset());
        assertTrue(shadows.get(1).inset());
        assertEquals(RED, shadows.get(1).color());
        assertEquals(GREEN, shadows.get(2).color(), "色の無い影は currentcolor");
        assertTrue(BoxDecorations.shadows(io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.ShadowList.parse("2px rgb(0, 0, 0)"), 0).isEmpty(),
                "長さが 1 つの影は無効");

        Rendered r = render("<div id=\"a\" style=\"margin: 20px; width: 40px; height: 20px; background-color: rgb(255, 255, 255); box-shadow: 5px 6px 0 2px rgb(0, 0, 0);\"></div>");
        TestBoxes.Box a = find(r.root, "a");
        List<TestItem> parts = parts(r, "a_shadow");
        assertEquals(1, parts.size(), "ぼかしの無い影は 1 枚");
        TestItem shadow = parts.getFirst();
        TestItem absShadow = TestItems.absolute(r.elements, shadow);
        assertEquals(Math.round(a.x() + 5 - 2), absShadow.x());
        assertEquals(Math.round(a.y() + 6 - 2), absShadow.y());
        assertEquals(44, absShadow.width());
        assertEquals(24, absShadow.height());
        assertEquals(0xFF000000, shadow.bgColor());
        // 影は箱の背景より下
        assertTrue(r.elements.indexOf(shadow) < r.elements.indexOf(element(r, "a_bg")));

        Rendered blurred = render("<div id=\"a\" style=\"width: 40px; height: 20px; box-shadow: 0 0 8px rgb(0, 0, 0);\"></div>");
        List<TestItem> blurParts = parts(blurred, "a_shadow");
        assertEquals(1, blurParts.size(), "ぼかしは 1 枚の板（減衰はシェーダーが辺からの距離で計算する）");
        TestItem blurShadow = blurParts.getFirst();
        assertEquals(8.0f, blurShadow.shadowBlur());
        // 板は影の形から、ぼかしが消える所（ぼかし半径の 1.5 倍）まで外側へ広い
        assertEquals(40 + 2 * 12, blurShadow.width());
        assertEquals(20 + 2 * 12, blurShadow.height());
    }

    @Test
    public void testInsetShadowPaintsInsideThePaddingBoxAboveTheBackground() {
        Rendered r = render("<div id=\"a\" style=\"width: 40px; height: 20px; border: 2px solid rgb(0, 0, 255); border-radius: 6px; background-color: rgb(255, 255, 255); box-shadow: inset 1px 2px 4px 3px rgb(255, 0, 0);\"></div>");
        TestBoxes.Box a = find(r.root, "a");
        List<TestItem> shadows = r.elements.stream().filter(e -> e.id().startsWith("a_shadow_in")).toList();
        assertEquals(1, shadows.size(), "内側の影は 1 枚（穴の外をシェーダーが減衰させて塗る）");
        TestItem shadow = shadows.getFirst();
        assertEquals(Math.round(a.x() + 2), shadow.x());
        assertEquals(Math.round(a.y() + 2), shadow.y());
        assertEquals(40, shadow.width());
        assertEquals(20, shadow.height());
        assertEquals(RED, shadow.bgColor());
        assertEquals(4.0f, shadow.shadowBlur());
        ShadowShape hole = shadow.shadowShape();
        assertNotNull(hole);
        assertTrue(hole.inset());
        // 穴 = パディングボックスをオフセット (1, 2) だけずらして広がり 3 だけ縮めた矩形。角丸（内側 4px）は広がりの分だけ小さい
        assertEquals(a.x() + 2 + 1 + 3, hole.x0(), 0.01);
        assertEquals(a.y() + 2 + 2 + 3, hole.y0(), 0.01);
        assertEquals(a.x() + 2 + 40 + 1 - 3, hole.x1(), 0.01);
        assertEquals(a.y() + 2 + 20 + 2 - 3, hole.y1(), 0.01);
        assertEquals(1f, hole.rTL(), 0.01);
        assertTrue(r.elements.indexOf(shadow) > r.elements.indexOf(element(r, "a_bg")), "内側の影が背景より下");
        assertTrue(r.elements.indexOf(shadow) < r.elements.indexOf(r.elements.stream().filter(e -> e.id().startsWith("a_b_")).findFirst().orElseThrow()), "内側の影が枠線より上");
    }

    @Test
    public void testBlurredOuterShadowCarriesTheBoxAsAHole() {
        Rendered r = render("<div id=\"a\" style=\"margin: 20px; width: 40px; height: 20px; border-radius: 5px; box-shadow: 0 0 8px rgb(0, 0, 0);\"></div>");
        TestBoxes.Box a = find(r.root, "a");
        ShadowShape hole = parts(r, "a_shadow").getFirst().shadowShape();
        assertNotNull(hole, "ぼかした外側の影は箱の形を穴として持つ（透明な箱の内側に影が透けない）");
        assertEquals(false, hole.inset());
        float ox = Math.round(a.x()), oy = Math.round(a.y());
        assertEquals(a.x() - ox, hole.x0(), 0.01);
        assertEquals(a.y() + a.h() - oy, hole.y1(), 0.01);
        assertEquals(5f, hole.rTL(), 0.01);
    }

    @Test
    public void testTransformOriginReadsLengthsAndKeywords() {
        Rendered r = render("<div id=\"a\" style=\"width: 80px; height: 40px; transform: rotate(10deg); transform-origin: 0 0;\"></div>"
                + "<div id=\"b\" style=\"width: 80px; height: 40px; transform: rotate(10deg); transform-origin: 20px 10px;\"></div>"
                + "<div id=\"c\" style=\"width: 80px; height: 40px; transform: rotate(10deg); transform-origin: right bottom;\"></div>");
        assertEquals(0f, element(r, "a").originX(), 0.001);
        assertEquals(0f, element(r, "a").originY(), 0.001);
        assertEquals(0.25f, element(r, "b").originX(), 0.001);
        assertEquals(0.25f, element(r, "b").originY(), 0.001);
        assertEquals(1f, element(r, "c").originX(), 0.001);
        assertEquals(1f, element(r, "c").originY(), 0.001);
    }

    @Test
    public void testLinearGradientAnglesAndMultipleStops() {
        CssGradient.LinearGradient g = (CssGradient.LinearGradient) CssGradient.parse("linear-gradient(to right, rgb(255, 0, 0), rgb(0, 255, 0) 25%, rgb(0, 0, 255))");
        assertNotNull(g);
        assertEquals(90, g.angle(), 0.001);
        assertEquals(3, g.stops().size());
        ShaderGradient multi = Gradients.shaderGradient(g, 0, 0, 100, 10);
        assertArrayEquals(new int[]{RED, GREEN, 0xFF0000FF}, multi.colors(), "停止点 3 つの 1 命令");
        // 区間の境目は 25%（線の長さ 100px の 25px）
        assertArrayEquals(new float[]{0f, 0.25f, 1f}, multi.positions(), 0.001f, "停止点の位置");

        // to top は下から上へ: 上が終点
        CssGradient.LinearGradient up = (CssGradient.LinearGradient) CssGradient.parse("linear-gradient(0.5turn, rgb(255, 0, 0), rgb(0, 255, 0))");
        assertEquals(180, up.angle(), 0.001);
        CssGradient.LinearGradient top = (CssGradient.LinearGradient) CssGradient.parse("linear-gradient(to top, rgb(255, 0, 0), rgb(0, 255, 0))");
        ShaderGradient t = Gradients.shaderGradient(top, 0, 0, 10, 10);
        assertEquals(GREEN, ShaderGradientEmulator.colorOf(t, 5, 0.01f), "上は終点の緑");
        assertEquals(RED, ShaderGradientEmulator.colorOf(t, 5, 9.99f), "下は始点の赤");

        // 45deg の正方形は左下が始点、右上が終点で、左上と右下は同じ位置（中間の色）
        CssGradient.LinearGradient diag = (CssGradient.LinearGradient) CssGradient.parse("linear-gradient(45deg, rgb(255, 0, 0), rgb(0, 0, 255))");
        ShaderGradient d = Gradients.shaderGradient(diag, 0, 0, 10, 10);
        assertEquals(RED, ShaderGradientEmulator.colorOf(d, 0, 10) & 0xFFFFFFFF, "左下は始点");
        assertEquals(0xFF0000FF, ShaderGradientEmulator.colorOf(d, 10, 0), "右上は終点");
        assertEquals(ShaderGradientEmulator.colorOf(d, 0, 0), ShaderGradientEmulator.colorOf(d, 10, 10), "45deg の左上と右下は同じ位置");

        // 以前は 10deg が "0deg" を含むので上向きになっていた
        assertEquals(10, ((CssGradient.LinearGradient) CssGradient.parse("linear-gradient(10deg, red, blue)")).angle(), 0.001);
        // to top right は箱の縦横比で決まる
        CssGradient.LinearGradient corner = (CssGradient.LinearGradient) CssGradient.parse("linear-gradient(to top right, red, blue)");
        assertEquals(Math.toDegrees(Math.atan2(10, 20)), corner.angleFor(20, 10), 0.001);
    }

    @Test
    public void testMultiStopGradientIsDrawnByOneShaderOp() {
        Rendered r = render("<div id=\"a\" style=\"width: 60px; height: 20px; border-radius: 8px; background-image: linear-gradient(to right, rgb(255, 0, 0), rgb(0, 255, 0), rgb(0, 0, 255));\"></div>");
        List<TestItem> segments = parts(r, "a_bgl0");
        assertEquals(1, segments.size(), "停止点 3 つも 1 命令（帯に刻まず、区間ごとの矩形も重ねない。BX-323B ②）");
        for (TestItem s : segments) {
            assertNotNull(s.shaderGradient(), "シェーダーのグラデーション");
            // 角丸の形は塗る範囲（箱）そのものの半径で、祖先のクリップ（ここでは無し）とは別に持つ。
            // 合成した 1 つの角丸矩形にすると、祖先の縁が箱を切ったとき切り口の角に半径が付いて形が歪む
            assertEquals(8, s.borderRadii().topLeft(), 0.01f, "区間が箱の角丸で描かれる");
            assertNull(s.clipRect(), "祖先のクリップが無ければ、切り取りは無い");
            assertEquals(segments.getFirst().x(), s.x());
            assertEquals(segments.getFirst().width(), s.width());
        }
        assertArrayEquals(new int[]{RED, GREEN, 0xFF0000FF}, segments.getFirst().shaderGradient().colors());
    }

    @Test
    public void testRepeatingAndConicGradientsAreDrawnByTheShaderToo() {
        Rendered r = render("<div id=\"a\" style=\"width: 60px; height: 20px; background-image: repeating-linear-gradient(to right, rgb(255, 0, 0), rgb(0, 255, 0) 20px);\"></div>"
                + "<div id=\"b\" style=\"width: 40px; height: 40px; background-image: conic-gradient(rgb(255, 0, 0), rgb(0, 0, 255));\"></div>");
        List<TestItem> repeating = parts(r, "a_bgl0");
        assertEquals(1, repeating.size(), "繰り返しも 1 命令（周期への畳みはシェーダーが行う）");
        assertTrue(repeating.getFirst().shaderGradient().repeatPeriod() > 0);
        List<TestItem> conic = parts(r, "b_bgl0");
        assertEquals(1, conic.size());
        assertEquals(io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient.CONIC, conic.getFirst().shaderGradient().kind());
    }

    @Test
    public void testTransformIsComposedInDeclarationOrderIntoTheDisplayItem() {
        Rendered r = render("<div id=\"a\" style=\"width: 40px; height: 20px; transform: scale(2) translate(10px, 5px);\"></div>"
                + "<div id=\"b\" style=\"width: 40px; height: 20px; transform: translate(10px, 5px) scale(2);\"></div>"
                + "<div id=\"c\" style=\"width: 40px; height: 20px; translate: 10px 20px; rotate: 90deg; scale: 2; transform: translateX(5px);\"></div>");
        TestItem a = element(r, "a");
        assertEquals(20f, a.translateX(), 0.001f, "scale してから translate は、平行移動も拡大される");
        assertEquals(10f, a.translateY(), 0.001f);
        assertEquals(2f, a.scaleX(), 0.001f);
        TestItem b = element(r, "b");
        assertEquals(10f, b.translateX(), 0.001f, "translate してから scale は、平行移動はそのまま");
        assertEquals(5f, b.translateY(), 0.001f);
        TestItem c = element(r, "c");
        assertEquals(10f, c.translateX(), 0.001f, "個別プロパティが先、transform はその座標系の中");
        assertEquals(30f, c.translateY(), 0.001f);
        assertEquals(2f, c.scaleX(), 0.001f);
        assertEquals(90f, c.rotate(), 0.001f);
    }

    // ---- BX-415

    @Test
    public void testCornerLonghandsReachTheDrawnBox() {
        Rendered r = render("<div id=\"a\" style=\"width: 40px; height: 20px; background-color: red; "
                + "border-radius: 8px; border-top-left-radius: 0; border-bottom-right-radius: 0.25em; font-size: 16px;\"></div>");
        TestItem bg = element(r, "a_bg");
        assertNotNull(bg);
        // 以前は描画が border-radius の文字列しか読まず、角のロングハンドを無視していた
        assertEquals(0, bg.borderRadii().topLeft());
        assertEquals(8, bg.borderRadii().topRight());
        assertEquals(4, bg.borderRadii().bottomRight());
        assertEquals(8, bg.borderRadii().bottomLeft());
    }

    @Test
    public void testTransparentTextColorIsNotWhitened() {
        Rendered r = render("<p style=\"color: transparent\">ghost</p><p style=\"color: #ff000080\">half</p>");
        TestItem ghost = r.elements.stream().filter(e -> e.type() == ElementType.TEXT && e.text().contains("ghost"))
                .findFirst().orElseThrow();
        // 以前は 0x00000000 をオフホワイト（0xFFF5F5F0）に書き換えていた
        assertEquals(0x00000000, ghost.color());
        TestItem half = r.elements.stream().filter(e -> e.type() == ElementType.TEXT && e.text().contains("half"))
                .findFirst().orElseThrow();
        assertEquals(0x80FF0000, half.color());
    }

    @Test
    public void testMinecraftPaletteIsAvailableAsVariables() {
        Rendered r = io.github.bulixengine.test_support.McTestHostElements.call(
                () -> render("<p style=\"color: var(--mc-red)\">mc</p><p style=\"color: red\">css</p>"));
        TestItem mc = r.elements.stream().filter(e -> e.type() == ElementType.TEXT && e.text().contains("mc"))
                .findFirst().orElseThrow();
        TestItem css = r.elements.stream().filter(e -> e.type() == ElementType.TEXT && e.text().contains("css"))
                .findFirst().orElseThrow();
        // 名前付き色は CSS の値、Minecraft の色はホストの既定のスタイル（利用者の層。試験は McTestHostElements）の --mc-* 変数
        assertEquals(0xFFFF5555, mc.color());
        assertEquals(RED, css.color());
    }

    // ==========================================
    // BX-416: インラインボックスの断片
    // ==========================================

    @Test
    public void testInlineBoxPaintsOneBackgroundPerLineAndSlicesItsBorders() {
        Rendered r = render("<div style=\"width: 60px;\"><span id=\"s\" style=\"border: 2px solid rgb(255, 0, 0); background-color: rgb(0, 255, 0); padding: 0 3px;\">alpha beta gamma delta</span></div>");
        List<? extends io.github.bulixengine.core.l4_paint.scene_building.draw_ops.SceneRun> frags = find(r.root, "s").runs();
        assertTrue(frags.size() > 1, "折り返しが起きていない");
        // 以前は語ごとに背景の部品があり、枠線は描かれなかった
        assertEquals(frags.size(), numbered(r, "s_frag_").size());
        assertEquals(frags.size(), numbered(r, "s_b_top_").size());
        assertEquals(frags.size(), numbered(r, "s_b_bottom_").size());
        // 左の枠線は最初の断片、右の枠線は最後の断片だけ
        List<TestItem> lefts = numbered(r, "s_b_left_");
        List<TestItem> rights = numbered(r, "s_b_right_");
        assertEquals(1, lefts.size());
        assertEquals(1, rights.size());
        TestItem absLeft = TestItems.absolute(r.elements, lefts.getFirst());
        TestItem absRight = TestItems.absolute(r.elements, rights.getFirst());
        assertEquals(Math.round(frags.getFirst().x()), absLeft.x());
        assertEquals(Math.round(frags.getFirst().y()), absLeft.y());
        var last = frags.getLast();
        assertEquals(Math.round(last.x() + last.w()), absRight.x() + absRight.width());
        assertEquals(RED, lefts.getFirst().bgColor());
        assertEquals(0xFF00FF00, numbered(r, "s_frag_").getFirst().bgColor());
    }

    @Test
    public void testInlineBoxRoundsOnlyTheOuterEndsOfItsFragments() {
        Rendered r = render("<div style=\"width: 60px;\"><span id=\"s\" style=\"border: 1px solid; border-radius: 4px;\">alpha beta gamma delta</span></div>");
        List<TestItem> rings = numbered(r, "s_b_round_");
        assertTrue(rings.size() > 1, "折り返しが起きていない");
        TestItem first = rings.getFirst(), last = rings.getLast();
        assertEquals(4, first.borderRadii().topLeft());
        assertEquals(0, first.borderRadii().topRight());
        assertEquals(0, first.roundedBorder().widthRight(), 0.01f);
        assertEquals(1, first.roundedBorder().widthLeft(), 0.01f);
        assertEquals(0, last.borderRadii().bottomLeft());
        assertEquals(4, last.borderRadii().bottomRight());
        assertEquals(0, last.roundedBorder().widthLeft(), 0.01f);
    }

    @Test
    public void testInlineBlockIsPaintedAsABoxNotAsAFragment() {
        // 行に置いた不可分なインラインも断片を持つが、描画は箱として（枠線つきで）行う
        Rendered r = render("<div style=\"font-size: 0;\"><span id=\"ib\" style=\"display: inline-block; width: 20px; height: 10px; border: 1px solid;\"></span></div>");
        assertNotNull(element(r, "ib_b_top"), "inline-block の枠線が描かれていない");
        assertTrue(numbered(r, "ib_frag_").isEmpty());
    }

    // ==========================================

    /** {@code <prefix><番号>} の部品を描画順に。 */
    private static List<TestItem> numbered(Rendered r, String prefix) {
        return r.elements.stream().filter(e -> e.id().startsWith(prefix) && e.id().substring(prefix.length()).matches("\\d+")).toList();
    }

    private record Rendered(TestBoxes.Box root, List<TestItem> elements) {}

    private static Rendered render(String html) {
        Document doc = DocumentLoader.parseDocument(
                "<html><head><style>body { margin: 0; }</style></head><body>" + html + "</body></html>", "", VIEWPORT_W, VIEWPORT_H);
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, VIEWPORT_W, VIEWPORT_H, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene());
                return new Rendered(root, TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, VIEWPORT_W, VIEWPORT_H, java.util.Map.of(), new ScrollState(), FontResolver.FALLBACK, new io.github.bulixengine.core.l2_document.dom.InteractionState())));
    }

    private static TestItem element(Rendered r, String id) {
        return r.elements.stream().filter(e -> e.id().equals(id)).findFirst().orElse(null);
    }

    /** 番号の付く部品（{@code <prefix>} と {@code <prefix>_<n>}）を描画順に。 */
    private static List<TestItem> parts(Rendered r, String prefix) {
        return r.elements.stream().filter(e -> e.id().equals(prefix) || e.id().startsWith(prefix + "_")).toList();
    }

    private static TestBoxes.Box find(TestBoxes.Box box, String id) {
        if (box.node != null && id.equals(box.node.getAttribute("id"))) return box;
        for (TestBoxes.Box child : TestBoxes.elements(box)) {
            TestBoxes.Box hit = find(child, id);
            if (hit != null) return hit;
        }
        return null;
    }

    /**
     * 箱を描いた順（箱の節の最初の表示項目の順。項目を持たない箱は含まない）。旧経路の {@code DisplayListBuilder.paintOrder} の代わりに、
     * 描いた結果（表示リスト）から読む。
     */
    private static List<TestBoxes.Box> paintOrder(TestBoxes.Box root, List<TestItem> items) {
        java.util.Map<String, Integer> first = new java.util.HashMap<>();
        for (int i = 0; i < items.size(); i++) first.putIfAbsent(items.get(i).baseId(), i);
        List<TestBoxes.Box> all = new java.util.ArrayList<>();
        collectAll(root, all);
        all.removeIf(b -> b.isAnonymous || b.node == null || !first.containsKey(b.node.getId()));
        all.sort(java.util.Comparator.comparingInt(b -> first.get(b.node.getId())));
        return all;
    }

    private static void collectAll(TestBoxes.Box b, List<TestBoxes.Box> out) {
        out.add(b);
        for (TestBoxes.Box c : b.paintChildren()) collectAll(c, out);
    }
}
