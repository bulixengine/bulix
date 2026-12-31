package io.github.bulixengine.core.l3_layout.constraint_space;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-309 ⑧: 上から組む断片化（{@code Fragmenter}・{@code ColumnFlow}）。列を 1 本ずつ前の列の再開の入力から組む形で決まる位置と、窓の方式
 * （組んだ中身の座標を列の窓で切る）では出せなかった位置を確かめる。期待値は WPT css-break・css-multicol の参照（Chrome の LayoutNG と同じ）。
 *
 * <ul>
 *   <li>指定した高さの箱の断片の高さの和は指定した高さ（{@code consumedBlockSize}）で、後ろの兄弟は箱が使った高さの下から続く。</li>
 *   <li>float の送り: 列に収まらない分けない float は丸ごと次の列へ送り、行と重ねない。</li>
 *   <li>{@code Extras} の同時の合成: 切り出した断片の制約は、表の枠線・サブグリッドの軸・断片化の器を消さずに印（{@link BreakToken}）を持つ。</li>
 * </ul>
 */
class FragmenterTest {
    private static final String CSS = "<style>html,body{margin:0;font:16px/20px monospace} p{margin:0}</style>";

    /** {@code id} の要素の断片と、その border-box の絶対位置（文書の順）。 */
    private record Hit(LayoutFragment f, float x, float y) {
        float h() {
            return f.height;
        }
    }

    private static LayoutFragment layout(String html) {
        return new SpikeView(CSS + html, 400, 400).frame();
    }

    private static List<Hit> all(LayoutFragment root, String id) {
        List<Hit> out = new ArrayList<>();
        collect(root, 0, 0, id, out);
        return out;
    }

    private static void collect(LayoutFragment f, float x, float y, String id, List<Hit> out) {
        if (f.box != null && f.box.node != null && id.equals(f.box.node.getAttribute("id"))) out.add(new Hit(f, x, y));
        float cx = x + f.insetLeft, cy = y + f.insetTop;
        if (f.lines != null) {
            for (LineFragment l : f.lines) for (PlacedFragment a : l.atoms()) collect(a.frag(), cx + l.x() + a.x(), cy + l.y() + a.y(), id, out);
        }
        if (f.flow != null) f.flow.forEach((c, x1, y1) -> collect(c, cx + x1, cy + y1, id, out));
        if (f.oof != null) for (PlacedFragment p : f.oof) collect(p.frag(), x + p.x(), y + p.y(), id, out);
    }

    private static void assertAt(Hit h, float x, float y, float height) {
        assertEquals(x, h.x, 0.01f, "x");
        assertEquals(y, h.y, 0.01f, "y");
        assertEquals(height, h.h(), 0.01f, "h");
    }

    // ==========================================
    // consumedBlockSize
    // ==========================================

    @Test
    void aSiblingAfterAFixedHeightBoxFollowsTheHeightTheBoxUsedNotItsOverflow() {
        // 高さ 70 の箱の中の 200 は次の列へはみ出して続くが、箱は 1 列目で高さを使い切る。後ろの兄弟は 1 列目の 70 と、2 列目の先頭（箱の断片は
        // 高さ 0）から続く（WPT css-break overflowed-block-with-room-after-000）
        LayoutFragment root = layout("<div id=m style='columns:2;column-fill:auto;column-gap:0;width:100px;height:100px'>"
                + "<div id=a style='height:70px'><div style='height:200px'><div id=g1 style='height:70px'></div><div style='height:60px'></div>"
                + "<div id=g2 style='height:70px'></div></div></div><div id=c style='height:30px'></div><div id=d style='height:30px'></div></div>");
        List<Hit> a = all(root, "a");
        assertEquals(2, a.size());
        assertAt(a.get(0), 0, 0, 70);
        assertAt(a.get(1), 50, 0, 0);
        assertAt(all(root, "c").get(0), 0, 70, 30);
        assertAt(all(root, "d").get(0), 50, 0, 30);
        assertAt(all(root, "g2").get(0), 50, 30, 70);
    }

