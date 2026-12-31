package io.github.bulixengine.core.l5_host.scene3d_api;

import io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes.NodeHandles;
import io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes.NodeImpl;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.Scene3DWorlds;
import io.github.bulixengine.core.l5_host.live_view.node_geometry.SceneViewport;
import io.github.bulixengine.core.l2_document.dom.document_object.DomWindow;
import io.github.bulixengine.core.l1_base.primitives.Lease;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Raycaster3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DArena;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.extension.scene3d.Intersection;
import io.github.bulixengine.extension.scene3d.Object3D;
import io.github.bulixengine.extension.scene3d.Object3DEvent;
import io.github.bulixengine.extension.scene3d.Object3DListener;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.SceneNode;
import io.github.bulixengine.extension.scene3d.Viewport3D;
import io.github.bulixengine.host.ErrorReport;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.EventListener;
import io.github.bulixengine.web.MouseEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 1 つの場面の物へイベントを配る。当たりは文書の当たり判定（{@link Scene3DWorlds#pick}。上に重なった 2D の要素が先）だけを使う。
 *
 * <p>泡立つ種類は、その種類の受け手が 1 つでもある間だけ、場面を映す窓の要素（{@code <viewport-3d>}）に置く capture のリスナーから配る（的の段では
 * capture が先なので、物 → 場面 → 窓の要素の順になる）。{@code pointerenter}・{@code pointerleave} は、ポインタが動いたとき（{@link #pointerAt}）と、フレームごと
 * （物やスクロールが動いてポインタの下に来る・外れる）に当て直す。静止した文書はフレームを組まないので、止まっている間は何もしない。</p>
 */
final class SceneEvents implements Scene3DWorlds.HoverWatch {
    private static final String ENTER = "pointerenter", LEAVE = "pointerleave";

    /** 窓の要素に置く受け手。場面から借りた券だけを持つ（終わった文書の要素に残っても、場面の中身へは届かない）。 */
    private record Relay(Lease<SceneEvents> events) implements EventListener {
        @Override
        public void handleEvent(Event event) {
            SceneEvents to = events.orNull();
            if (to != null) to.deliver(event);
        }
    }

    private final Scene scene;
    /** 場面の時計のある窓（受け手の例外の知らせ先）。 */
    private final DomWindow window;
    private final Scene3DWorlds worlds;
    private final Scene3DWorld world;
    private final NodeHandles handles;
    private final Relay relay;
    /** 場面そのものの受け手と、ノードの番号ごとの受け手（無ければ null）。 */
    private final Listeners own = new Listeners();
    private Listeners[] ofNode = {};
    /** 種類ごとの受け手の数（0 の種類は持たない）。 */
    private final Map<String, Integer> counts = new HashMap<>();
    /** ポインタの下の物と、その祖先（内側から）と、それを映していた窓。 */
    private List<NodeImpl> inside = List.of();
    private SceneViewport over;

    SceneEvents(Scene scene, DomWindow window, Scene3DWorlds worlds, Scene3DWorld world, NodeHandles handles) {
        this.scene = scene;
        this.window = window;
        this.worlds = worlds;
        this.world = world;
        this.handles = handles;
        this.relay = new Relay(world.lend(this));
    }

    static boolean hover(String type) {
        return type.equals(ENTER) || type.equals(LEAVE);
    }

    private static boolean bubbling(String type) {
        return switch (type) {
            case "click", "dblclick", "auxclick", "contextmenu", "pointerdown", "pointerup", "pointermove", "wheel" -> true;
            default -> false;
        };
    }

    // ---------------------------------------------------------------- 受け手の増減

    /** ノード {@code node}（{@code NULL_NODE} なら場面そのもの）の受け手（無ければ null）。 */
    private Listeners of(int node) {
        if (node == Scene3DArena.NULL_NODE) return own;
        return node < ofNode.length ? ofNode[node] : null;
    }

    void add(int node, String type, Object3DListener listener) {
        Objects.requireNonNull(listener, "listener");
        if (!hover(type) && !bubbling(type)) throw new IllegalArgumentException("3D の物へは届かない種類: " + type);
        Listeners to = of(node);
        if (to == null) {
            if (node >= ofNode.length) ofNode = Arrays.copyOf(ofNode, Math.max(node + 1, ofNode.length * 2));
            ofNode[node] = to = new Listeners();
        }
        if (to.add(type, listener)) count(type, 1);
    }

    void remove(int node, String type, Object3DListener listener) {
        Listeners from = of(node);
        if (from != null && from.remove(type, listener)) count(type, -1);
    }

    private void count(String type, int by) {
        boolean watched = watching();
        int n = counts.merge(type, by, Integer::sum);
        if (n == 0) counts.remove(type);
        if (hover(type)) {
            if (watching() == watched) return;
            if (watched) {
                worlds.unwatchHover(this);
                inside = List.of();
            } else {
                worlds.watchHover(this);
            }
        } else if (n == 0) {
            worlds.forEachViewport(v -> {
                if (v.state().world() == world) element(v).removeEventListener(type, relay, true);
            });
        } else if (n == by) {
            worlds.forEachViewport(v -> {
                if (v.state().world() == world) element(v).addEventListener(type, relay, true);
            });
        }
    }

    private static Element element(SceneViewport v) { return (Element) v.element(); }

    /** 窓 {@code v} がこの場面を映し始めた。 */
    void joined(SceneViewport v) {
        for (String type : counts.keySet()) if (!hover(type)) element(v).addEventListener(type, relay, true);
    }

    /** 窓 {@code v} がこの場面を映すのをやめる。 */
    void left(SceneViewport v) {
        for (String type : counts.keySet()) if (!hover(type)) element(v).removeEventListener(type, relay, true);
    }

    /** 場面を終える前に、窓の要素とポインタの見張りから外れる。 */
    void end() {
        worlds.forEachViewport(v -> {
            if (v.state().world() == world) left(v);
        });
        if (watching()) worlds.unwatchHover(this);
    }

    private boolean watching() { return counts.containsKey(ENTER) || counts.containsKey(LEAVE); }

    /** ノード {@code id} と子孫を捨てる前に、受け手を外す。 */
    void forget(int id) {
        for (int n = id; n != Scene3DArena.NULL_NODE; n = world.arena().next(n, id)) {
            Listeners gone = of(n);
            if (gone == null) continue;
            ofNode[n] = null;
            for (Listeners.Entry e : gone.entries) count(e.type(), -1);
        }
    }

    /** ビューの点 {@code (x, y)} でこの場面の物に当たった所（無ければ null）。 */
    private Scene3DWorlds.Pick hit(double x, double y) {
        Scene3DWorlds.Pick p = worlds.pick(x, y);
        return p == null || p.viewport().state().world() != world ? null : p;
    }

    // ---------------------------------------------------------------- 泡立つ種類

    /** 窓の要素に届いたイベントを、当たった物とその祖先、場面の順に配る。 */
    private void deliver(Event event) {
        if (!(event instanceof MouseEvent mouse) || event.getTarget() != event.getCurrentTarget()) return;
        Scene3DWorlds.Pick p = hit(mouse.getClientX(), mouse.getClientY());
        if (p == null || element(p.viewport()) != event.getTarget()) return;
        if (event.getType().equals("click") && p.viewport().state().draggedCamera()) return; // カメラを回したドラッグの終わり
        List<NodeImpl> path = new ArrayList<>();
        for (int n = p.hit().node; n != Scene3DArena.NULL_NODE; n = world.arena().parentOf(n)) if (of(n) != null) path.add(handles.at(n));
        Fired e = new Fired(event.getType(), p.viewport(), handles.at(p.hit().node), handles.intersection(p.hit()), mouse);
        for (NodeImpl on : path) {
            if (on.alive()) fire(e, on, of(on.id()));
            if (e.stopped || world.isClosed()) return; // 受け手が場面を終えることがある
        }
        fire(e, scene, own);
    }

    /** {@code at} に置いた、この種類の受け手 {@code listeners} を足した順に呼ぶ（1 つが投げても続ける）。 */
    private void fire(Fired e, SceneNode at, Listeners listeners) {
        if (listeners == null) return;
        e.current = at;
        for (Listeners.Entry l : listeners.entries) {
            if (!l.type().equals(e.type)) continue;
            try {
                l.listener().handleEvent(e);
            } catch (Exception x) {
                window.errors().report(ErrorReport.Source.EVENT_LISTENER, e.type, x);
            }
        }
        e.current = null;
    }

    // ---------------------------------------------------------------- ポインタの下の物の出入り

    @Override
    public void pointerAt(double x, double y) {
        if (!world.isClosed()) hovered(hit(x, y));
    }

    @Override
    public void pointerLeft() {
        if (!world.isClosed()) hovered(null);
    }

    private void hovered(Scene3DWorlds.Pick p) {
        Raycaster3D.Hit h = p == null ? null : p.hit();
        SceneViewport from = over;
        if (p != null) over = p.viewport();
        if (h == null ? inside.isEmpty() : !inside.isEmpty() && inside.getFirst() == handles.known(h.node) && chained()) return;
        List<NodeImpl> was = inside, now = new ArrayList<>();
        Intersection at = h == null ? null : handles.intersection(h);
        for (int n = h == null ? Scene3DArena.NULL_NODE : h.node; n != Scene3DArena.NULL_NODE; n = world.arena().parentOf(n)) now.add(handles.at(n));
        inside = now;
        for (NodeImpl n : was) if (!now.contains(n) && n.alive()) window.runCallback(() -> fire(new Fired(LEAVE, from, n, null, null), n, of(n.id())));
        for (NodeImpl n : now.reversed()) if (!was.contains(n) && n.alive()) window.runCallback(() -> fire(new Fired(ENTER, p.viewport(), n, at, null), n, of(n.id())));
    }

    /** ポインタの下の物の祖先が、前に当てたときのままか（親を付け替えると、祖先の出入りだけが変わる）。 */
    private boolean chained() {
        for (int i = 0; i < inside.size(); i++) {
            NodeImpl n = inside.get(i);
            int parent = n.alive() ? world.arena().parentOf(n.id()) : Scene3DArena.NULL_NODE;
            NodeImpl next = i + 1 < inside.size() ? inside.get(i + 1) : null;
            if (next == null ? parent != Scene3DArena.NULL_NODE : parent == Scene3DArena.NULL_NODE || handles.known(parent) != next) return false;
        }
        return true;
    }

    /** 1 つのイベント（利用者が持ち続けても、場面の中身へは届かない）。 */
    private static final class Fired implements Object3DEvent {
        private final String type;
        private final SceneViewport viewport;
        private final Object3D target;
        private final Intersection hit;
        /** 元の DOM のイベント（出入りなら null）。 */
        private final MouseEvent mouse;
        private SceneNode current;
        private boolean prevented;
        private boolean stopped;

        Fired(String type, SceneViewport viewport, Object3D target, Intersection hit, MouseEvent mouse) {
            this.type = type;
            this.viewport = viewport;
            this.target = target;
            this.hit = hit;
            this.mouse = mouse;
        }

        @Override public String getType() { return type; }

        @Override public Viewport3D getViewport() { return (Viewport3D) viewport.facade(); }

        @Override public Object3D getTarget() { return target; }

        @Override public SceneNode getCurrentTarget() { return current; }

        @Override public Intersection getIntersection() { return hit; }

        @Override public MouseEvent getMouseEvent() { return mouse; }

        @Override
        public void stopPropagation() {
            stopped = true;
            if (mouse != null) mouse.stopImmediatePropagation();
        }

        @Override
        public void preventDefault() {
            prevented = true;
            if (mouse != null) mouse.preventDefault();
        }

        @Override public boolean isDefaultPrevented() { return mouse != null ? mouse.isDefaultPrevented() : prevented; }
    }
}
