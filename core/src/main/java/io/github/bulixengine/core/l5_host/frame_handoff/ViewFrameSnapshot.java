package io.github.bulixengine.core.l5_host.frame_handoff;

import io.github.bulixengine.api.frame.WindowRegion;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.ExcludedNodes;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.SceneDamage;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHitTest;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneQuery;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.VisibleBounds;
import io.github.bulixengine.core.l5_host.host_media.AppRegions;
import io.github.bulixengine.core.l5_host.host_media.NodeHandle;
import io.github.bulixengine.api.frame.ElementHandle;
import io.github.bulixengine.api.frame.FrameSnapshot;
import io.github.bulixengine.api.frame.HitResult;
import io.github.bulixengine.api.dom.DOMRect;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;

/**
 * 公開の {@link FrameSnapshot} の実装（計画書 §2.5 の BX-362）: 確定した・描いたフレーム {@link RenderFrame} を包む。問いはフレームの
 * シーンと変形の木だけを読み（当たり判定 {@link SceneHitTest}・位置 {@link SceneQuery}。描画と同じ変形・切り抜き・重なりの順）、DOM は
 * 読まない（ハンドルの節は不透明な参照として層の節と {@code ==} で照らすだけ）。費用は問いごとに道の深さ × 道の上のチャンクの数で、
 * フレームごとの全節の写しや索引は作らない。
 *
 * <p>作るのは {@code EngineSurface}: 確定したフレームは問われたときに包み、描いたフレームは描き終えたときに描き直した範囲を写して包む
 * （描画器の範囲は次の準備で書き換わる使い回しの値なので、ここで写す）。</p>
 */
@ApiStatus.Internal
public final class ViewFrameSnapshot implements FrameSnapshot {

    private final Object view;
    private final RenderFrame frame;
    /** 描き直した範囲（{x0, y0, x1, y1} の並び。null はビュー全体）。 */
    private final float[] damage;
    private final SceneHitTest.Context hits;

    private ViewFrameSnapshot(Object view, RenderFrame frame, float[] damage) {
        this.view = view;
        this.frame = frame;
        this.damage = damage;
        this.hits = frame.scene() != null ? frame.hitContext() : null;
    }

    /** 確定したフレームの写し（まだ描いていないので、描き直す範囲はビュー全体）。 */
    static ViewFrameSnapshot committed(Object view, RenderFrame frame) {
        return new ViewFrameSnapshot(view, frame, null);
    }

    /** 描き終えた準備 {@code p} の写し（描いた時刻の値と、描き直した範囲）。 */
    public static ViewFrameSnapshot drawn(Object view, PreparedFrame p) {
        float[] d;
        SceneDamage.Rects r = p.damage();
        if (!p.needsRepaint()) {
            d = new float[0];
        } else if (r == null || r.full()) {
            d = null;
        } else {
            d = new float[r.size() * 4];
            for (int i = 0; i < r.size(); i++) {
                d[i * 4] = r.x0(i);
                d[i * 4 + 1] = r.y0(i);
                d[i * 4 + 2] = r.x1(i);
                d[i * 4 + 3] = r.y1(i);
            }
        }
        return new ViewFrameSnapshot(view, p.frame(), d);
    }

    /** 包んだフレーム（描画の側が描く値）。 */
    public RenderFrame frame() {
        return frame;
    }

    /** 受け取ったフレーム {@code frame} がビュー {@code owner} のものであることを確かめて返す（他のビューのものは {@code IllegalArgumentException}）。 */
    public static ViewFrameSnapshot owned(Object owner, io.github.bulixengine.api.frame.FrameSnapshot frame) {
        java.util.Objects.requireNonNull(frame, "frame");
        if (!(frame instanceof ViewFrameSnapshot s) || s.view != owner) throw new IllegalArgumentException("他のビューのフレーム");
        return s;
    }

    @Override public long frameNumber() { return frame.number(); }
    @Override public long documentGeneration() { return frame.document(); }
    @Override public double timeMs() { return frame.nowMs(); }

    @Override
    public List<DOMRect> damage() {
        if (damage == null) {
            PropertyTrees t = trees();
            return List.of(new DOMRect(0, 0, t != null ? t.viewportW() : 0, t != null ? t.viewportH() : 0));
        }
        List<DOMRect> out = new ArrayList<>(damage.length / 4);
        for (int i = 0; i < damage.length; i += 4) out.add(new DOMRect(damage[i], damage[i + 1], damage[i + 2] - damage[i], damage[i + 3] - damage[i + 1]));
        return List.copyOf(out);
    }