    // ==========================================
    // 列に丸ごと収まる箱を 1 つの原子に数える（列 1 本の費用を列の箱の数に比例させる）
    // ==========================================

    @Test
    void aBreakAvoidedBeforeAnUnbreakableBoxMovesIntoTheLinesOfTheParagraphAboveIt() {
        // 8 行の段落（160）は 1 列目（200）に丸ごと収まるので、区切りを探すときは 1 つの原子に数える。後ろの箱は分けられず、前の区切りを避ける
        // ので、区切りは段落の行の間へ戻る（widows 2）: 2 列目は段落の最後の 2 行から始まる。1 つに数えたままだと段落の前で区切ってしまう
        LayoutFragment root = layout("<div style='columns:2;column-fill:auto;column-gap:0;width:200px;height:200px'>"
                + "<p id=p>1<br>2<br>3<br>4<br>5<br>6<br>7<br>8</p><div id=b style='height:100px;break-before:avoid;break-inside:avoid'></div></div>");
        List<Hit> p = all(root, "p");
        assertEquals(2, p.size());
        assertAt(p.get(0), 0, 0, 200); // 次の列へ続く断片は列の下端まで伸びる（CSS Fragmentation 3 §4.4）
        assertEquals(6, p.get(0).f().lines.length);
        assertAt(p.get(1), 100, 0, 40);
        assertAt(all(root, "b").get(0), 100, 40, 100);
    }

    @Test
    void anAvoidedBreakThatBacksOverTwoParagraphsCountedWholeFindsTheLinesOfTheFirst() {
        // 区切りを数え直す箱を区切りの近くから広げる（BX-309 ⑨）: 分けない箱 c の前と段落 b の前の区切りは避けるので、区切りは b を退けて
        // （b から行ごとに数え直す）さらに a の後ろも退け、a の行の間（orphans・widows 1）へ戻る。a まで広げずに止めると、避けるのをやめて
        // c の前で区切ってしまう
        LayoutFragment root = layout("<div style='columns:2;column-fill:auto;column-gap:0;width:200px;height:100px'>"
                + "<p id=a style='orphans:1;widows:1;break-after:avoid'>1<br>2<br>3</p><p id=b style='break-after:avoid'>4</p>"
                + "<div id=c style='height:40px;break-inside:avoid'></div></div>");
        List<Hit> a = all(root, "a");
        assertEquals(2, a.size());
        assertEquals(2, a.get(0).f().lines.length, "1 列目は a の 2 行");
        assertAt(a.get(1), 100, 0, 20);
        assertAt(all(root, "b").get(0), 100, 20, 20);
        assertAt(all(root, "c").get(0), 100, 40, 40);
    }

    @Test
    void aParagraphCountedWholeKeepsItsPlaceWhenTheBreakFallsAfterIt() {
        // 丸ごと収まる段落は 1 つの原子に数えても、行ごとに数えたときと同じ位置に置く（後ろの段落の行の間で区切る）
        LayoutFragment root = layout("<div style='columns:2;column-fill:auto;column-gap:0;width:200px;height:100px'>"
                + "<p id=a>1<br>2</p><p id=b>3<br>4<br>5<br>6<br>7</p></div>");
        assertEquals(1, all(root, "a").size());
        assertAt(all(root, "a").get(0), 0, 0, 40);
        List<Hit> b = all(root, "b");
        assertEquals(2, b.size());
        assertAt(b.get(0), 0, 40, 60);
        assertAt(b.get(1), 100, 0, 40);
    }

