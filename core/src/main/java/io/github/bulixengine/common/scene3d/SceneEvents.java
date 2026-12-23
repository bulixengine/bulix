package io.github.bulixengine.common.scene3d;

import io.github.bulixengine.common.view.Scene3DWorlds;
import io.github.bulixengine.core.dom.node.DomWindow;
import io.github.bulixengine.core.scene3d.Raycaster3D;
import io.github.bulixengine.core.scene3d.Scene3DArena;
import io.github.bulixengine.core.scene3d.Scene3DWorld;
import io.github.bulixengine.extension.scene3d.Intersection;
import io.github.bulixengine.extension.scene3d.Object3D;
import io.github.bulixengine.extension.scene3d.Object3DEvent;
import io.github.bulixengine.extension.scene3d.Object3DListener;
import io.github.bulixengine.extension.scene3d.Scene;
import io.github.bulixengine.extension.scene3d.SceneNode;
import io.github.bulixengine.host.ErrorReport;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.EventListener;
import io.github.bulixengine.web.MouseEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 1 つの場面の物へイベントを配る。当たりは文書の当たり判定（{@link Scene3DWorlds#pick}。上に重なった 2D の要素が先）だけを使う。
 *
 * <p>泡立つ種類は、その種類の受け手が 1 つでもある間だけ {@code <scene-3d>} に置く capture のリスナーから配る（的の段では capture が先なので、
 * 物 → 場面 → 要素の順になる）。{@code pointerenter}・{@code pointerleave} は、ポインタが動いたとき（{@link #pointerAt}）と、フレームごと
 * （物やスクロールが動いてポインタの下に来る・外れる）に当て直す。静止した文書はフレームを組まないので、止まっている間は何もしない。</p>
 */
final class SceneEvents implements Scene3DWorlds.HoverWatch, EventListener {
    private static final String ENTER = "pointerenter", LEAVE = "pointerleave";

    private final Scene scene;
    private final Scene3DWorlds worlds;
    private final Scene3DWorld world;
    private final NodeHandles handles;
    /** 場面そのものの受け手。 */
    private final Listeners own;
    /** 種類ごとの受け手の数（0 の種類は持たない）。 */
    private final Map<String, Integer> counts = new HashMap<>();
    /** ポインタの下の物と、その祖先（内側から）。 */
    private List<NodeImpl> inside = List.of();

    SceneEvents(Scene scene, Scene3DWorlds worlds, Scene3DWorld world, NodeHandles handles, Listeners own) {
        this.scene = scene;
        this.worlds = worlds;
        this.world = world;
        this.handles = handles;
        this.own = own;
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

    void add(Listeners to, String type, Object3DListener listener) {
        Objects.requireNonNull(listener, "listener");
        if (!hover(type) && !bubbling(type)) throw new IllegalArgumentException("3D の物へは届かない種類: " + type);
        if (to.add(type, listener)) count(type, 1);
    }

    void remove(Listeners from, String type, Object3DListener listener) {
        if (from.remove(type, listener) && !scene.isDisposed()) count(type, -1);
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
            scene.getElement().removeEventListener(type, this, true);
        } else if (n == by) {
            scene.getElement().addEventListener(type, this, true);
        }
    }

    private boolean watching() { return counts.containsKey(ENTER) || counts.containsKey(LEAVE); }

    /** ノード {@code id} と子孫を捨てる前に、受け手を外す。 */
    void forget(int id) {
        NodeImpl h = handles.known(id);
        if (h != null && h.listeners != null) for (Listeners.Entry e : h.listeners.entries) remove(h.listeners, e.type(), e.listener());
        Scene3DArena a = world.arena();
        for (int c = a.firstChild(id); c != Scene3DArena.NULL_NODE; c = a.nextSibling(c)) forget(c);
    }

    private DomWindow window() { return (DomWindow) scene.getElement().getOwnerDocument().getDefaultView(); }

    /** ビューの点 {@code (x, y)} でこの場面の物に当たった所（無ければ null）。 */
    Raycaster3D.Hit hit(double x, double y) {
        Scene3DWorlds.Pick p = worlds.pick(x, y);
        return p == null || p.worldId() != world.worldId() ? null : p.hit();
    }

    // ---------------------------------------------------------------- 泡立つ種類

    @Override
    public void handleEvent(Event event) {
        if (!(event instanceof MouseEvent mouse) || event.getTarget() != scene.getElement() || scene.isDisposed()) return;
        if (event.getType().equals("click") && world.draggedCamera()) return; // カメラを回したドラッグの終わり
        Raycaster3D.Hit h = hit(mouse.getClientX(), mouse.getClientY());
        if (h == null) return;
        String type = event.getType();
        List<NodeImpl> path = new ArrayList<>();
        for (int n = h.node; n != Scene3DArena.NULL_NODE; n = world.arena().parentOf(n)) {
            NodeImpl on = handles.known(n);
            if (on != null && on.listeners != null) path.add(on);
        }
        Dispatch d = new Dispatch(type, handles.intersection(h), mouse);
        for (NodeImpl on : path) {
            d.at(on, on.listeners);
            if (d.stopped) return;
        }
        d.at(scene, own);
    }

    // ---------------------------------------------------------------- ポインタの下の物の出入り

    @Override
    public void pointerAt(double x, double y) {
        if (scene.isDisposed()) {
            worlds.unwatchHover(this);
            return;
        }
        hovered(hit(x, y));
    }

    @Override
    public void pointerLeft() {
        if (!scene.isDisposed()) hovered(null);
    }

    private void hovered(Raycaster3D.Hit h) {
        if (h == null ? inside.isEmpty() : !inside.isEmpty() && inside.getFirst() == handles.known(h.node) && chained()) return;
        List<NodeImpl> was = inside, now = new ArrayList<>();
        Intersection at = h == null ? null : handles.intersection(h);
        for (int n = h == null ? Scene3DArena.NULL_NODE : h.node; n != Scene3DArena.NULL_NODE; n = world.arena().parentOf(n)) now.add(handles.at(n));
        inside = now;
        for (NodeImpl n : was) if (!now.contains(n) && n.alive()) window().runCallback(() -> new Dispatch(LEAVE, n, null).at(n, n.listeners));
        for (NodeImpl n : now.reversed()) if (!was.contains(n) && n.alive()) window().runCallback(() -> new Dispatch(ENTER, n, at).at(n, n.listeners));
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

    /** 1 つのイベント。 */
    private final class Dispatch implements Object3DEvent {
        private final String type;
        private final Object3D target;
        private final Intersection hit;
        private final MouseEvent mouse;
        private SceneNode current;
        private boolean prevented;
        boolean stopped;

        Dispatch(String type, Intersection hit, MouseEvent mouse) {
            this.type = type;
            this.target = hit.object();
            this.hit = hit;
            this.mouse = mouse;
        }

        Dispatch(String type, Object3D target, Intersection hit) {
            this.type = type;
            this.target = target;
            this.hit = hit;
            this.mouse = null;
        }

        /** {@code node} の、この種類の受け手を足した順に呼ぶ（1 つが投げても続ける）。 */
        void at(SceneNode node, Listeners listeners) {
            if (listeners == null) return;
            current = node;
            for (Listeners.Entry e : listeners.entries) {
                if (!e.type().equals(type)) continue;
                try {
                    e.listener().handleEvent(this);
                } catch (Exception x) {
                    window().errors().report(ErrorReport.Source.EVENT_LISTENER, type, x);
                }
            }
            current = null;
        }

        @Override public String getType() { return type; }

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
