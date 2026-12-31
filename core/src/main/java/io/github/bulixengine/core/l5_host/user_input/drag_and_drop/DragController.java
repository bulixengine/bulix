package io.github.bulixengine.core.l5_host.user_input.drag_and_drop;

import io.github.bulixengine.core.l5_host.user_input.drag_and_drop.DragImageRenderer.DragVisual;
import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.InputDevice;
import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.InputFocus;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.TargetEditor.Taken;
import io.github.bulixengine.core.l5_host.user_input.text_editing.TextEditController;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l5_host.live_view.pointer_state.InputSessionState;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ControlKind;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.event_objects.DragDataStore;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.OverlayOps;
import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.platform.window.KeyCodes;
import io.github.bulixengine.web.HTMLElement;
import org.jetbrains.annotations.Nullable;

/**
 * ポインタで引き始めるドラッグ＆ドロップ（HTML §6.11.5。BX-361F）: 押した所の引ける物を覚え、しきい値だけ動いたら {@link DragOperation} を 1 つ始め、動き・
 * 時計・キー・解放で進める。引いている間のキー・文字・変換は頁へ渡さない（同 §6.11.5。{@code InputRouter} が聞く）。
 *
 * <p>状態はすべて 1 ビューのインスタンスに閉じる。静止時の {@code drag} イベント（350 ms 周期）は
 * ビューのタイマー（注入した時計 {@code EngineView#timers()}）を使い、ドラッグ終了・文書切替時に必ず解除する。</p>
 */
public final class DragController {

    static final double DRAG_THRESHOLD_PX = 4.0;
    static final long DRAG_TIMER_MS = 350L;

    /**
     * 押した所から引ける物: 要素 {@code source} か、{@code selection} なら編集の対象 {@code source} の選択（文字は引き始める時に読む）。引かずに離せば、
     * {@code caretIn}（無ければ null）にキャレットを置く。
     */
    private record Candidate(HtmlNode source, boolean selection, @Nullable HtmlNode pressed, double x, double y, @Nullable HtmlNode caretIn) {
        /** 部分木 {@code gone} が文書から外れた後の、引ける物（引く要素が外れたなら null）。 */
        @Nullable
        Candidate without(HtmlNode gone) {
            if (gone.contains(source)) return null;
            boolean press = gone.contains(pressed), caret = gone.contains(caretIn);
            return press || caret ? new Candidate(source, selection, press ? null : pressed, x, y, caret ? null : caretIn) : this;
        }
    }

    private final EngineView view;
    private final TextEditController edit;
    private final DragTextEdit text;
    private final DragImageRenderer imageRenderer;
    private final InputDevice device;
    private final Runnable redraw;
    private final ExternalDragBridge ext;

    @Nullable
    private Candidate candidate;
    /** 進行中のドラッグ（ビューの中で引き始めたもの。無ければ null）と、その像。 */
    @Nullable
    private DragOperation drag;
    @Nullable
    private DragVisual visual;
    /** 窓の外へ出て、続きを OS に渡したか。 */
    private boolean osDragHandoff;
    private int dragTimerId;

    public DragController(EngineView view, InputDevice device, TextEditController edit, InputFocus focus, Runnable redraw) {
        this.view = view;
        this.edit = edit;
        this.text = new DragTextEdit(view, edit, focus);
        this.imageRenderer = new DragImageRenderer(view);
        this.device = device;
        this.redraw = redraw;
        this.ext = new ExternalDragBridge(view, device, text, redraw);
    }

    public boolean isActive() {
        return drag != null;
    }

    public DragSnapshot snapshot() {
        DragSnapshot external = ext.snapshotIfActive();
        return external != null ? external : drag != null ? drag.snapshot() : DragSnapshot.NONE;
    }

    // ------------------------------------------------------------------
    // 外から来た・外へ渡したドラッグ
    // ------------------------------------------------------------------

    public DropEffect dropOutcome() { return ext.dropOutcome(); }
    @Nullable public DragData takeOutgoingDrag() { return ext.takeOutgoingDrag(); }
    public void rejectOutgoingDrag() { osDragHandoff = false; }

