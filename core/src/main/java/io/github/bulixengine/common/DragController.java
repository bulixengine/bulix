package io.github.bulixengine.common;

import io.github.bulixengine.common.DragImageRenderer.DragVisual;
import io.github.bulixengine.common.DragTextEdit.SourceSelection;
import io.github.bulixengine.core.dom.element.ElementRole;
import io.github.bulixengine.core.dom.node.CoreDataTransfer;
import io.github.bulixengine.core.dom.node.CoreDragEvent;
import io.github.bulixengine.core.dom.node.CoreEvent;
import io.github.bulixengine.core.dom.node.DragDataStore;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.NodeType;
import io.github.bulixengine.core.paint.OverlayOps;
import io.github.bulixengine.core.paint.scene.SceneHit;
import io.github.bulixengine.platform.window.CursorShape;
import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.platform.window.KeyCodes;
import io.github.bulixengine.web.HTMLElement;
import java.util.List;
import java.util.function.Predicate;
import org.jetbrains.annotations.Nullable;

/**
 * HTML §6.11 のビュー内ドラッグ＆ドロップ処理モデル（M6f-3F）。
 *
 * <p>状態はすべて 1 ビューのインスタンスに閉じる。静止時の {@code drag} イベント（350 ms 周期）は
 * ビューのタイマー（注入した時計 {@code EngineView#timers()}）を使い、ドラッグ終了・文書切替時に必ず解除する。</p>
 */
final class DragController {

    static final double DRAG_THRESHOLD_PX = 4.0;
    static final long DRAG_TIMER_MS = 350L;

    enum ArmResult { NONE, ARMED, DEFERRED_SELECTION }

    private enum CandidateKind { NONE, ELEMENT, SELECTION }

    /** {@code InputFacts} / {@code ViewInput#drag()} が読む現在の状態のスナップショット。 */
    record Snapshot(boolean active, @Nullable HtmlNode source, List<String> types,
                    String dropEffect, String effectAllowed, CursorShape cursor) {
        static final Snapshot NONE = new Snapshot(false, null, List.of(), "none", "uninitialized", CursorShape.DEFAULT);
    }

    private final EngineView view;
    private final UiInput input;
    private final TextEditController edit;
    private final InputFocus focus;
    private final DragImageRenderer imageRenderer;
    private final Runnable redraw;
    private final ExternalDragBridge ext;

    // 待機中のドラッグ候補
    private CandidateKind candidate = CandidateKind.NONE;
    private double pressX, pressY;
    private @Nullable HtmlNode candidateSource;
    private @Nullable HtmlNode pressedNode;
    private @Nullable SourceSelection sourceSelection;
    private @Nullable HtmlNode deferredEditTarget;

    // 進行中のドラッグ（ビュー内）
    private boolean active;
    private boolean osDragHandoff;
    private @Nullable DragDataStore store;
    private @Nullable HtmlNode sourceNode;
    private @Nullable HtmlNode currentTarget;
    private double dragX, dragY;
    private String currentDropEffect = "none";
    private CursorShape currentCursor = CursorShape.DEFAULT;
    private @Nullable DragVisual visual;
    private int dragTimerId;

    // 修飾キー（effectAllowed と dropEffect の決定に使用）
    private boolean ctrl, shift, alt, meta;

    DragController(EngineView view, UiInput input, TextEditController edit, InputFocus focus, Runnable redraw) {
        this.view = view;
        this.input = input;
        this.edit = edit;
        this.focus = focus;
        this.imageRenderer = new DragImageRenderer(view);
        this.redraw = redraw;
        this.ext = new ExternalDragBridge(view, edit, focus, redraw, this::hitElement, this::docWindow);
    }

    boolean isActive() {
        return active;
    }

    Snapshot snapshot() {
        Snapshot extSnap = ext.snapshotIfActive();
        if (extSnap != null) return extSnap;
        if (!active || store == null) return Snapshot.NONE;
        return new Snapshot(true, sourceNode, store.typesList(), currentDropEffect, store.effectAllowed(), currentCursor);
    }

    DropEffect dropOutcome() { return ext.dropOutcome(); }
    void setWindowAttached(boolean attached) { ext.setWindowAttached(attached); }
    void setExternalDragHandler(@Nullable Predicate<DragData> handler) { ext.setExternalDragHandler(handler); }
    @Nullable DragData takeOutgoingDrag() { return ext.takeOutgoingDrag(); }
    void rejectOutgoingDrag() { osDragHandoff = false; }

    DropEffect onExternalEnter(double x, double y, int mods, DragData data) {
        applyModifiers(mods);
        return ext.onEnter(x, y, mods, data);
    }