    @Override
    public Optional<DOMRect> bounds(ElementHandle element) {
        List<SceneLocation> path = pathOf(element);
        return path.isEmpty() ? Optional.empty() : rect(SceneQuery.bounds(scene(), trees(), path));
    }

    @Override
    public Optional<DOMRect> visibleBounds(ElementHandle element) {
        List<SceneLocation> path = pathOf(element);
        return path.isEmpty() ? Optional.empty() : rect(VisibleBounds.of(scene(), trees(), frame.scene().scene3d(), path, null));
    }

    private static Optional<DOMRect> rect(float[] r) {
        return r == null ? Optional.empty() : Optional.of(new DOMRect(r[0], r[1], r[2], r[3]));
    }

    /** 要素の、シーンの道（根から順。このフレームに無い・表示されていなければ空）。 */
    private List<SceneLocation> pathOf(ElementHandle element) {
        HtmlNode node = mine(element);
        if (node == null) return List.of();
        List<SceneLocation> path = SceneQuery.pathTo(scene(), trees(), ((NodeHandle) element).number(), node);
        return path.isEmpty() || path.get(path.size() - 1).displayNone() ? List.of() : path;
    }

    /**
     * 要素のハンドル {@code handles} の節（公開の {@code View#render} の描かない要素。BX-365B）。他のビューのハンドルは
     * {@code IllegalArgumentException}、前の世代のハンドルと、このフレームに居ない要素のハンドルは無視する（節の番号は外した要素のものを
     * 使い回すので、番号だけでなく節の実体で照らす。BX-374）。無ければ null。
     */
    public ExcludedNodes excluded(java.util.Collection<? extends ElementHandle> handles) {
        java.util.Objects.requireNonNull(handles, "hidden");
        if (handles.isEmpty()) return null;
        int[] ids = new int[handles.size()];
        int n = 0;
        for (ElementHandle e : handles) {
            if (!(e instanceof NodeHandle h) || h.view() != view) throw new IllegalArgumentException("他のビューの要素のハンドル");
            HtmlNode node = mine(h);
            if (node != null && !SceneQuery.pathTo(scene(), trees(), h.number(), node).isEmpty()) ids[n++] = h.number();
        }
        return ExcludedNodes.of(java.util.Arrays.copyOf(ids, n));
    }

    @Override
    public Optional<HitResult> hitTest(double x, double y) {
        if (hits == null) return Optional.empty();
        SceneHit h = SceneHitTest.hitTest(scene(), hits, x, y);
        NodeHandle owner = h != null ? ownerOf(h.layer()) : null;
        return owner == null ? Optional.empty() : Optional.of(new HitResult(owner, h.localX(), h.localY(), interaction(h)));
    }

    @Override
    public WindowRegion regionAt(double x, double y) {
        return AppRegions.regionAt(frame, null, x, y);
    }

    @Override
    public Optional<HitResult> localCoords(ElementHandle element, double x, double y) {
        HtmlNode node = mine(element);
        if (node == null) return Optional.empty();
        SceneHit h = SceneHitTest.localCoords(scene(), hits, node, ((NodeHandle) element).number(), x, y);
        return h == null ? Optional.empty() : Optional.of(new HitResult(element, h.localX(), h.localY(), interaction(h)));
    }

    @Override
    public List<HitResult> scrollContainersAt(double x, double y) {
        if (hits == null) return List.of();
        List<HitResult> out = new ArrayList<>(2);
        for (SceneHit h : SceneHitTest.scrollContainersAt(scene(), hits, x, y)) {
            SceneLayer l = h.layer();
            NodeHandle owner = l.def().role() == ElementRole.DOCUMENT ? viewportElement() : ownerOf(l);
            if (owner != null) out.add(new HitResult(owner, h.localX(), h.localY(), interaction(h)));
        }
        return List.copyOf(out);
    }

    // ---- 要素とハンドル ----

    private DisplayScene scene() {
        return frame.scene().scene();
    }

    private PropertyTrees trees() {
        return frame.scene() != null ? frame.scene().properties() : null;
    }

    /** このビュー・この文書の世代のハンドルなら、その節（不透明な参照。捨てられていれば null）。他のハンドル・シーンが無ければ null。 */
    private HtmlNode mine(ElementHandle element) {
        if (!(element instanceof NodeHandle h) || h.view() != view || h.documentGeneration() != frame.document() || frame.scene() == null) return null;
        return h.node();
    }

