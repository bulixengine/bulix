package io.github.bulixengine.core.l5_host.view_surface.view_ports;

import io.github.bulixengine.core.l5_host.host_media.NodeHandle;
import io.github.bulixengine.core.l5_host.user_input.InputFacts;
import io.github.bulixengine.core.l5_host.user_input.InputRouter;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.Keys;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.input.KeyCodes;

import io.github.bulixengine.core.l2_document.dom.element_definitions.HostDrawer;
import io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l5_host.engine_context.EngineContext;
import io.github.bulixengine.api.input.DragState;
import io.github.bulixengine.api.input.EditState;
import io.github.bulixengine.api.frame.ElementHandle;
import io.github.bulixengine.api.input.FocusInfo;
import io.github.bulixengine.api.input.HostInput;
import io.github.bulixengine.api.input.InputResult;
import io.github.bulixengine.api.Invalidation;
import io.github.bulixengine.api.input.MouseButton;
import io.github.bulixengine.api.input.Clipboard;
import io.github.bulixengine.api.input.DragData;
import io.github.bulixengine.api.input.DropEffect;
import io.github.bulixengine.api.input.ViewInput;
import io.github.bulixengine.api.dom.DOMRect;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.jetbrains.annotations.ApiStatus;

/**
 * 公開の {@link ViewInput} と {@link Invalidation} の実装（計画書 §2.5 の BX-362B。{@code EngineSurface#input}・{@code invalidate}）。
 * 入力は DOM の {@code key}・{@code code} の名前のまま入力の振り分け {@link InputRouter} へ渡し（既定動作の判定に使うキーコードは
 * {@link Keys#fromDom}）、処理の結果を {@link InputResult} で返す。フォーカス・押下・編集の状態は論理の側が公開した {@link InputFacts}
 * から答え、節はハンドル（{@link NodeHandle}）にして返す。
 */
@ApiStatus.Internal
public final class ViewInputPort implements ViewInput, Invalidation {

    private final StandaloneHost view;
    /** ハンドルとフレームの写しの持ち主の印（{@code EngineSurface} と同じ実体）。 */
    private final Object handles;
    private final EngineContext context;
    private final AtomicBoolean closed;

    public ViewInputPort(StandaloneHost view, Object handles, EngineContext context, AtomicBoolean closed) {
        this.view = view;
        this.handles = handles;
        this.context = context;
        this.closed = closed;
    }

    // ---- 入力 ----

    @Override
    public CompletionStage<InputResult> dispatch(HostInput event) {
        Consumer<InputRouter> action = route(Objects.requireNonNull(event, "event"));
        CompletableFuture<InputResult> result = new CompletableFuture<>();
        if (!offer(() -> view.dispatch(action, bits -> result.complete(bits == 0 ? InputResult.IGNORED
                : new InputResult((bits & InputRouter.PREVENTED) != 0, (bits & InputRouter.CONSUMED) != 0))))) {
            result.complete(InputResult.IGNORED);
        }
        return result;
    }

    /** 入力 1 つを振り分けの操作にする（キーの名前はホストが渡したまま DOM の事象へ。既定動作は {@link Keys#fromDom} のキーコードで決める）。 */
    private static Consumer<InputRouter> route(HostInput event) {
        return switch (event) {
            case HostInput.Key k -> {
                int code = Keys.fromDom(k.key(), k.code());
                int mods = k.modifiers() & (KeyCodes.MOD_SHIFT | KeyCodes.MOD_CONTROL | KeyCodes.MOD_ALT | KeyCodes.MOD_SUPER);
                yield k.down() ? r -> r.keyDown(code, mods, k.key(), k.code(), k.repeat()) : r -> r.keyUp(code, mods, k.key(), k.code());
            }
            case HostInput.Text t -> r -> t.text().codePoints().forEach(r::charTyped);
            case HostInput.PointerMove m -> r -> r.mouseMove(m.x(), m.y(), m.state());
            case HostInput.PointerButton b -> r -> r.mouseButton(b.down(), hostButton(b.button()), b.state());
            case HostInput.PointerLeave l -> r -> r.mouseLeave(l.state());
            case HostInput.Wheel w -> r -> r.scroll(w.notchesX(), w.notchesY(), w.state());
            case HostInput.CompositionStart c -> InputRouter::compositionStart;
            case HostInput.CompositionUpdate u -> r -> r.compositionUpdate(u.data(), u.cursor());
            case HostInput.CompositionEnd c -> r -> r.compositionEnd(c.data());
            case HostInput.DragEnter d -> r -> r.dragEnter(d.x(), d.y(), d.modifiers(), d.data());
            case HostInput.DragOver d -> r -> r.dragOver(d.x(), d.y(), d.modifiers(), d.data());
            case HostInput.DragLeave d -> InputRouter::dragLeave;
            case HostInput.DragDrop d -> r -> r.dragDrop(d.x(), d.y(), d.modifiers(), d.data());
            case HostInput.DragComplete d -> r -> r.completeExternalDrag(d.effect());
        };
    }

    /** 振り分けの番号（窓の API と同じ 0=左・1=右・2=中）。 */
    private static int hostButton(MouseButton b) {
        return switch (b) {
            case LEFT -> 0;
            case RIGHT -> 1;
            case MIDDLE -> 2;
        };
    }

    @Override
    public Optional<ElementHandle> pointerCapture() {
        InputFacts f = facts();
        return f == null || f.held() == null ? Optional.empty() : Optional.of(handle(f, f.held(), f.heldNumber()));
    }