    @Test
    void aFixedHeightBoxEndsInTheNextColumnWithWhatIsLeftOfItsHeight() {
        // 高さ 150 の箱は 1 列目の 100 と 2 列目の 50（断片の高さの和が指定した高さ）。後ろの兄弟は 2 列目の 50 から
        LayoutFragment root = layout("<div id=m style='columns:2;column-fill:auto;column-gap:0;width:100px;height:100px'>"
                + "<div id=a style='height:150px'><div style='height:10px'></div></div><div id=s style='height:20px'></div></div>");
        List<Hit> a = all(root, "a");
        assertEquals(2, a.size());
        assertAt(a.get(0), 0, 0, 100);
        assertAt(a.get(1), 50, 0, 50);
        assertAt(all(root, "s").get(0), 50, 50, 20);
    }

    @Test
    void aMaxHeightBoxIsFragmentedLikeASpecifiedHeight() {
        // max-height で高さが決まる箱は、同じ高さを指定した箱と同じ断片になる（WPT css-break block-max-height-001）
        String body = "<div id=m style='columns:3;width:300px;height:70px'>x<div id=a style='%s'><div style='height:200px;width:50px;border:solid'>"
                + "</div></div>y</div>";
        List<Hit> max = all(layout(String.format(body, "max-height:160px")), "a");
        List<Hit> fixed = all(layout(String.format(body, "height:160px")), "a");
        assertEquals(fixed.size(), max.size());
        for (int i = 0; i < fixed.size(); i++) assertAt(max.get(i), fixed.get(i).x, fixed.get(i).y, fixed.get(i).h());
    }

    @Test
    void aColumnFlexItemGrowsWithTheContentPushedIntoItsNextColumn() {
        // 主軸の縦の flex の項目の高さは flex で決まる（height は効かない）: 送った中身の分だけ次の列の断片が伸びる（WPT
        // single-line-column-flex-fragmentation-050）
        LayoutFragment root = layout("<div id=m style='width:100px;height:100px;columns:2;column-gap:0'><div style='display:flex;flex-direction:column'>"
                + "<div id=i style='flex-basis:content;height:10px'><div style='contain:size;width:50px;height:50px'></div>"
                + "<div style='contain:size;width:50px;height:100px'></div></div></div></div>");
        List<Hit> i = all(root, "i");
        assertEquals(2, i.size());
        assertAt(i.get(0), 0, 0, 100);
        assertAt(i.get(1), 50, 0, 100);
    }

    // ==========================================
    // 区切りの位置
    // ==========================================

    @Test
    void aBoxThatOnlyWrapsASpannerLeavesNoEmptyColumnAfterIt() {
        // スパナーだけを包む箱は、スパナーの後ろで何も置かずに終わる。後ろの列の並びに空の列を足さない（線は中身のある列の間だけ。WPT
        // multicol-span-all-007）
        LayoutFragment root = layout("<div id=m style='columns:3;column-rule:6px solid;width:300px'><div>a</div><div><div id=s style='column-span:all'>"
                + "s</div></div><div id=b>b</div></div>");
        Hit m = all(root, "m").get(0);
        float[] rules = m.f.columnRules();
        assertTrue(rules == null || rules.length == 0, "どの並びも列 1 本");
        assertEquals(1, all(root, "b").size());
        assertEquals(60, m.h(), 0.01f);
    }

    @Test
    void aForcedBreakBeforeAnyItemOfAGridRowBreaksBeforeTheWholeRow() {
        // 2 行目の 2 つ目の項目の break-before: column は、1 つ目の項目の break-before: avoid に勝って行の前で区切る（WPT
        // grid-item-fragmentation-032）
        LayoutFragment root = layout("<div id=m style='width:100px;height:100px;columns:2;column-gap:0;column-fill:auto'>"
                + "<div style='display:grid;grid-template-columns:25px 25px;grid-template-rows:50px 100px'><div style='grid-column:1/span 2'></div>"
                + "<div id=b style='break-before:avoid'></div><div id=c style='break-before:column'></div></div></div>");
        List<Hit> b = all(root, "b"), c = all(root, "c");
        assertEquals(1, b.size());
        assertEquals(1, c.size());
        assertAt(b.get(0), 50, 0, 100);
        assertAt(c.get(0), 75, 0, 100);
    }