    DropEffect onExternalOver(double x, double y, int mods, DragData data) {
        applyModifiers(mods);
        return ext.onOver(x, y, mods, data);
    }

    void onExternalLeave() { ext.onLeave(ctrl, shift, alt, meta); }

    DropEffect onExternalDrop(double x, double y, int mods, DragData data) {
        applyModifiers(mods);
        return ext.onDrop(x, y, mods, data);
    }

    void completeExternalDrag(DropEffect effect) {
        if (!active || store == null) return;
        DropEffect resolved = effect != null ? effect : DropEffect.NONE;
        if (sourceNode != null && sourceNode.isConnected()) {
            dispatchDrag("dragend", sourceNode, dragX, dragY, null, resolved.domName(), DragDataStore.Mode.PROTECTED);
        }
        resetActive();
    }

    // ------------------------------------------------------------------
    // 入力フック
    // ------------------------------------------------------------------

    ArmResult onLeftPress(@Nullable HtmlNode pressed, @Nullable HtmlNode focusable, double x, double y) {
        disarm();
        if (pressed == null) return ArmResult.NONE;
        pressX = x;
        pressY = y;
        pressedNode = pressed;

        // 1. 既存の非折りたたみ選択の上を押下したか（編集欄・contenteditable）
        SourceSelection sel = DragTextEdit.selectionAtPress(view, edit, pressed, x, y);
        if (sel != null) {
            candidate = CandidateKind.SELECTION;
            candidateSource = sel.owner() != null ? sel.owner() : pressed;
            sourceSelection = sel;
            if (focusable != null && TextEditController.isEditableTarget(focusable)) {
                deferredEditTarget = focusable;
                return ArmResult.DEFERRED_SELECTION;
            }
            return ArmResult.ARMED;
        }

        // 2. レンジスライダーはドラッグ＆ドロップではなくスライダー操作
        if (pressed.definition().control() == io.github.bulixengine.core.dom.element.ControlKind.RANGE) {
            return ArmResult.NONE;
        }

        // 3. 未選択の編集欄内では、自身が明示的に draggable="true" でない限り選択ドラッグを優先
        if (TextEditController.isEditableTarget(pressed) && !hasExplicitDraggableTrue(pressed)) {
            return ArmResult.NONE;
        }

        // 4. 祖先へ辿って draggable が真の最初の要素を探す（HTML §6.11.5）
        HtmlNode draggable = findDraggableAncestor(pressed);
        if (draggable != null) {
            candidate = CandidateKind.ELEMENT;
            candidateSource = draggable;
            return ArmResult.ARMED;
        }
        return ArmResult.NONE;
    }

    boolean onMove(double x, double y) {
        if (active) {
            if (!osDragHandoff && ext.canHandoffToOs() && (x < 0 || y < 0 || x >= view.rootW() || y >= view.rootH())) {
                handoffToOs();
                return true;
            }
            if (!osDragHandoff) stepDrag(x, y);
            return true;
        }
        if (candidate == CandidateKind.NONE) return false;
        if (Math.hypot(x - pressX, y - pressY) < DRAG_THRESHOLD_PX) return false;
        return startDrag(x, y);
    }

    boolean onLeftRelease(double x, double y) {
        if (active) {
            finishDrop(x, y);
            return true;
        }
        HtmlNode deferred = deferredEditTarget;
        disarm();
        if (deferred != null && deferred.isConnected()) {
            edit.press(deferred, x, y);
            edit.release();
        }
        return false;
    }

    boolean onKeyDown(int key, int mods) {
        setModifierKey(key, true);
        if (active && key == KeyCodes.ESCAPE) {
            cancel();
            return true;
        }
        return false;
    }

    void onKeyUp(int key, int mods) {
        setModifierKey(key, false);
    }

    void onMouseLeave() {
        if (!active || store == null) return;
        if (currentTarget != null) {
            HtmlNode prev = currentTarget;
            currentTarget = null;
            currentDropEffect = "none";
            currentCursor = CursorShape.NO_DROP;
            dispatchDrag("dragleave", prev, dragX, dragY, null, "none", DragDataStore.Mode.PROTECTED);
            redraw.run();
        }
        if (!osDragHandoff && ext.canHandoffToOs()) {
            handoffToOs();
        }
    }

    private void handoffToOs() {
        if (store == null) return;
        stopTimer();
        visual = null;
        osDragHandoff = true;
        redraw.run();
        if (!ext.handoff(store)) osDragHandoff = false;
    }

