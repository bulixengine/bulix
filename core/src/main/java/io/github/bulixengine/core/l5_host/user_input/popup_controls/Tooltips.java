package io.github.bulixengine.core.l5_host.user_input.popup_controls;

import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps;
import org.jetbrains.annotations.Nullable;

/**
 * {@code title} のツールチップ（HTML §3.2.6.1 の助言の情報。BX-361D）。ポインターの下の要素から最も近い {@code title} を持つ要素（空の
 * {@code title} はそこで止めて出さない）を選び、同じ要素の上に {@link #DELAY_MS} 留まると出し、ほかの要素へ移る・押す・キー・スクロール・
 * 窓の外へ出ると消す（消した後は別の要素へ移るまで出さない。Chrome と同じ）。遅延はビューのタイマー（注入した時計）で数える。出ている間は
 * 重ね描き（{@link #overlay}）でポインターの下に描き、文字と位置を入力の口（{@code ViewInput#tooltip}）へ公開する。1 つのビューの論理の
 * スレッドだけが触る。
 */
public final class Tooltips {
    /** 出すまでの留まる時間（ms）。 */
    static final long DELAY_MS = 500;
    private static final float FONT_PX = 12f;
    private static final int LINE_PX = 16;
    private static final int PAD = 4;
    private static final int OFFSET_Y = 20;

    private final EngineView view;
    private final Runnable redraw;
    /** 今の候補（最も近い title の要素）と、それに予約したタイマー（無ければ 0）。 */
    private @Nullable HtmlNode candidate;
    private int timer;
    /** 出ている文字（出ていなければ null）と位置（ビューポートの CSS px）。 */
    private @Nullable String shown;
    private double x, y, pointerX, pointerY;
    /** 消した後、別の要素へ移るまで出さない。 */
    private boolean dismissed;

    public Tooltips(EngineView view, Runnable redraw) {
        this.view = view;
        this.redraw = redraw;
    }

    /** ポインターが {@code (px, py)} に動き、下の要素が {@code hovered} になった。 */
    public void pointerAt(@Nullable HtmlNode hovered, double px, double py) {
        pointerX = px;
        pointerY = py;
        HtmlNode next = titled(hovered);
        if (next == candidate) return;
        hide();
        dismissed = false;
        candidate = next;
        if (next != null) timer = view.timers().setTimeout(this::show, DELAY_MS);
    }

    /** 押下・キー・スクロール・窓の外へ出たので消す（同じ要素の上では出し直さない）。 */
    public void dismiss() {
        hide();
        dismissed = true;
    }

    /** 窓の外へ出た（候補も捨てる）。 */
    public void leave() {
        dismiss();
        candidate = null;
    }

    /** 部分木 {@code subtree} が文書から外れた: 中の要素のツールチップは消す。 */
    public void removed(HtmlNode subtree) {
        if (!subtree.contains(candidate)) return;
        hide();
        candidate = null;
    }

    private void hide() {
        if (timer != 0) view.timers().clearTimeout(timer);
        timer = 0;
        if (shown != null) {
            shown = null;
            redraw.run();
        }
    }

    private void show() {
        timer = 0;
        HtmlNode c = candidate;
        if (dismissed || c == null) return;
        String text = c.getAttribute("title");
        if (text == null || text.isEmpty()) return;
        shown = text.replace("\r\n", "\n").replace('\r', '\n');
        x = pointerX;
        y = pointerY + OFFSET_Y;
        redraw.run();
    }

    /** 出ている文字（出ていなければ null）。 */
    @Nullable
    public String text() {
        return shown;
    }

    public double x() { return x; }

    public double y() { return y; }

    /** 最も近い {@code title} を持つ要素（空の {@code title} はそこで止める。無ければ null）。 */
    @Nullable
    static HtmlNode titled(@Nullable HtmlNode from) {
        for (HtmlNode n = from; n != null; n = n.parent()) {
            if (n.nodeType != NodeType.ELEMENT) continue;
            String t = n.getAttribute("title");
            if (t != null) return t.isEmpty() ? null : n;
        }
        return null;
    }

    /** 出ていればポインターの下に箱と文字を足す（ビューポート {@code viewW}×{@code viewH} の中に収める）。 */
    public void overlay(OverlayOps out, int viewW, int viewH) {
        String text = shown;
        if (text == null) return;
        String[] lines = text.split("\n", -1);
        int widest = 0;
        for (String line : lines) widest = Math.max(widest, line.codePointCount(0, line.length()));
        int w = Math.min(Math.max(viewW - 2, 40), (int) Math.ceil(widest * FONT_PX * 0.6f) + PAD * 2 + 2);
        int h = lines.length * LINE_PX + PAD * 2;
        int left = (int) Math.max(0, Math.min(x, viewW - w));
        int top = (int) (y + h > viewH ? Math.max(0, pointerY - h - 4) : y);
        out.rect("__tooltip_border", left, top, w, h, 0xFF767676);
        out.rect("__tooltip_bg", left + 1, top + 1, w - 2, h - 2, 0xFFFFFFFF);
        for (int i = 0; i < lines.length; i++) {
            out.text("__tooltip_t" + i, left + PAD + 1, top + PAD + i * LINE_PX, w - PAD * 2 - 2, LINE_PX, lines[i], 0xFF000000, FONT_PX);
        }
    }
}