    public DropEffect onExternalEnter(double x, double y, int mods, DragData data) {
        view.inputState().pointer.modifiers(mods);
        return ext.onEnter(x, y, data);
    }

    public DropEffect onExternalOver(double x, double y, int mods, DragData data) {
        view.inputState().pointer.modifiers(mods);
        return ext.onOver(x, y, data);
    }

    public void onExternalLeave() { ext.onLeave(); }

    public DropEffect onExternalDrop(double x, double y, int mods, DragData data) {
        view.inputState().pointer.modifiers(mods);
        return ext.onDrop(x, y, data);
    }

    public void completeExternalDrag(@Nullable DropEffect effect) {
        if (drag != null) end(drag, (effect != null ? effect : DropEffect.NONE).domName());
    }

    // ------------------------------------------------------------------
    // 入力
    // ------------------------------------------------------------------

    /** 左ボタンの押下。引けば選択ごと動くので、キャレットを置くのを離すまで待つか。 */
    public boolean onLeftPress(@Nullable HtmlNode pressed, @Nullable HtmlNode focusable, double x, double y) {
        candidate = null;
        if (pressed == null) return false;

        // 1. 空でない選択の上（編集欄・contenteditable）
        HtmlNode owner = text.selectedAt(pressed, x, y);
        if (owner != null) {
            HtmlNode caretIn = TextEditController.isEditableTarget(focusable) ? focusable : null;
            candidate = new Candidate(owner, true, pressed, x, y, caretIn);
            return caretIn != null;
        }

        // 2. レンジスライダーはドラッグ＆ドロップではなくスライダー操作。未選択の編集欄の中では、自身が明示的に draggable="true" でない限り選択のドラッグ
        if (pressed.definition().control() == ControlKind.RANGE
                || TextEditController.isEditableTarget(pressed) && !"true".equalsIgnoreCase(pressed.getAttribute("draggable"))) return false;

        // 3. 祖先へ辿って draggable が真の最初の要素（HTML §6.11.5）
        for (HtmlNode cur = pressed; cur != null; cur = cur.parent()) {
            if (cur instanceof HTMLElement el && el.isDraggable()) {
                candidate = new Candidate(cur, false, pressed, x, y, null);
                break;
            }
        }
        return false;
    }

    /** ポインタが動いた。ドラッグに使ったか。 */
    public boolean onMove(double x, double y) {
        if (drag != null) {
            if (osDragHandoff) return true;
            if (device.canDragOut() && (x < 0 || y < 0 || x >= view.rootW() || y >= view.rootH())) handoffToOs(drag);
            else step(drag, x, y);
            return true;
        }
        Candidate c = candidate;
        if (c == null || c.selection() && c.source().definition().secret()) return false; // 伏せた値は引けない（離せば、そこにキャレットを置く）
        return Math.hypot(x - c.x(), y - c.y()) >= DRAG_THRESHOLD_PX && start(c, x, y);
    }

    /** 左ボタンの解放。ドラッグを終えたか。 */
    public boolean onLeftRelease(double x, double y) {
        if (drag != null) {
            DragOperation op = drag;
            end(op, op.drop(x, y));
            return true;
        }
        Candidate c = candidate;
        candidate = null;
        if (c != null && c.caretIn() != null) {
            edit.press(c.caretIn(), x, y);
            edit.release();
        }
        return false;
    }

    /** 引いている間のキー: 頁には渡さない。{@code Escape} の押下はやめ、ほかは（修飾キーなら効果が替わるので）すぐ {@code dragover} を送る。使ったか。 */
    public boolean onKey(int key, boolean down) {
        if (drag == null) return false;
        if (down && key == KeyCodes.ESCAPE) cancel();
        else if (!osDragHandoff) stepInPlace();
        return true;
    }

    public void onMouseLeave() {
        DragOperation op = drag;
        if (op == null) return;
        op.leave();
        redraw.run();
        if (drag == op && !osDragHandoff && device.canDragOut()) handoffToOs(op);
    }