    private void applyModifiers(int mods) {
        ctrl = (mods & KeyCodes.MOD_CONTROL) != 0;
        shift = (mods & KeyCodes.MOD_SHIFT) != 0;
        alt = (mods & KeyCodes.MOD_ALT) != 0;
        meta = (mods & KeyCodes.MOD_SUPER) != 0;
    }

    void clear() {
        stopTimer();
        disarm();
        ext.clear();
        active = false;
        osDragHandoff = false;
        store = null;
        sourceNode = null;
        currentTarget = null;
        currentDropEffect = "none";
        currentCursor = CursorShape.DEFAULT;
        visual = null;
        ctrl = shift = alt = meta = false;
    }

    void overlay(OverlayOps out) {
        if (active && visual != null) {
            visual.overlay(out, dragX, dragY);
        }
    }

    // ------------------------------------------------------------------
    // 開始・進行・終了（HTML §6.11.5）
    // ------------------------------------------------------------------

    private boolean startDrag(double x, double y) {
        CandidateKind kind = candidate;
        HtmlNode src = candidateSource;
        HtmlNode pressed = pressedNode;
        SourceSelection sel = sourceSelection;
        disarm();
        if (src == null || !src.isConnected()) return false;

        DragDataStore newStore = new DragDataStore(DragDataStore.Mode.READ_WRITE);
        populateDefaultData(newStore, kind, src, sel);
        newStore.setEffectAllowedRaw("uninitialized");

        CoreDataTransfer startDt = new CoreDataTransfer(newStore, docWindow(), "none");
        CoreDragEvent startEv = CoreDragEvent.trusted("dragstart", pressX, pressY, 0, 1,
                ctrl, shift, alt, meta, null, startDt);
        src.dispatchEvent(startEv);
        startDt.disassociate();

        if (startEv.isDefaultPrevented()) {
            return false;
        }

        // 開始が確定した: 押下を pointercancel で打ち切り、:active とテキスト選択ドラッグを解除
        active = true;
        store = newStore;
        sourceNode = src;
        currentTarget = null;
        currentDropEffect = "none";
        currentCursor = CursorShape.NO_DROP;
        dragX = x;
        dragY = y;

        view.edits().press("");
        edit.release();
        if (pressed != null && pressed.isConnected()) {
            pressed.dispatchEvent(CoreEvent.pointer("pointercancel", x, y, 0, 0, ctrl, shift, alt, meta, null));
        }

        // ドラッグ像は開始時に 1 回だけ生成（毎フレームは OverlayOps の 1 項目）
        String badgeText = kind == CandidateKind.SELECTION && sel != null ? sel.text() : null;
        this.sourceSelection = sel;
        visual = imageRenderer.capture(newStore.dragImageElement(), newStore.dragImageX(), newStore.dragImageY(),
                src, badgeText, pressX, pressY);

        newStore.setMode(DragDataStore.Mode.PROTECTED);
        stepDrag(x, y);
        return true;
    }

    private void stepDrag(double x, double y) {
        if (!active || store == null || sourceNode == null) return;
        dragX = x;
        dragY = y;
        redraw.run();

        // 1. sourceNode へ drag イベント（取り消すとドラッグ全体を中止）
        CoreDragEvent dragEv = dispatchDrag("drag", sourceNode, x, y, null, "none", DragDataStore.Mode.PROTECTED);
        if (dragEv.isDefaultPrevented() || !active) {
            cancel();
            return;
        }

        // 2. 直下の非 inert 要素を特定（無ければ body / documentElement）
        // Blink/Chrome と同じく、dragenter が未取消でもポインター直下の要素を currentTarget に保ち、
        // dragover だけを取り消す対象でも dragover / drop が届くようにする。
        HtmlNode immediate = hitElement(x, y);
        if (immediate != currentTarget) {
            if (immediate != null) {
                dispatchDrag("dragenter", immediate, x, y, currentTarget,
                        initialDropEffect(), DragDataStore.Mode.PROTECTED);
            }
            if (currentTarget != null) {
                dispatchDrag("dragleave", currentTarget, x, y, immediate, "none", DragDataStore.Mode.PROTECTED);
            }
            currentTarget = immediate;
        }

        // 3. currentTarget へ dragover
        String nextEffect = "none";
        if (currentTarget != null) {
            String initEffect = initialDropEffect();
            CoreDataTransfer overDt = new CoreDataTransfer(store, docWindow(), initEffect);
            store.setMode(DragDataStore.Mode.PROTECTED);
            CoreDragEvent overEv = CoreDragEvent.trusted("dragover", x, y, 0, 1,
                    ctrl, shift, alt, meta, null, overDt);
            currentTarget.dispatchEvent(overEv);
            String requested = overDt.getDropEffect();
            overDt.disassociate();

            if (overEv.isDefaultPrevented()) {
                nextEffect = DragDataStore.isEffectAllowed(store.effectAllowed(), requested) ? requested : "none";
            } else if (DragTextEdit.editableDropTarget(currentTarget) != null && store.hasPlainText()) {
                nextEffect = defaultEditableEffect();
            }
        }
        currentDropEffect = nextEffect;
        currentCursor = cursorFor(currentDropEffect);
        scheduleTimer();
    }