    @Override
    public Optional<ElementHandle> pointerLock() {
        InputFacts f = facts();
        return f == null || f.pointerLock() == null || f.pointerLockNumber() == 0 ? Optional.empty() : Optional.of(handle(f, f.pointerLock(), f.pointerLockNumber()));
    }

    @Override
    public Optional<FocusInfo> focus() {
        InputFacts f = facts();
        if (f == null || f.focused() == null || f.focusedNumber() == 0) return Optional.empty();
        return Optional.of(new FocusInfo(handle(f, f.focused(), f.focusedNumber()), f.focusVisible(), f.textEntry(), f.hints()));
    }

    @Override
    public Optional<io.github.bulixengine.api.input.Tooltip> tooltip() {
        InputFacts f = facts();
        return f == null ? Optional.empty() : Optional.ofNullable(f.tooltip());
    }

    @Override
    public Optional<EditState> edit() {
        InputFacts f = facts();
        if (f == null || !f.textEntry() || f.caret() == null || f.focusedNumber() == 0) return Optional.empty();
        float[] c = f.caret();
        return Optional.of(new EditState(handle(f, f.focused(), f.focusedNumber()), f.selectionStart(), f.selectionEnd(), f.backward(),
                f.composition(), f.compositionCursor(), new DOMRect(c[0], c[1], c[2], c[3]), f.textBefore(), f.textAfter()));
    }

    @Override
    public Optional<DragState> drag() {
        InputFacts f = facts();
        if (f == null || !f.dragging()) return Optional.empty();
        ElementHandle src = f.dragSource() != null && f.dragSourceNumber() != 0
                ? handle(f, f.dragSource(), f.dragSourceNumber()) : null;
        return Optional.of(new DragState(src, f.dragTypes(), f.dropEffect(), f.effectAllowed(), f.dragCursor()));
    }

    @Override
    public void setClipboard(Clipboard clipboard) {
        view.setClipboard(clipboard == null ? null : new Clipboard() {
            @Override public String get() { String t = clipboard.get(); return t == null ? "" : t; }
            @Override public void set(String text) { clipboard.set(text); }
        });
    }

    @Override
    public void setExternalDragHandler(Predicate<DragData> handler) {
        offer(() -> view.setExternalDragHandler(handler));
    }

    @Override
    public DropEffect dropOutcome() {
        InputFacts f = facts();
        return f == null ? DropEffect.NONE : f.dropOutcome();
    }

    /** 公開した入力の状態（閉じたビューは null）。 */
    private InputFacts facts() {
        if (closed.get()) return null;
        if (EngineContext.current() == context) return view.inputFacts();
        InputFacts[] out = new InputFacts[1];
        EngineContext.runWith(context, () -> out[0] = view.inputFacts());
        return out[0];
    }

    private NodeHandle handle(InputFacts f, HtmlNode node, int number) {
        return new NodeHandle(handles, f.document(), number, node);
    }

    // ---- 外の入力の変化 ----

    /** 要素 1 つの知らせの種類（同じ要素の同じ知らせは 1 度だけ効く。{@link StandaloneHost#tell}）。 */
    private record Changed(ElementHandle element, boolean size) {}

    @Override
    public void paint(ElementHandle element) {
        mine(element);
        offer(() -> view.tell(new Changed(element, false), () -> {
            HtmlNode n = live(element);
            if (n == null) return;
            HostDrawer drawer = n instanceof HtmlElement el ? el.hostDrawer() : null;
            if (drawer != null) drawer.changed(); // 拡張の描き手の内容の版を進める（BX-363C）
            view.repaint();
        }));
    }

    @Override
    public void layout(ElementHandle element) {
        mine(element);
        offer(() -> view.tell(new Changed(element, true), () -> {
            HtmlNode n = live(element);
            if (n != null) view.ui().interactionState().changeLedger().append(n, ChangeKind.REPLACED);
        }));
    }

    @Override
    public void fonts() {
        if (closed.get()) return;
        view.hostFontsChanged();
    }

    @Override
    public void images() {
        if (closed.get()) return;
        view.hostImagesChanged();
    }

    /** このビューのハンドルか（他のビューのものは {@code IllegalArgumentException}。前の世代・外した要素は黙って何もしない）。 */
    private void mine(ElementHandle element) {
        Objects.requireNonNull(element, "element");
        if (!(element instanceof NodeHandle h) || h.view() != handles) throw new IllegalArgumentException("他のビューの要素のハンドル");
    }

    /** 他のビューのハンドルを断り（{@code IllegalArgumentException}）、繋がったままならその節（{@code Inspector}。BX-362C）。 */
    HtmlNode liveOrRejectForeign(ElementHandle element) {
        mine(element);
        return live(element);
    }

    /** ハンドルの節が今の文書に繋がったままなら、その節（論理の側だけ。{@code ViewElements#resolve} と同じ条件）。 */
    public HtmlNode live(ElementHandle element) {
        if (!(element instanceof NodeHandle h) || h.view() != handles || h.documentGeneration() != view.ui().documentGeneration()) return null;
        HtmlNode n = h.node();
        if (n == null || !n.isConnected() || n.getOwnerDocument() != view.ui().domDocument() || !n.hasNodeId() || n.nodeId() != h.number()) {
            return null;
        }
        return n;
    }

    /** どのスレッドからでもよい入口（閉じたビューでは何もしない）。入れたか。 */
    private boolean offer(Runnable body) {
        if (closed.get()) return false;
        try {
            if (EngineContext.current() == context) body.run();
            else EngineContext.runWith(context, body);
            return true;
        } catch (RejectedExecutionException e) {
            if (!closed.get()) throw e;
            return false;
        }
    }
}
