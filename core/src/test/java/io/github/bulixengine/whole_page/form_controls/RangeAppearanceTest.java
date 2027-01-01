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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * レンジの見た目を Chrome（Windows・ライトテーマ）に合わせる。Chrome を 4 倍で撮って確かめた描き方:
 * 箱の幅いっぱい・縦の中央に高さ 8px の角丸の溝（#efefef）、値までは #0075ff、溝全体に 50% の #767676 の枠、つまみは直径 16px の #0075ff の円で、
 * 中心は両端から 8px の間を動く。作者の背景・枠線は描かない（大きさには効く）。{@code accent-color} が溝と見分けにくければ
 * 溝は暗い配色（#3b3b3b、枠は 50% の #cfcfcf）。{@code appearance: none} なら作者の CSS の箱に部品のつまみだけを重ねる。
 *
 * 何が壊れていたか: 以前は溝の太さとつまみの直径を箱の高さの 30% / 80% にしていて、溝が細く、作者の背景や枠線も描いていた。
 */
public class RangeAppearanceTest {

    private static List<TestItem> render(String body) {
        Document doc = DocumentLoader.parseDocument("<html><head><style>body { margin: 0; }</style></head><body>" + body + "</body></html>",
                "", 400, 200);
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, 400, 200, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene());
        return TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, 400, 200, java.util.Map.of(), new ScrollState(), FontResolver.FALLBACK, new io.github.bulixengine.core.l2_document.dom.InteractionState()));
    }

    private static TestItem part(List<TestItem> items, String id) {
        return items.stream().filter(i -> i.id().equals(id)).findFirst().orElseThrow(() -> new AssertionError(id + " が無い"));
    }

    @Test
    void defaultSliderUsesChromeTrackAndThumbColours() {
        List<TestItem> items = render("<input id=\"s\" type=\"range\" value=\"50\" style=\"margin: 0\">");
        TestItem slider = part(items, "s_input");
        assertEquals(ElementType.RECT, slider.type(), "部品は原始的な矩形と図形（BX-323C ②）");
        assertEquals(129, slider.width(), "UA の既定の幅");
        assertEquals(16, slider.height());
        assertEquals("", slider.text(), "値は文字で運ばない（図形の位置になる）");
        assertEquals(0, slider.bgColor() >>> 24, "箱の背景は塗らない");
        assertEquals(0xFF0075FF, slider.color(), "つまみと値の側");
        ItemFigure f = slider.figure();
        assertEquals(5, f.size(), "溝の枠・溝・値の枠・値・つまみ");
        assertEquals(0xFFB2B2B2, f.color(0, slider.color()), "溝の枠（50% の #767676 を溝の上に重ねて #b2b2b2）");
        assertEquals(0xFFEFEFEF, f.color(1, slider.color()), "溝");
        assertEquals(0xFF3B76BA, f.color(2, slider.color()), "値の上の枠（50% の #767676 を #0075ff に重ねる。Chrome の実測は #3b75ba で 1 違う）");
        assertEquals(0xFF0075FF, f.color(4, slider.color()), "つまみ");
        // つまみの中心は両端から 8px の間を動く（値 50 の中心は箱の中央）。丸めた箱の幅で解く
        float centre = (f.len(4, 0, 129, 16) + f.len(4, 2, 129, 16)) / 2f;
        assertEquals(129 / 2f, centre, 1e-4f);
        assertEquals(16f, f.len(4, 2, 129, 16) - f.len(4, 0, 129, 16), 1e-4f, "つまみの直径 16px");
        assertEquals(8f, f.len(1, 3, 129, 16) - f.len(1, 1, 129, 16) + 2f, 1e-4f, "溝の高さ 8px（内側は 1px ずつ狭い）");
    }

    /** Chrome の実測: 作者の border / padding / background は描かれないが、箱は 139×26 に広がり、溝とつまみは border box を使う。 */
    @Test
    void authorBackgroundAndBorderAreNotPaintedButSizeTheBox() {
        List<TestItem> items = render("<input id=\"s\" type=\"range\" style=\"margin: 0; background: #ff0000; "
                + "border: 2px solid #ffff00; color: #008000; padding: 3px; border-radius: 0\">");
        TestItem slider = part(items, "s_input");
        assertEquals(139, slider.width(), "129 + padding 6 + border 4");
        assertEquals(26, slider.height());
        assertEquals(0xFF0075FF, slider.color(), "作者の color ではなく部品の強調色");
        assertTrue(items.stream().noneMatch(i -> i.baseId().equals("s") && i.type() != ElementType.NODE && (i.bgColor() == 0xFFFF0000 || i.bgColor() == 0xFFFFFF00)),
                "作者の背景・枠線を描かない（描かれない錨の NODE は除く）");
    }

    @Test
    void lightAccentColourSwitchesTheTrackToTheDarkScheme() {
        List<TestItem> items = render("<input id=\"m\" type=\"range\" style=\"accent-color: #ff00ff\">"
                + "<input id=\"n\" type=\"range\" style=\"accent-color: #004080\">");
        TestItem magenta = part(items, "m_input");
        assertEquals(0xFFFF00FF, magenta.color());
        assertEquals(0xFF3B3B3B, magenta.figure().color(1, magenta.color()), "#efefef とのコントラスト比が 3 未満なら暗い溝");
        assertEquals(0xFF858585, magenta.figure().color(0, magenta.color()), "暗い溝の上で #858585（50% の #cfcfcf）");
        TestItem navy = part(items, "n_input");
        assertEquals(0xFF004080, navy.color());
        assertEquals(0xFFEFEFEF, navy.figure().color(1, navy.color()), "見分けられる色なら明るい溝のまま");
    }

    @Test
    void appearanceNoneDrawsAuthorBoxWithOnlyTheThumb() {
        List<TestItem> items = render("<input id=\"s\" type=\"range\" style=\"appearance: none; background: #ff0000; height: 10px\">");
        assertEquals(0xFFFF0000, part(items, "s_bg").bgColor(), "作者の背景");
        TestItem thumb = part(items, "s_input");
        assertEquals(0, thumb.bgColor() >>> 24, "溝は描かない");
        assertEquals(1, thumb.figure().size(), "つまみだけ");
        assertEquals(0xFF0075FF, thumb.color(), "つまみは部品のまま");
    }

    /** つまみは書く向きに沿って動く（Chrome と同じ。BX-402）。以前は、縦書きでも横長のまま、右から左の文章でも左端が最小だった。 */
    @Test
    void aSliderFollowsItsWritingDirection() {
        assertThumb("direction: rtl", 129, 16, 129 - 36.25f);
        assertThumb("writing-mode: vertical-lr", 16, 129, 36.25f);
        assertThumb("writing-mode: vertical-rl; direction: rtl", 16, 129, 129 - 36.25f);
        assertThumb("writing-mode: sideways-lr", 16, 129, 129 - 36.25f);
        assertThumb("writing-mode: sideways-lr; direction: rtl", 16, 129, 36.25f);
    }

    /** 値 25 のつまみ: 箱の大きさ、つまみの中心（動く向きの、左か上から）、値の側の帯が最小の端から中心まで届くこと。 */
    private static void assertThumb(String style, int width, int height, float centre) {
        TestItem slider = part(render("<input id=\"s\" type=\"range\" value=\"25\" style=\"margin: 0; " + style + "\">"), "s_input");
        assertEquals(width, slider.width(), style);
        assertEquals(height, slider.height(), style);
        ItemFigure f = slider.figure();
        int axis = height > width ? 1 : 0, length = Math.max(width, height);
        assertEquals(centre, (f.len(4, axis, width, height) + f.len(4, axis + 2, width, height)) / 2f, 0.51f, style + ": つまみの中心");
        boolean fromEnd = centre > length / 2f;
        assertEquals(fromEnd ? length : 0f, f.len(2, fromEnd ? axis + 2 : axis, width, height), 1e-3f, style + ": 値の帯の始まり");
    }

    /** 押した所につまみの中心が来る（つまみの中心は両端から 8px の間を動く）。 */
    @Test
    void pointerPositionMapsToTheThumbCentre() {
        assertEquals(0f, io.github.bulixengine.core.l5_host.user_input.ControlInput.rangeRatio(8, 129), 1e-6);
        assertEquals(0f, io.github.bulixengine.core.l5_host.user_input.ControlInput.rangeRatio(2, 129), 1e-6);
        assertEquals(1f, io.github.bulixengine.core.l5_host.user_input.ControlInput.rangeRatio(121, 129), 1e-6);
        assertEquals(0.5f, io.github.bulixengine.core.l5_host.user_input.ControlInput.rangeRatio(64.5, 129), 1e-6);
    }
}