    private void finishDrop(double x, double y) {
        stopTimer();
        DragDataStore st = store;
        HtmlNode src = sourceNode;
        HtmlNode target = currentTarget;
        String effect = currentDropEffect;
        SourceSelection sel = sourceSelection;
        dragX = x;
        dragY = y;

        String finalEffect = "none";
        if (st != null && target != null && !"none".equals(effect)) {
            st.setMode(DragDataStore.Mode.READ_ONLY);
            CoreDataTransfer dropDt = new CoreDataTransfer(st, docWindow(), effect);
            CoreDragEvent dropEv = CoreDragEvent.trusted("drop", x, y, 0, 0,
                    ctrl, shift, alt, meta, null, dropDt);
            target.dispatchEvent(dropEv);
            String chosen = dropDt.getDropEffect();
            dropDt.disassociate();

            if (dropEv.isDefaultPrevented()) {
                finalEffect = DragDataStore.isValidDropEffect(chosen) ? chosen : effect;
            } else {
                HtmlNode editable = DragTextEdit.editableDropTarget(target);
                String plain = st.plainText();
                if (editable != null && plain != null && !plain.isEmpty()
                        && DragTextEdit.performDrop(view, edit, focus, editable, x, y, plain, effect, sel)) {
                    finalEffect = effect;
                }
            }
        } else if (st != null && target != null) {
            dispatchDrag("dragleave", target, x, y, null, "none", DragDataStore.Mode.PROTECTED);
        }

        if (st != null && src != null && src.isConnected()) {
            dispatchDrag("dragend", src, x, y, null, finalEffect, DragDataStore.Mode.PROTECTED);
        }
        resetActive();
    }

    private void cancel() {
        stopTimer();
        DragDataStore st = store;
        HtmlNode src = sourceNode;
        HtmlNode target = currentTarget;
        if (st != null && target != null) {
            dispatchDrag("dragleave", target, dragX, dragY, null, "none", DragDataStore.Mode.PROTECTED);
        }
        if (st != null && src != null && src.isConnected()) {
            dispatchDrag("dragend", src, dragX, dragY, null, "none", DragDataStore.Mode.PROTECTED);
        }
        resetActive();
    }

    private void resetActive() {
        stopTimer();
        active = false;
        osDragHandoff = false;
        ext.clearPendingOutgoing();
        store = null;
        sourceNode = null;
        currentTarget = null;
        sourceSelection = null;
        currentDropEffect = "none";
        currentCursor = CursorShape.DEFAULT;
        visual = null;
        redraw.run();
    }

    private CoreDragEvent dispatchDrag(String type, HtmlNode target, double x, double y,
                                       @Nullable HtmlNode related, String dropEffect, DragDataStore.Mode mode) {
        store.setMode(mode);
        CoreDataTransfer dt = new CoreDataTransfer(store, docWindow(), dropEffect);
        CoreDragEvent ev = CoreDragEvent.trusted(type, x, y, 0, "dragend".equals(type) ? 0 : 1,
                ctrl, shift, alt, meta, related, dt);
        target.dispatchEvent(ev);
        dt.disassociate();
        return ev;
    }

    // ------------------------------------------------------------------
    // 補助
    // ------------------------------------------------------------------

    private void populateDefaultData(DragDataStore st, CandidateKind kind, HtmlNode src, @Nullable SourceSelection sel) {
        if (kind == CandidateKind.SELECTION && sel != null) {
            st.putString("text/plain", sel.text());
            st.setDefaultKind("selection");
            return;
        }
        if (src.is(ElementRole.LINK) && src.hasAttribute("href")) {
            String href = src.getAttributeOr("href", "");
            st.putString("text/uri-list", href);
            st.putString("text/plain", href);
            st.setDefaultKind("link");
        } else if (src.is(ElementRole.IMG) && src.hasAttribute("src")) {
            String imgSrc = src.getAttributeOr("src", "");
            st.putString("text/uri-list", imgSrc);
            st.putString("text/plain", imgSrc);
            st.setDefaultKind("image");
        } else {
            st.setDefaultKind("element");
        }
    }

