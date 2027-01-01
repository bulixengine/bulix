package io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.EditLines.Row;
import io.github.bulixengine.core.l5_host.user_input.text_editing.caret_lines.EditLines.Spot;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditBlock;
import io.github.bulixengine.core.l5_host.live_view.PanelSpace;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLines;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 編集の根の選択・変換中の文字・キャレットの重ね描き（BX-381）。描いた行（{@link EditLines}）のうち画面に見えているものだけを訪ねるので、費用は見える
 * 量で決まる。スクロールの窓で切れた分は塗らない。
 */
public final class EditOverlay implements SceneLines.Visitor {
    private static final int SELECTION = 0x663B82F6, COMPOSED = 0x333B82F6, UNDERLINE = 0xFF3B82F6;

    private final EditLines lines;
    /** 平文の塗る範囲。 */
    private final int from, to;
    /** 行の高さで塗るか（選択）、文字の高さで塗るか（変換中の文字）。 */
    private final boolean tall;
    /** 画面の外を飛ばせるか（3D の板の絵の座標は、画面の座標ではない）。 */
    private final boolean onScreen;
    /** 画面の外・切り抜かれた所の行も、切らずに集めるか（{@link RangeRects}）。 */
    private final boolean everywhere;
    private final List<float[]> found = new ArrayList<>();

    private EditOverlay(EditLines lines, int from, int to, boolean tall, boolean everywhere) {
        this.lines = lines;
        this.from = from;
        this.to = to;
        this.tall = tall;
        this.everywhere = everywhere;
        onScreen = !everywhere && PanelSpace.panelOf(lines.text.host()) == null;
    }

    /** 選択 {@code [from, to)}・変換中の文字 {@code [composed, composedEnd)}・キャレット（null なら描かない）を {@code out} へ足す。 */
    public static void paint(OverlayOps out, EditLines lines, int from, int to, int composed, int composedEnd, @Nullable Spot caret) {
        String key = lines.text.host().key();
        int i = 0;
        for (float[] r : rects(lines, from, to, true)) rect(out, key + "_sel" + i++, r[0], r[1], r[2], r[3], SELECTION);
        i = 0;
        for (float[] r : rects(lines, composed, composedEnd, false)) {
            rect(out, key + "_ime_bg" + i, r[0], r[1], r[2], r[3], COMPOSED);
            rect(out, key + "_ime_ul" + i++, r[0], r[1] + r[3] - 1, r[2], 2, UNDERLINE);
        }
        float[] c = caret == null ? null : lines.caret(caret);
        Row row = c == null ? null : lines.rowAt(lines.text.place(caret.at()), caret.upstream());
        if (row != null) c = row.block().visible(c);
        if (c == null) return;
        int color = lines.text.root.box.style.inheritedPaint.color;
        rect(out, key + "_caret", c[0], c[1], c[2], c[3], color >>> 24 == 0 ? 0xFF000000 : color | 0xFF000000);
    }

    private static List<float[]> rects(EditLines lines, int from, int to, boolean tall) {
        return rects(lines, from, to, tall, false);
    }

    static List<float[]> rects(EditLines lines, int from, int to, boolean tall, boolean everywhere) {
        SceneLocation root = from < to ? lines.view.locate(lines.text.host()) : null;
        if (root == null) return List.of();
        EditOverlay o = new EditOverlay(lines, from, to, tall, everywhere);
        SceneLines.visit(root, lines.view.propertyTrees(), o);
        return o.found;
    }

    private static void rect(OverlayOps out, String id, float x, float y, float w, float h, int argb) {
        int left = Math.round(x), top = Math.round(y);
        out.rect(id, left, top, Math.max(1, Math.round(x + w) - left), Math.max(1, Math.round(y + h) - top), argb);
    }

    // ---- 行を訪ねる ----

    @Override
    public boolean near(float x0, float y0, float x1, float y1) {
        return !onScreen || x1 > 0 && y1 > 0 && x0 < lines.view.rootW() && y0 < lines.view.rootH();
    }

    @Override
    public boolean enter(SceneLocation at) {
        BoxNode b = at.layer().source().box;
        if (b == null || at.anonymous()) return true;
        if (EditLines.generated(b)) return false;
        if (b.node == lines.text.host() || !EditBlock.isAtom(b)) return true;
        if (tall && EditBlock.isBlock(b) && holds(lines.text.objectAround(new DomPoint(b.node, 0)))) { // 行に載らない物。行に載る物は行の側で塗る
            add(SceneLines.common(new float[] {at.x(), at.y(), at.w(), at.h()}, new float[] {at.portX(), at.portY(), at.portW(), at.portH()}));
        }
        return false;
    }

    @Override
    public void block(SceneLines.Block b) {
        for (int i = 0; i < b.lines.length; i++) {
            Row r = new Row(b, i);
            float[] line = r.rect();
            if (near(line[0], line[1], line[0] + line[2], line[1] + line[3])) for (float[] s : lines.rects(r, from, to, tall)) add(everywhere ? s : b.visible(s));
        }
    }

    private boolean holds(int at) {
        return from <= at && at < to;
    }

    private void add(float @Nullable [] r) {
        if (r != null) found.add(r);
    }
}
