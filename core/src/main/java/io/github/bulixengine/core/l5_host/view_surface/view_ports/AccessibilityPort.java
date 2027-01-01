package io.github.bulixengine.core.l5_host.view_surface.view_ports;

import io.github.bulixengine.core.l5_host.accessibility.AccessibleTree;
import io.github.bulixengine.core.l5_host.accessibility.LiveRegions;
import io.github.bulixengine.core.l5_host.accessibility.TreeBuilder;
import io.github.bulixengine.core.l5_host.frame_handoff.FrameFollower;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors;
import io.github.bulixengine.api.accessibility.AccessibilityTree;
import io.github.bulixengine.api.accessibility.AccessibilityUpdate;
import io.github.bulixengine.api.frame.ElementHandle;
import io.github.bulixengine.api.ErrorReport;
import io.github.bulixengine.api.event.Subscription;
import io.github.bulixengine.api.accessibility.ViewAccessibility;
import io.github.bulixengine.api.cssom.ScrollIntoViewOptions;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 公開の {@link ViewAccessibility} の実装（1 つのビューに 1 つ。最初に求めたときに作る。BX-222A）。受け手のある間だけ、フレームを組んだ後に文書が変わったかを
 * 見て（DOM の変更の数・箱の木・フォーカス・開いた一覧）、変わっていれば木を作り直し、前の木と比べる。受け手がいなければ、フレームの後の仕事は無い。
 */
public final class AccessibilityPort implements ViewAccessibility, FrameFollower {
    /**
     * 続けて変わる間に、木を作り直す間隔と、節 1 つごとに足す分。木は頁の全体を読む（節 1 つに約 2 µs）ので、動いている頁でも毎フレームは作らず、大きい頁ほど
     * 間を空ける（24,000 節で 0.34 秒）。
     */
    private static final double GAP_MS = 100, GAP_PER_NODE_MS = 0.01;

    private final StandaloneHost view;
    private final ViewInputPort handles;
    /** 論理の側でなければ投げる検査（引数は呼んだ口の名前）。 */
    private final Consumer<String> logicSide;
    /** 論理の側へ仕事を入れる口（閉じたビューでは何もしない）。 */
    private final Consumer<Runnable> onLogic;
    private final Function<HtmlNode, ElementHandle> handleOf;
    private final UserErrors errors;

    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    /** 受け手のある間だけ持つ物（論理の側だけ）。 */
    @Nullable
    private Watch watch;

    /** 受け手 1 つ。{@code told} は、今の木を 1 度でも渡したか（論理の側だけが読み書きする）。 */
    private static final class Listener {
        final Consumer<? super AccessibilityUpdate> to;
        boolean told;

        Listener(Consumer<? super AccessibilityUpdate> to) {
            this.to = to;
        }
    }

    private record Update(AccessibilityTree tree, List<Announcement> announcements) implements AccessibilityUpdate {}

    /** 前に作った木と、そのときの文書の様子（違えば作り直す）。 */
    private static final class Watch {
        final LiveRegions live = new LiveRegions();
        /** DOM の変更の数（{@code DomEdits#changes}。箱に出ない {@code aria-*} の変化も数える）。 */
        long changes;
        @Nullable BoxNode boxes;
        @Nullable HtmlNode focused, openSelect;
        @Nullable AccessibilityTree tree;
        /** 変化だけなら、この時刻まで作り直さない（ビューの時計のミリ秒）。 */
        double restUntil = Double.NEGATIVE_INFINITY;

        /** 文書を手放す。次の文書の最初のフレームで、また作る。 */
        void detach() {
            boxes = null;
            focused = null;
            openSelect = null;
            tree = null;
        }
    }

    public AccessibilityPort(StandaloneHost view, ViewInputPort handles, Consumer<String> logicSide, Consumer<Runnable> onLogic, Function<HtmlNode, ElementHandle> handleOf,
                      UserErrors errors) {
        this.view = view;
        this.handles = handles;
        this.logicSide = logicSide;
        this.onLogic = onLogic;
        this.handleOf = handleOf;
        this.errors = errors;
    }

    // ------------------------------------------------------------------
    // 木
    // ------------------------------------------------------------------

    @Override
    public AccessibilityTree tree() {
        logicSide.accept("ViewAccessibility#tree()");
        if (view.ui().domDocument() instanceof HtmlDocument doc) doc.layoutQuery().settle();
        AccessibilityTree tree = build();
        if (tree == null) throw new IllegalStateException("文書が無い");
        return tree;
    }