    private String initialDropEffect() {
        return store == null ? "none" : DragDataStore.initialDropEffect(store.effectAllowed(), ctrl, shift, alt);
    }

    private String defaultEditableEffect() {
        return store == null ? "none" : editableDefaultFor(store, sourceSelection != null && sourceSelection.isEditableSource(), ctrl);
    }

    static String editableDefaultFor(DragDataStore st, boolean fromEditable, boolean ctrlDown) {
        if (fromEditable && !ctrlDown && DragDataStore.isEffectAllowed(st.effectAllowed(), "move")) return "move";
        if (DragDataStore.isEffectAllowed(st.effectAllowed(), "copy")) return "copy";
        if (DragDataStore.isEffectAllowed(st.effectAllowed(), "move")) return "move";
        return "none";
    }

    static CursorShape cursorFor(String dropEffect) {
        if (dropEffect == null) return CursorShape.NO_DROP;
        return switch (dropEffect) {
            case "copy" -> CursorShape.COPY;
            case "link" -> CursorShape.ALIAS;
            case "move" -> CursorShape.MOVE;
            default -> CursorShape.NO_DROP;
        };
    }

    @Nullable
    private HtmlNode hitElement(double x, double y) {
        SceneHit hit = view.hitTest(x, y);
        if (hit != null) {
            HtmlNode n = view.findInteractiveNode(hit.baseId());
            if (n != null && !view.interactionState().isInert(n)) {
                while (n != null && n.nodeType != NodeType.ELEMENT) n = n.parent();
                if (n != null) return n;
            }
        }
        return fallbackTarget();
    }

    @Nullable
    private HtmlNode fallbackTarget() {
        if (view.document() != null && view.document().root instanceof HtmlDocument doc) {
            if (doc.getBody() instanceof HtmlNode body) return body;
            if (doc.getDocumentElement() instanceof HtmlNode root) return root;
        }
        return null;
    }

    @Nullable
    private io.github.bulixengine.core.dom.node.DomWindow docWindow() {
        return view.document() != null && view.document().root instanceof HtmlDocument doc ? doc.window() : null;
    }

    private static boolean hasExplicitDraggableTrue(HtmlNode node) {
        String v = node.getAttribute("draggable");
        return v != null && v.length() == 4
                && (v.charAt(0) == 't' || v.charAt(0) == 'T')
                && (v.charAt(1) == 'r' || v.charAt(1) == 'R')
                && (v.charAt(2) == 'u' || v.charAt(2) == 'U')
                && (v.charAt(3) == 'e' || v.charAt(3) == 'E');
    }

    @Nullable
    private static HtmlNode findDraggableAncestor(HtmlNode from) {
        for (HtmlNode cur = from; cur != null; cur = cur.parent()) {
            if (cur instanceof HTMLElement el && el.isDraggable()) return cur;
        }
        return null;
    }

    // 左右の修飾キー（GLFW / KeyCodes の表: 340〜347）
    private static final int KEY_LEFT_SHIFT = 340, KEY_LEFT_CONTROL = 341, KEY_LEFT_ALT = 342, KEY_LEFT_SUPER = 343;
    private static final int KEY_RIGHT_SHIFT = 344, KEY_RIGHT_CONTROL = 345, KEY_RIGHT_ALT = 346, KEY_RIGHT_SUPER = 347;

    private void setModifierKey(int key, boolean down) {
        switch (key) {
            case KEY_LEFT_CONTROL, KEY_RIGHT_CONTROL -> ctrl = down;
            case KEY_LEFT_SHIFT, KEY_RIGHT_SHIFT -> shift = down;
            case KEY_LEFT_ALT, KEY_RIGHT_ALT -> alt = down;
            case KEY_LEFT_SUPER, KEY_RIGHT_SUPER -> meta = down;
            default -> {}
        }
    }

    private void disarm() {
        candidate = CandidateKind.NONE;
        candidateSource = null;
        pressedNode = null;
        sourceSelection = null;
        deferredEditTarget = null;
    }

    private void scheduleTimer() {
        stopTimer();
        dragTimerId = view.timers().setTimeout(() -> {
            dragTimerId = 0;
            if (active) stepDrag(dragX, dragY);
        }, DRAG_TIMER_MS);
    }

    private void stopTimer() {
        if (dragTimerId != 0) {
            view.timers().clearTimeout(dragTimerId);
            dragTimerId = 0;
        }
    }
}