    /** 層が要素を描くか（文字・使い捨ての節・匿名の箱・文書の根でなく、番号を持つ）。 */
    private static boolean elementLayer(SceneLayer l) {
        return !l.anonymous() && !l.isText() && !l.source().virtualNode() && l.nodeId() > 0 && l.def().role() != ElementRole.DOCUMENT;
    }

    /**
     * 当たった層 {@code l} の要素（DOM の事象の対象と同じ）のハンドル。要素の層ならその要素、生成した箱（疑似要素とその文字）の層は箱が写した
     * 持ち主の要素と番号、文字の節・使い捨ての節の層はシーンの道を遡った最も近い要素の層（文字の層は持ち主の要素の層の子に置かれる）。
     */
    private NodeHandle ownerOf(SceneLayer l) {
        if (elementLayer(l)) return handle(l.node(), l.nodeId());
        if (l.node() == null) {
            int owner = l.source().elementNumber();
            return owner > 0 ? handle(l.source().element(), owner) : null;
        }
        List<SceneLocation> path = SceneQuery.pathTo(scene(), trees(), l.nodeId(), l.node());
        for (int i = path.size() - 2; i >= 0; i--) {
            SceneLayer a = path.get(i).layer();
            if (elementLayer(a)) return handle(a.node(), a.nodeId());
        }
        return null;
    }

    /**
     * 当たり {@code h} の対話の種別: スクロールバーか、当たった層とシーンの道の祖先のうち最も近い押せる・編集できる要素の種類（文字・疑似要素は
     * 持ち主の要素から遡る。{@code button} の中の {@code span} は押せる）。
     */
    private HitResult.Interaction interaction(SceneHit h) {
        if (h.isScrollbar()) return HitResult.Interaction.SCROLLBAR;
        SceneLayer l = h.layer();
        HitResult.Interaction k = kindOf(l);
        if (k != null) return k;
        HtmlNode node = l.source().element();
        int number = l.source().elementNumber();
        if (node == null || number <= 0) return HitResult.Interaction.NONE;
        List<SceneLocation> path = SceneQuery.pathTo(scene(), trees(), number, node);
        for (int i = path.size() - 1; i >= 0; i--) {
            k = kindOf(path.get(i).layer());
            if (k != null) {
                if (k == HitResult.Interaction.EDIT && isContentEditableFalse(path.get(i).layer())) continue;
                return k;
            }
            if (isContentEditableFalse(path.get(i).layer())) return HitResult.Interaction.NONE;
        }
        return HitResult.Interaction.NONE;
    }

    /** 要素の層の種類の対話（押せる・編集できる。ほかは null）。 */
    private static HitResult.Interaction kindOf(SceneLayer l) {
        if (!elementLayer(l)) return null;
        if (l.def().textEntry() || isContentEditableOn(l)) return HitResult.Interaction.EDIT;
        ElementRole r = l.def().role();
        if (l.def().formControl() || r == ElementRole.LINK || r == ElementRole.BUTTON || r == ElementRole.SELECT || r == ElementRole.SUMMARY
                || r == ElementRole.LABEL) {
            return HitResult.Interaction.ACTIVATE;
        }
        return null;
    }

    private static boolean isContentEditableOn(SceneLayer l) {
        String ce = l.values().attr("contenteditable");
        if (ce == null) return false;
        String lower = ce.toLowerCase(java.util.Locale.ROOT);
        return lower.isEmpty() || lower.equals("true") || lower.equals("plaintext-only");
    }

    private static boolean isContentEditableFalse(SceneLayer l) {
        String ce = l.values().attr("contenteditable");
        return ce != null && ce.equalsIgnoreCase("false");
    }

    /** ビューポートのスクロールの的（文書の根の要素。CSSOM View の {@code scrollingElement}）。 */
    private NodeHandle viewportElement() {
        for (SceneChunk c : scene().root.children.chunks) {
            for (SceneLayer l : c.readLayers(false)) {
                if (l.def().role() == ElementRole.HTML && elementLayer(l)) return handle(l.node(), l.nodeId());
            }
        }
        return null;
    }

    private NodeHandle handle(HtmlNode node, int number) {
        return new NodeHandle(view, frame.document(), number, node);
    }
}