    @Nullable
    private AccessibleTree build() {
        return TreeBuilder.build(view.ui(), openSelect(), handleOf);
    }

    @Nullable
    private HtmlNode openSelect() {
        return view.input().select().popup().select();
    }

    // ------------------------------------------------------------------
    // 知らせ
    // ------------------------------------------------------------------

    @Override
    public Subscription onUpdate(Consumer<? super AccessibilityUpdate> listener) {
        Listener l = new Listener(Objects.requireNonNull(listener, "listener"));
        onLogic.accept(() -> {
            listeners.add(l);
            if (watch != null) return;
            watch = new Watch();
            view.follow(this);
        });
        return () -> onLogic.accept(() -> {
            if (listeners.remove(l) && listeners.isEmpty()) stop();
        });
    }

    private void stop() {
        view.follow(null);
        if (watch != null) watch.detach();
        watch = null;
    }

    /** 文書の状態を手放した（次の文書の前と、閉じるとき）。{@code closing} なら受け手も手放す。論理の側。 */
    public void detached(boolean closing) {
        if (closing) {
            listeners.clear();
            stop();
        } else if (watch != null) {
            watch.detach();
        }
    }

    @Override
    public double dueMs() {
        Watch w = watch;
        if (w == null) return Double.POSITIVE_INFINITY;
        EngineView ui = view.ui();
        if (w.tree == null || w.tree.documentGeneration() != ui.documentGeneration() || w.focused != ui.interactionState().focusedNode()
                || w.openSelect != openSelect() || newcomer()) return Double.NEGATIVE_INFINITY;
        return w.changes != ui.edits().changes() || w.boxes != ui.v3().boxRoot() ? w.restUntil : Double.POSITIVE_INFINITY;
    }

    private boolean newcomer() {
        for (Listener l : listeners) if (!l.told) return true;
        return false;
    }

    @Override
    public void framed() {
        Watch w = watch;
        if (w == null) return;
        double now = view.ui().clock().now();
        if (dueMs() > now) return;
        w.changes = view.ui().edits().changes();
        w.boxes = view.ui().v3().boxRoot();
        w.focused = view.ui().interactionState().focusedNode();
        w.openSelect = openSelect();
        AccessibleTree tree = build();
        if (tree == null) return;
        w.restUntil = now + GAP_MS + tree.size() * GAP_PER_NODE_MS;
        boolean changed = !tree.equals(w.tree);
        if (changed) w.tree = tree;
        tell(new Update(w.tree, changed ? w.live.next(tree) : List.of()), changed);
    }

    /** 受け手へ渡す（{@code everyone} でなければ、まだ 1 度も渡していない受け手だけ）。1 つが投げても、残りへ渡す。 */
    private void tell(Update update, boolean everyone) {
        for (Listener l : listeners) {
            if (l.told && !everyone) continue;
            l.told = true;
            try {
                l.to.accept(update);
            } catch (RuntimeException e) {
                errors.report(ErrorReport.Source.TASK, "ViewAccessibility#onUpdate", e);
            }
        }
    }

    // ------------------------------------------------------------------
    // 操作
    // ------------------------------------------------------------------

    /** 操作する要素（今の文書に無ければ null。ほかのビューのハンドルと、論理の側でない呼び出しは断る）。 */
    @Nullable
    private HtmlElement target(ElementHandle element, String what) {
        HtmlNode n = handles.liveOrRejectForeign(Objects.requireNonNull(element, "element"));
        logicSide.accept("ViewAccessibility#" + what + "()");
        return n instanceof HtmlElement el ? el : null;
    }

    @Override
    public boolean focus(ElementHandle element) {
        HtmlElement el = target(element, "focus");
        return el != null && view.router().moveFocus(el);
    }

    @Override
    public boolean press(ElementHandle element) {
        HtmlElement el = target(element, "press");
        return el != null && view.router().press(el);
    }

    @Override
    public boolean setValue(ElementHandle element, String value) {
        Objects.requireNonNull(value, "value");
        HtmlElement el = target(element, "setValue");
        return el != null && view.router().enter(el, value);
    }

    @Override
    public boolean scrollIntoView(ElementHandle element) {
        HtmlElement el = target(element, "scrollIntoView");
        if (el == null || view.ui().locate(el) == null) return false;
        el.scrollIntoView(new ScrollIntoViewOptions().setBlock("nearest").setInline("nearest"));
        return true;
    }
}
