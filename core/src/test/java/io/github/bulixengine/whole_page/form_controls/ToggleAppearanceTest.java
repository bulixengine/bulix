package io.github.bulixengine.whole_page.form_controls;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ItemFigure;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ラジオボタンとチェックボックスの見た目を Chrome（Windows・ライトテーマ）に合わせる。Chrome を撮って確かめた描き方:
 * <ul>
 *   <li>ラジオボタン: 13px の白い円、1px の輪（未選択 #767676・選択 #0075ff）、選択時は輪と同じ色の点（直径の 60%、中央）</li>
 *   <li>チェックボックス: 未選択は白い角丸（2px）の四角と #767676 の枠、選択・未確定は箱全体を #0075ff で塗り（枠なし）、
 *       白いチェックの印・横棒を重ねる</li>
 * </ul>
 *
 * 何が壊れていたか: 以前はどちらも選択の印が文字色（黒）の四角で、輪・箱の色も選択で変わらなかった。
 */
public class ToggleAppearanceTest {

    private static List<TestItem> render(String body) {
        Document doc = DocumentLoader.parseDocument("<html><head><style>body { margin: 0; }</style></head><body>" + body + "</body></html>",
                "", 200, 100);
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, 200, 100, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene());
        return TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, 200, 100, java.util.Map.of(), new ScrollState(), FontResolver.FALLBACK, new io.github.bulixengine.core.l2_document.dom.InteractionState()));
    }

    private static TestItem part(List<TestItem> items, String id) {
        return items.stream().filter(i -> i.id().equals(id)).findFirst().orElseThrow(() -> new AssertionError(id + " が無い"));
    }

    @Test
    void uncheckedIsAWhiteCircleWithAGreyRing() {
        List<TestItem> items = render("<input id=\"r\" type=\"radio\">");
        TestItem mark = part(items, "r_input");
        assertEquals(ElementType.RECT, mark.type(), "部品は原始的な矩形（BX-323C ②）");
        assertNull(mark.figure(), "未選択は点を描かない");
        assertEquals(13, mark.width(), "印は箱いっぱい（点の大きさは箱の直径から決まる）");
        assertEquals(13, mark.height());
        assertEquals(0xFFFFFFFF, mark.bgColor(), "白い円");
        TestItem ring = part(items, "r_b_round");
        assertEquals(0xFF767676, ring.roundedBorder().colorTop());
        assertEquals(1f, ring.roundedBorder().widthTop());
    }

    @Test
    void checkedUsesTheAccentColourForRingAndDot() {
        List<TestItem> items = render("<input id=\"r\" type=\"radio\" checked>");
        TestItem mark = part(items, "r_input");
        assertEquals(1, mark.figure().size(), "点は 1 つ");
        assertEquals(ItemFigure.RECT, mark.figure().kind(0));
        assertEquals(ItemFigure.PILL, mark.figure().rounding(0), "円（短い辺の半分の丸み）");
        assertEquals(0.6f * 13, mark.figure().len(0, 2, 13, 13) - mark.figure().len(0, 0, 13, 13), 1e-4f, "直径の 60%");
        assertEquals(0xFF0075FF, mark.figure().color(0, mark.color()), "点は Chrome の強調色");
        assertEquals(0xFF0075FF, mark.color(), "点は Chrome の強調色");
        assertEquals(0xFF0075FF, part(items, "r_b_round").roundedBorder().colorTop(), "選択時の輪も強調色");
    }

    @Test
    void accentColorOverridesTheCheckedColour() {
        List<TestItem> items = render("<input id=\"r\" type=\"radio\" checked style=\"accent-color: #ff0000\">"
                + "<input id=\"u\" type=\"radio\" style=\"accent-color: #ff0000\">");
        assertEquals(0xFFFF0000, part(items, "r_input").color());
        assertEquals(0xFFFF0000, part(items, "r_b_round").roundedBorder().colorTop());
        assertEquals(0xFF767676, part(items, "u_b_round").roundedBorder().colorTop(), "未選択の輪は accent-color によらない");
    }

    @Test
    void uncheckedCheckboxIsAWhiteBoxWithAGreyBorder() {
        List<TestItem> items = render("<input id=\"c\" type=\"checkbox\">");
        TestItem box = part(items, "c_input");
        assertEquals(ElementType.RECT, box.type(), "部品は原始的な矩形（BX-323C ②）");
        assertNull(box.figure(), "未選択は印を描かない");
        assertEquals(13, box.width());
        assertEquals(0xFFFFFFFF, box.bgColor());
        assertEquals(2, box.borderRadii().topLeft(), "角丸 2px");
        assertEquals(0xFF767676, part(items, "c_b_round").roundedBorder().colorTop());
    }

    @Test
    void checkedCheckboxIsFilledWithTheAccentColourAndHasNoBorder() {
        List<TestItem> items = render("<input id=\"c\" type=\"checkbox\" checked>");
        TestItem box = part(items, "c_input");
        assertEquals(2, box.figure().size(), "チェックの折れ線は 2 本の線分");
        assertEquals(ItemFigure.LINE, box.figure().kind(0));
        assertEquals(ItemFigure.LINE, box.figure().kind(1));
        assertEquals(0.16f * 13, box.figure().len(0, 4, 13, 13), 1e-4f, "太さは高さの 16%");
        assertEquals(0xFF0075FF, box.bgColor(), "箱全体を強調色で塗る");
        assertEquals(0xFFFFFFFF, box.color(), "印は白");
        assertTrue(items.stream().noneMatch(i -> i.id().startsWith("c_b")), "選択中は枠を描かない");
    }

    @Test
    void indeterminateCheckboxDrawsABarAndAccentColorApplies() {
        List<TestItem> items = render("<input id=\"c\" type=\"checkbox\" indeterminate>"
                + "<input id=\"d\" type=\"checkbox\" checked style=\"accent-color: #ff0000\">");
        TestItem box = part(items, "c_input");
        assertEquals(1, box.figure().size(), "未確定は横棒");
        assertEquals(ItemFigure.RECT, box.figure().kind(0));
        assertEquals(2f, box.figure().len(0, 4, 13, 13), 0f, "横棒の丸みの上限は 2px");
        assertEquals(0xFF0075FF, box.bgColor());
        assertEquals(0xFFFF0000, part(items, "d_input").bgColor());
    }

    /**
     * accent-color が白と見分けにくい（コントラスト比 3 未満）なら選択時だけ暗い配色（Chrome を 4 倍で撮った実測）:
     * チェックの印とラジオの輪と点の間が #3b3b3b。未確定の横棒は白のまま、未選択の部品と、見分けられる色（マゼンタ 3.1）は変わらない。
     */
    @Test
    void lightAccentColourSwitchesCheckedTogglesToTheDarkScheme() {
        List<TestItem> items = render("<input id=\"c\" type=\"checkbox\" checked style=\"accent-color: #ffff00\">"
                + "<input id=\"i\" type=\"checkbox\" indeterminate style=\"accent-color: #ffff00\">"
                + "<input id=\"r\" type=\"radio\" checked style=\"accent-color: #ff8000\">"
                + "<input id=\"u\" type=\"radio\" style=\"accent-color: #ff8000\">"
                + "<input id=\"m\" type=\"checkbox\" checked style=\"accent-color: #ff00ff\">");
        assertEquals(0xFFFFFF00, part(items, "c_input").bgColor());
        assertEquals(0xFF3B3B3B, part(items, "c_input").color(), "暗い印");
        assertEquals(0xFFFFFFFF, part(items, "i_input").color(), "未確定の横棒は白のまま");
        assertEquals(0xFF3B3B3B, part(items, "r_input").bgColor(), "輪と点の間が暗い");
        assertEquals(0xFFFF8000, part(items, "r_input").color());
        assertEquals(0xFFFFFFFF, part(items, "u_input").bgColor(), "未選択は白のまま");
        assertEquals(0xFFFFFFFF, part(items, "m_input").color(), "白とのコントラスト比 3.1 のマゼンタは白い印");
    }

    /** Chrome は部品の見た目に作者の枠線・背景・padding・文字色・枠の色を使わない。大きさも変わらない（実測）。 */
    @Test
    void authorBorderBackgroundAndPaddingAreIgnored() {
        List<TestItem> items = render("<input id=\"c\" type=\"checkbox\" style=\"border: 3px solid red; background: green; "
                + "border-radius: 0; padding: 5px; color: red; box-sizing: content-box\">"
                + "<input id=\"r\" type=\"radio\" checked style=\"border: 3px solid red; background: green; padding: 5px; border-color: blue\">");
        TestItem box = part(items, "c_input");
        assertEquals(13, box.width(), "作者の border / padding で大きくならない（content-box でも。Chrome は 13px）");
        assertEquals(13, box.height());
        assertEquals(0xFFFFFFFF, box.bgColor(), "作者の背景は塗らない");
        assertEquals(2, box.borderRadii().topLeft(), "作者の border-radius は効かない");
        assertEquals(0xFF767676, part(items, "c_b_round").roundedBorder().colorTop(), "作者の枠の色ではなく部品の色");
        assertEquals(1f, part(items, "c_b_round").roundedBorder().widthTop());
        assertTrue(items.stream().noneMatch(i -> i.id().equals("c_bg")), "作者の背景の部品を出さない");

        assertEquals(0xFF0075FF, part(items, "r_input").color(), "選択時の点は部品の強調色（作者の border-color ではない）");
        assertEquals(0xFF0075FF, part(items, "r_b_round").roundedBorder().colorTop());
        assertEquals(13, part(items, "r_input").width());
    }

    /** width / height は効き、部品は収まる最大の正方形を中央に描く（Chrome の 30×20 の実測で 20px の正方形が中央）。 */
    @Test
    void sizeIsHonouredAndTheControlIsCentredSquare() {
        List<TestItem> items = render("<input id=\"c\" type=\"checkbox\" checked style=\"width: 30px; height: 20px; margin: 0\">");
        TestItem box = part(items, "c_input");
        assertEquals(20, box.width());
        assertEquals(20, box.height());
        assertEquals(5, box.x(), "横は (30 - 20) / 2 だけ内側");
        assertEquals(0, box.y());
    }

    /** appearance: none（-webkit-appearance も）なら作者の CSS だけで描き、部品も印も描かない。 */
    @Test
    void appearanceNoneUsesAuthorCss() {
        List<TestItem> items = render("<input id=\"c\" type=\"checkbox\" checked style=\"appearance: none; border: 3px solid #ff0000; "
                + "background: #008000; width: 20px; height: 20px; margin: 0\">"
                + "<input id=\"r\" type=\"radio\" style=\"-webkit-appearance: none; border: 2px solid #ffff00; width: 16px; height: 16px\">");
        assertTrue(items.stream().noneMatch(i -> i.id().equals("c_input") || i.id().equals("r_input")), "部品を描かない");
        assertEquals(0xFF008000, part(items, "c_bg").bgColor(), "作者の背景");
        assertEquals(20, part(items, "c_bg").width());
        assertTrue(items.stream().anyMatch(i -> i.baseId().equals("c") && i.id().startsWith("c_b_") && i.bgColor() == 0xFFFF0000),
                "作者の枠線（UA は角丸を持たないので直線の枠）");
        assertTrue(items.stream().noneMatch(i -> i.id().equals("r_bg") && i.bgColor() != 0), "UA の背景は透明");
        assertTrue(items.stream().anyMatch(i -> i.baseId().equals("r") && i.id().startsWith("r_b_") && i.bgColor() == 0xFFFFFF00),
                "-webkit-appearance: none も同じ");
    }
}
