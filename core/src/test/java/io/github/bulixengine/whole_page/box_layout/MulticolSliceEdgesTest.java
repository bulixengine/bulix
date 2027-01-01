package io.github.bulixengine.whole_page.box_layout;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-309: 上下の枠線・パディングを持つ箱も段組の列で分ける。切り出した断片は、前の断片から続くなら上の辺、次の断片へ続くなら下の辺を持たない
 * （{@code box-decoration-break: slice}）。箱の上端と最初の行の間・最後の行と箱の下端の間では区切らない。
 */
class MulticolSliceEdgesTest {
    private static final String CSS = "<style>html,body{margin:0;background:#fff;font:16px/20px monospace} p{margin:0} .b{height:20px}</style>";
    private static final int RED = 0xFFFF0000, BLUE = 0xFF0000FF, WHITE = 0xFFFFFFFF;

    private static String blocks(int n) {
        return "<div class=b></div>".repeat(n);
    }

    @Test
    void borderedParagraphIsSplitAndTheCutEdgesAreDropped() {
        // 枠線 2 + パディング 3 + 6 行（120）+ パディング 3 + 枠線 2 = 130。列は 65 ずつ（3 行ずつ）
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;width:200px'>"
                + "<p id=p style='border:2px solid #000;padding:3px'>a1<br>a2<br>a3<br>a4<br>a5<br>a6</p></div>", 400, 300);
        List<TestBoxes.Box> parts = TestBoxes.findAll(root, "p");
        assertEquals(2, parts.size());
        TestBoxes.Box first = parts.get(0), second = parts.get(1);
        assertTrue(first.columnSlice() && second.columnSlice());
        assertEquals(0, first.x(), 0.01f);
        assertEquals(100, second.x(), 0.01f);
        assertEquals(first.y(), second.y(), 0.01f, "2 列目は 1 列目と同じ高さから");
        assertEquals(65, first.h(), 0.01f);
        assertEquals(65, second.h(), 0.01f);
        // 先頭の断片は上の辺だけ、続きの断片は下の辺だけ持つ（左右は両方）
        assertEquals(2, first.bT(), 0.01f);
        assertEquals(3, first.pT(), 0.01f);
        assertEquals(0, first.bB(), 0.01f);
        assertEquals(0, first.pB(), 0.01f);
        assertEquals(0, second.bT(), 0.01f);
        assertEquals(0, second.pT(), 0.01f);
        assertEquals(2, second.bB(), 0.01f);
        assertEquals(3, second.pB(), 0.01f);
        assertEquals(2, first.bL(), 0.01f);
        assertEquals(2, second.bR(), 0.01f);
        assertEquals(65, TestBoxes.find(root, "m").h(), 0.01f);
    }

    @Test
    void borderedBlockWithBlockChildrenIsSplitBetweenTheChildren() {
        // 枠線 2 + パディング 3 の箱に 20px の子が 4 つ: 高さ 90。列は 45 ずつ（子 2 つずつ）
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;width:200px'>"
                + "<div id=d style='border:2px solid #000;padding:3px'><div id=c1 class=b></div><div id=c2 class=b></div>"
                + "<div id=c3 class=b></div><div id=c4 class=b></div></div></div>", 400, 300);
        List<TestBoxes.Box> parts = TestBoxes.findAll(root, "d");
        assertEquals(2, parts.size());
        assertEquals(45, parts.get(0).h(), 0.01f);
        assertEquals(45, parts.get(1).h(), 0.01f);
        TestBoxes.Box c1 = TestBoxes.find(root, "c1"), c2 = TestBoxes.find(root, "c2"), c3 = TestBoxes.find(root, "c3"), c4 = TestBoxes.find(root, "c4");
        float top = parts.get(0).y();
        assertEquals(top + 5, c1.y(), 0.01f, "先頭の断片の子は上の枠線・パディングの下");
        assertEquals(top + 25, c2.y(), 0.01f);
        assertEquals(top, c3.y(), 0.01f, "続きの断片の子は列の上端から（上の辺が無い）");
        assertEquals(top + 20, c4.y(), 0.01f);
        assertEquals(100 + 5, c3.x(), 0.01f, "左の枠線とパディングは続きの断片も持つ");
        assertEquals(5, c1.x(), 0.01f);
    }

    @Test
    void aBreakIsNeverTakenBetweenTheBoxTopAndItsFirstLine() {
        // 列の高さ 30。前の箱 20 の下の余り 10 には、上の枠線 5 + パディング 5 + 行 20 の箱の先頭が入らない: 箱ごと次の列へ
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;column-fill:auto;height:30px;width:200px'>"
                + "<div id=a class=b></div><p id=d style='border-top:5px solid #000;padding-top:5px'>x</p></div>", 400, 300);
        TestBoxes.Box a = TestBoxes.find(root, "a"), d = TestBoxes.find(root, "d");
        assertEquals(0, a.x(), 0.01f);
        assertEquals(100, d.x(), 0.01f);
        assertEquals(a.y(), d.y(), 0.01f, "箱の上端が 2 列目の先頭");
        assertFalse(d.columnSlice(), "分けずに丸ごと次の列へ移る");
        assertEquals(5, d.bT(), 0.01f);
        assertEquals(30, d.h(), 0.01f);
    }

    @Test
    void theBottomEdgeStaysWithTheLastLine() {
        // 列の高さ 40。行 20 + 行 20 + 下のパディング 10 の箱: 2 行目が入っても下のパディングが入らなければ、2 行目も次の列へ
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;column-fill:auto;height:40px;width:200px'>"
                + "<p id=p style='padding-bottom:10px;orphans:1;widows:1'>l1<br>l2</p></div>", 400, 300);
        List<TestBoxes.Box> parts = TestBoxes.findAll(root, "p");
        assertEquals(2, parts.size());
        assertEquals(40, parts.get(0).h(), 0.01f, "1 行目だけ。次の列へ続く断片は列の下端まで伸びる（CSS Fragmentation 3 §4.4）");
        assertEquals(0, parts.get(0).pB(), 0.01f);
        assertEquals(30, parts.get(1).h(), 0.01f, "2 行目と下のパディング");
        assertEquals(10, parts.get(1).pB(), 0.01f);
    }

    @Test
    void nestedBorderedBoxesAreSplitTogether() {
        // 外 (枠線 2 + パディング 2) の中に 内 (枠線 1 + パディング 1) の中に 20px の子が 4 つ: 高さ 80 + 6 + 6 = 92。列は 46 ずつ
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;width:200px'>"
                + "<div id=o style='border:2px solid #000;padding:2px'><div id=i style='border:1px solid #000;padding:1px'>" + blocks(4)
                + "</div></div></div>", 400, 300);
        List<TestBoxes.Box> outer = TestBoxes.findAll(root, "o"), inner = TestBoxes.findAll(root, "i");
        assertEquals(2, outer.size());
        assertEquals(2, inner.size());
        assertEquals(46, outer.get(0).h(), 0.01f);
        assertEquals(46, outer.get(1).h(), 0.01f);
        assertEquals(2, outer.get(0).bT(), 0.01f);
        assertEquals(0, outer.get(0).bB(), 0.01f);
        assertEquals(0, outer.get(1).bT(), 0.01f);
        assertEquals(2, outer.get(1).bB(), 0.01f);
        assertEquals(1, inner.get(0).bT(), 0.01f);
        assertEquals(0, inner.get(0).bB(), 0.01f);
        assertEquals(0, inner.get(1).bT(), 0.01f);
        assertEquals(1, inner.get(1).bB(), 0.01f);
        assertEquals(100, inner.get(1).x() - 2 - 2, 0.01f, "続きの内側の断片は 2 列目に（外の左の枠線とパディング分だけ内側）");
    }

    @Test
    void anUnsplitBoxKeepsAllEdges() {
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;width:200px'>"
                + "<div id=d style='border:2px solid #000;padding:3px'><div style='height:20px;break-inside:avoid'></div></div></div>", 400, 300);
        TestBoxes.Box d = TestBoxes.find(root, "d");
        assertFalse(d.columnSlice());
        assertEquals(2, d.bT(), 0.01f);
        assertEquals(2, d.bB(), 0.01f);
        assertEquals(3, d.pB(), 0.01f);
        assertEquals(30, d.h(), 0.01f);
    }

    @Test
    void cutBordersAreNotPainted() {
        // 4 子（80）+ 枠線 4 + 4 = 88。列は 44 ずつ: 1 列目は下の辺、2 列目は上の辺を描かない
        String html = CSS + "<div style='columns:2;column-gap:0;width:200px'><div style='border:4px solid rgb(255,0,0)'>" + blocks(4) + "</div></div>";
        int[] px = render(html, 200, 60);
        assertEquals(RED, px[1 * 200 + 50], "1 列目の上の辺");
        assertEquals(RED, px[20 * 200 + 1], "1 列目の左の辺");
        assertEquals(WHITE, px[43 * 200 + 50], "1 列目の下は切り口（辺を描かない）");
        assertEquals(WHITE, px[1 * 200 + 150], "2 列目の上は切り口（辺を描かない）");
        assertEquals(RED, px[41 * 200 + 150], "2 列目の下の辺");
        assertEquals(RED, px[20 * 200 + 198], "2 列目の右の辺");
    }

    @Test
    void cutCornersAreSquare() {
        // パディング 5 + 子 4 つ（80）= 90。列は 45 ずつ。角丸 10px の背景: 切り口に接する角は直角、それ以外は丸い
        String html = CSS + "<div style='columns:2;column-gap:0;width:200px'><div style='padding:5px;background:rgb(0,0,255);border-radius:10px'>"
                + blocks(4) + "</div></div>";
        int[] px = render(html, 200, 60);
        assertNotEquals(BLUE, px[0], "1 列目の上の角は丸い");
        assertEquals(BLUE, px[44 * 200 + 0], "1 列目の下の角は直角（切り口）");
        assertEquals(BLUE, px[44 * 200 + 99], "1 列目の下の右の角も直角");
        assertEquals(BLUE, px[100], "2 列目の上の左の角は直角（切り口）");
        assertNotEquals(BLUE, px[44 * 200 + 100], "2 列目の下の角は丸い");
    }

    @Test
    void aForcedBreakBeforeTheFirstChildPropagatesAboveTheParentsBorder() {
        // 最初の子の break-before: column は親の前の区切りになる: 親は上の枠線ごと 2 列目の先頭へ（枠線だけを 1 列目に残さない）
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;column-fill:auto;height:100px;width:200px'>"
                + "<div id=a class=b></div><div id=d style='border-top:5px solid #000'><div id=c class=b style='break-before:column'></div></div></div>",
                400, 300);
        TestBoxes.Box a = TestBoxes.find(root, "a"), d = TestBoxes.find(root, "d"), c = TestBoxes.find(root, "c");
        assertEquals(0, a.x(), 0.01f);
        assertEquals(100, d.x(), 0.01f);
        assertEquals(a.y(), d.y(), 0.01f);
        assertEquals(d.y() + 5, c.y(), 0.01f);
        assertFalse(d.columnSlice());
    }

    @Test
    void layoutContainmentKeepsAForcedBreakFromEscaping() {
        // contain: layout の箱の最初の子の break-before は箱の外へ伝わらず、区切りにならない（CSS Containment 2）
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;column-fill:auto;height:100px;width:200px'>"
                + "<div id=a class=b></div><div id=d style='border-top:5px solid #000;contain:layout'><div id=c class=b style='break-before:column'></div></div></div>",
                400, 300);
        assertEquals(0, TestBoxes.find(root, "d").x(), 0.01f);
        assertEquals(0, TestBoxes.find(root, "c").x(), 0.01f);
    }

    @Test
    void aForcedBreakBetweenChildrenStillSplitsTheParent() {
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;column-fill:auto;height:100px;width:200px'>"
                + "<div id=d style='border:2px solid #000'><div id=c1 class=b></div><div id=c2 class=b style='break-before:column'></div></div></div>",
                400, 300);
        List<TestBoxes.Box> parts = TestBoxes.findAll(root, "d");
        assertEquals(2, parts.size());
        assertEquals(100, parts.get(0).h(), 0.01f, "強制の区切りで次の列へ続く高さ auto の箱も列の下端まで伸びる（CSS Fragmentation 3 §4.4）");
        assertEquals(0, parts.get(0).bB(), 0.01f);
        assertEquals(22, parts.get(1).h(), 0.01f);
        assertEquals(0, parts.get(1).bT(), 0.01f);
        assertEquals(100 + 2, TestBoxes.find(root, "c2").x(), 0.01f);
    }

    // ==========================================
    // 縦書きの段組（BX-309 ⑨）: 列はインラインの向き（物理の下）へ並び、切り口はブロックの向きの辺（vertical-rl は右が始め）
    // ==========================================

    @Test
    void verticalRlColumnsStackDownwardAndTheCutEdgesAreTheLeftAndRight() {
        // 縦書き（右から左）の段組: ブロックの寸法（物理の幅）100・インラインの寸法（物理の高さ）200 の 2 列。枠線 2 の箱のブロックの寸法 150
        // （物理の幅）は列の 100 で切れ、2 列目（物理の下）へ続く。先頭の断片はブロックの始め（物理の右）の辺だけ、続きの断片は終わり（物理の左）の辺だけ持つ
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='writing-mode:vertical-rl;columns:2;column-gap:0;column-fill:auto;"
                + "width:100px;height:200px'><div id=d style='border:2px solid #000;width:150px'></div></div>", 400, 300);
        List<TestBoxes.Box> parts = TestBoxes.findAll(root, "d");
        assertEquals(2, parts.size());
        TestBoxes.Box first = parts.get(0), second = parts.get(1);
        assertTrue(first.columnSlice() && second.columnSlice());
        assertEquals(0, first.x(), 0.01f, "1 列目の断片は段組の容器のブロックの始め（物理の右端）から幅 100 を占める");
        assertEquals(100, first.w(), 0.01f);
        assertEquals(0, first.y(), 0.01f);
        assertEquals(100, second.y(), 0.01f, "2 列目はインラインの向き（物理の下）");
        assertEquals(54, second.w(), 0.01f, "残りのブロックの寸法 150 + 4 − 100");
        assertEquals(100 - 54, second.x(), 0.01f, "続きの断片も列のブロックの始め（物理の右端）から");
        assertEquals(2, first.bR(), 0.01f);
        assertEquals(0, first.bL(), 0.01f);
        assertEquals(2, first.bT(), 0.01f);
        assertEquals(2, first.bB(), 0.01f);
        assertEquals(0, second.bR(), 0.01f);
        assertEquals(2, second.bL(), 0.01f);
    }

    @Test
    void verticalLrCutEdgesAreMirrored() {
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='writing-mode:vertical-lr;columns:2;column-gap:0;column-fill:auto;"
                + "width:100px;height:200px'><div id=d style='border:2px solid #000;width:150px'></div></div>", 400, 300);
        List<TestBoxes.Box> parts = TestBoxes.findAll(root, "d");
        assertEquals(2, parts.size());
        TestBoxes.Box first = parts.get(0), second = parts.get(1);
        assertEquals(0, first.x(), 0.01f);
        assertEquals(0, second.x(), 0.01f, "vertical-lr のブロックの始めは物理の左");
        assertEquals(100, second.y(), 0.01f);
        assertEquals(2, first.bL(), 0.01f);
        assertEquals(0, first.bR(), 0.01f);
        assertEquals(0, second.bL(), 0.01f);
        assertEquals(2, second.bR(), 0.01f);
    }

    @Test
    void verticalCutEdgesArePaintedOnlyWhereTheBoxIsNotCut() {
        // 縦書き（右から左）の段組の箱の枠線（青）: 1 列目の断片の左の辺（切り口）と、2 列目の断片の右の辺（切り口）に枠線は描かない。
        // 2 列目の断片は列の右端から残りの 58 を占める
        int[] px = render(CSS + "<div style='writing-mode:vertical-rl;columns:2;column-gap:0;column-fill:auto;width:100px;height:200px'>"
                + "<div style='border:4px solid #00f;width:150px;background:#f00'></div></div>", 200, 240);
        assertEquals(BLUE, px[50 * 200 + 98], "1 列目の右の辺（ブロックの始め）は枠線");
        assertEquals(RED, px[50 * 200 + 1], "1 列目の左の辺は切り口（枠線なし）");
        assertEquals(BLUE, px[150 * 200 + 43], "2 列目の左の辺（ブロックの終わり。残りのブロックの寸法 158 − 100 = 58 の左端）は枠線");
        assertEquals(RED, px[150 * 200 + 98], "2 列目の右の辺は切り口（枠線なし）");
        assertEquals(WHITE, px[150 * 200 + 20], "2 列目は残りのブロックの寸法だけ");
    }

    private static int[] render(String html, int w, int h) {
        StandaloneHost view = new StandaloneHost(html, w, h, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(w, h, 1f)) {
            view.frame(1000, cpu, true);
            return java.util.Arrays.copyOf(cpu.pixmap().pixels(), w * h);
        } finally {
            view.close();
        }
    }
}