    /**
     * 部分木 {@code subtree} が文書から外れた: 押しただけの物は忘れる。引いている途中の要素は放さない（{@code dragover} で引いている要素を並べ替える頁が
     * ある。{@code dragend} を送るかは、終わったときに元の文書にいるかで決まる。{@link DragOperation}）。
     */
    public void removed(HtmlNode subtree) {
        if (candidate != null) candidate = candidate.without(subtree);
    }

    /** 進行中のドラッグをやめ、押した所の引ける物も忘れる。 */
    public void cancel() {
        candidate = null;
        DragOperation op = drag;
        if (op == null) return;
        op.leave();
        end(op, "none");
    }

    public void overlay(OverlayOps out) {
        if (drag != null && visual != null) visual.overlay(out, drag.x(), drag.y());
    }

    // ------------------------------------------------------------------
    // 開始・進行・終了（HTML §6.11.5）
    // ------------------------------------------------------------------

    private boolean start(Candidate c, double x, double y) {
        candidate = null;
        HtmlNode source = c.source();
        Taken picked = c.selection() ? text.pick(source) : null;
        if (!source.isConnected() || c.selection() && picked == null) return false;

        DragDataStore data = new DragDataStore(DragDataStore.Mode.READ_WRITE);
        putDefaultData(data, source, picked);
        DragOperation op = new DragOperation(view, text, data, source, picked);
        if (!op.start(c.x(), c.y())) return false;

        // 開始が確定した: 押下を pointercancel で打ち切り、:active とテキスト選択ドラッグを解除
        drag = op;
        view.edits().press(null);
        edit.release();
        InputSessionState input = view.inputState();
        input.events.send(c.pressed(), CoreEvent.pointer("pointercancel", x, y, 0, input.pointer.current(), null));

        // ドラッグ像は開始時に 1 回だけ生成（毎フレームは OverlayOps の 1 項目）
        visual = imageRenderer.capture(data.dragImageElement(), data.dragImageX(), data.dragImageY(),
                source, picked != null ? picked.text() : null, c.x(), c.y());
        step(op, x, y);
        return true;
    }

    /** 点 {@code (x, y)} へ進める。受け手が終わらせていれば（{@code drag} が替わる）、そこで止まる。 */
    private void step(DragOperation op, double x, double y) {
        if (drag != op) return;
        redraw.run();
        if (!op.drag(x, y) && drag == op) cancel();
        if (drag != op) return;
        op.over(x, y);
        if (drag != op || !op.isHere()) return;
        stopTimer();
        dragTimerId = view.timers().setTimeout(() -> {
            dragTimerId = 0;
            stepInPlace();
        }, DRAG_TIMER_MS);
    }

    /** ポインタの動かないまま進める（ビューの外にあれば、的が無いので何もしない）。 */
    private void stepInPlace() {
        if (drag != null && device.inside()) step(drag, device.pointerX(), device.pointerY());
    }

    private void handoffToOs(DragOperation op) {
        stopTimer();
        visual = null;
        osDragHandoff = true;
        redraw.run();
        if (!ext.handoff(op.data())) osDragHandoff = false;
    }

    /** ドラッグ {@code op} を、効果 {@code effect} で終える（受け手がもう終わらせていれば、何もしない）。 */
    private void end(DragOperation op, String effect) {
        if (drag != op) return;
        stopTimer();
        drag = null;
        visual = null;
        osDragHandoff = false;
        ext.clearPendingOutgoing();
        redraw.run();
        op.end(effect);
    }

    private static void putDefaultData(DragDataStore data, HtmlNode source, @Nullable Taken picked) {
        if (picked != null) {
            data.putString("text/plain", picked.text());
            data.setDefaultKind("selection");
            return;
        }
        boolean link = source.is(ElementRole.LINK), image = source.is(ElementRole.IMG);
        String url = link ? source.getAttribute("href") : image ? source.getAttribute("src") : null;
        if (url != null) {
            data.putString("text/uri-list", url);
            data.putString("text/plain", url);
        }
        data.setDefaultKind(url == null ? "element" : link ? "link" : "image");
    }

    private void stopTimer() {
        if (dragTimerId != 0) {
            view.timers().clearTimeout(dragTimerId);
            dragTimerId = 0;
        }
    }
}