    @Test
    void aFlexLineThatDoesNotFitMovesWholeAndItsItemsAvoidedBreakBeforeAppliesToTheLine() {
        // 2 本目の flex の行（上端 50）は 1 列目の残り 50 に収まらない。行の項目の間では区切らず行ごと 2 列目へ送り、3 本目の行の項目の
        // break-before: avoid は行の前の区切りを避ける（CSS Flexbox 1 §10。WPT multi-line-row-flex-fragmentation-050）
        LayoutFragment root = layout("<div style='width:100px;height:100px;columns:2;column-fill:auto;column-gap:0'><div style='height:50px'></div>"
                + "<div style='display:flex;flex-wrap:wrap;height:200px'><div style='height:50px;width:25px'></div>"
                + "<div style='height:50px;width:25px;break-before:column'></div><div id=ma style='height:50px;width:25px'></div>"
                + "<div id=pi style='height:50px;width:25px'></div><div id=bl style='height:100px;width:25px;break-before:avoid'></div>"
                + "<div style='height:100px;width:25px'></div></div></div>");
        assertAt(all(root, "ma").get(0), 100, 0, 50);
        assertAt(all(root, "pi").get(0), 125, 0, 50);
        List<Hit> bl = all(root, "bl");
        assertEquals(2, bl.size(), "3 本目の行は 2 列目の下端で切れる");
        assertAt(bl.get(0), 100, 50, 50);
    }

    @Test
    void aFloatBesideTheStartOfABoxDoesNotMakeARowWithIt() {
        // float の後ろの break-inside: avoid の箱の前（class C の区切り）で区切る。float と同じ上端に並ぶ箱の中の原子を flex の行の項目と
        // 取り違えて区切りを前の箱の前まで戻さない（WPT class-c-breakpoint-after-float-000）
        LayoutFragment root = layout("<div style='columns:2;column-fill:auto;column-gap:0;width:100px;height:100px'><div style='height:50px'></div>"
                + "<div id=w><div style='float:left;width:100%;height:50px'></div><div id=av style='break-inside:avoid;clear:left'>"
                + "<div style='float:left;width:100%;height:10px'></div><div style='height:10px'></div><div style='height:90px'></div></div></div></div>");
        assertAt(all(root, "w").get(0), 0, 50, 50);
        List<Hit> av = all(root, "av");
        assertEquals(1, av.size());
        assertAt(av.get(0), 50, 0, 100);
    }

    @Test
    void anItemPulledAboveTheColumnByANegativeMarginStartsInTheFirstColumn() {
        // 負の余白で列の上端より上から始まる項目は前の列から続く箱ではない。列の先頭の強制の区切りは区切らない（WPT
        // single-line-row-flex-fragmentation-025）
        LayoutFragment root = layout("<div id=m style='width:100px;height:100px;columns:2;column-gap:0;column-fill:auto'><div style='display:flex'>"
                + "<div style='width:25px;height:200px'></div><div id=b style='width:25px;height:210px;margin-top:-10px;break-before:column'></div>"
                + "</div></div>");
        List<Hit> b = all(root, "b");
        assertEquals(25, b.get(0).x, 0.01f);
        assertEquals(-10, b.get(0).y, 0.01f);
        assertAt(b.get(1), 75, 0, 100);
    }

    // ==========================================
    // float の送り
    // ==========================================

    @Test
    void aFloatThatDoesNotFitIsPushedWholeAndNoLineOverlapsIt() {
        // 列の高さ 100。60 の位置の分けない float（高さ 60）は 1 列目に収まらない: 丸ごと 2 列目の先頭へ送り、横の行は float と重ならない。
        // LIMITATION(制約): 横の行は float と一緒に送る（float の無い幅で 1 列目に組み直さない。§3.4 BX-309 ⑨）
        LayoutFragment root = layout("<div id=m style='columns:2;column-fill:auto;column-gap:0;width:200px;height:100px'><p>a<br>b<br>c</p>"
                + "<div id=f style='float:left;width:30px;height:60px;overflow:hidden'></div><p id=q>d<br>e<br>f</p></div>");
        List<Hit> f = all(root, "f");
        assertEquals(1, f.size(), "分けない float は切らない");
        assertAt(f.get(0), 100, 0, 60);
        assertFalse(f.get(0).f.space.breakToken() != null && f.get(0).f.space.breakToken().isSlice());
        float fx = f.get(0).x, fy = f.get(0).y;
        for (Hit q : all(root, "q")) {
            for (LineFragment l : q.f.lines) {
                float lx = q.x + q.f.insetLeft + l.x(), ly = q.y + q.f.insetTop + l.y();
                boolean overlap = lx < fx + 30 - 0.01f && fx < lx + l.width() - 0.01f && ly < fy + 60 - 0.01f && fy < ly + l.height() - 0.01f;
                assertFalse(overlap, "行 " + lx + "," + ly + " が float と重なる");
            }
        }
    }

    // ==========================================
    // Extras の同時の合成
    // ==========================================

    @Test
    void aCutCellKeepsItsCollapsedBordersBesideTheBreakToken() {
        // border-collapse の表の列をまたぐセル: 切り出した断片の制約は、表が配った枠線（Extras.borders）と印（Extras.breakToken）を両方持つ
        LayoutFragment root = layout("<div id=m style='columns:2;column-fill:auto;column-gap:0;width:200px;height:60px'>"
                + "<table style='border-collapse:collapse'><tr><td id=c style='border:3px solid'>a<br>b<br>c<br>d<br>e</td></tr></table></div>");
        List<Hit> c = all(root, "c");
        assertTrue(c.size() >= 2, "セルは列をまたぐ");
        for (Hit h : c) {
            assertNotNull(h.f.space.usedBorders(), "枠線が消えない");
            assertNotNull(h.f.space.breakToken(), "印を持つ");
            assertEquals(c.get(0).f.space.usedBorders(), h.f.space.usedBorders());
        }
    }

    @Test
    void aCutSubgridKeepsItsTracksBesideTheBreakToken() {
        // 列をまたぐサブグリッド: 切り出した断片の制約は、親の軸（Extras.subgrid）と印を両方持つ
        StringBuilder items = new StringBuilder();
        for (int i = 0; i < 6; i++) items.append("<div>").append(i).append("</div>");
        LayoutFragment root = layout("<div id=m style='columns:2;column-fill:auto;column-gap:0;width:200px;height:100px'>"
                + "<div style='display:grid;grid-template-rows:repeat(6,30px)'><div id=sg style='display:grid;grid-row:1/7;grid-template-rows:subgrid'>"
                + items + "</div></div></div>");
        List<Hit> sg = all(root, "sg");
        assertTrue(sg.size() >= 2, "サブグリッドは列をまたぐ");
        for (Hit h : sg) {
            assertNotNull(h.f.space.subgrid(), "軸が消えない");
            assertNotNull(h.f.space.breakToken(), "印を持つ");
        }
    }

    @Test
    void theRowsOfANestedMulticolKeepTheFragmentainerBesideTheBreakToken() {
        // 外側の列をまたぐ入れ子の段組の行: 断片の制約は、外側の列から受けた器（Extras.fragmentainer）と印を両方持つ
        LayoutFragment root = layout("<div id=m style='columns:2;column-gap:0;width:400px;height:40px;column-fill:auto'>"
                + "<div id=n style='columns:2;column-gap:0'>" + "<div style='height:20px'></div>".repeat(8) + "</div></div>");
        List<Hit> n = all(root, "n");
        assertTrue(n.size() >= 2, "入れ子の段組は行に分かれる");
        for (Hit h : n) {
            assertNotNull(h.f.space.fragmentainer(), "器が消えない");
            assertNotNull(h.f.space.breakToken(), "印を持つ");
        }
        assertNull(all(root, "m").get(0).f.space.breakToken(), "外側の容器は切らない");
    }
}
