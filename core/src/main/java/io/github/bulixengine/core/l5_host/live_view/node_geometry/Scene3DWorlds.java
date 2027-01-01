package io.github.bulixengine.core.l5_host.live_view.node_geometry;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.PanelNodes;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Raycaster3D;
import io.github.bulixengine.core.l1_base.scene3d.Scene3DSnapshots;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * ビューの今の文書の 3D の世界と、それを映す窓（{@code <viewport-3d>}。{@link SceneViewport}）の対応（{@code EngineView#scene3d()}）。世界は Java が作り、
 * 捨てるか文書を替えるまで生きる。窓は要素が持ち、ここには弱い参照だけを置く（手放した要素の窓は自然に消える）。論理の側だけが触る。
 *
 * <p>世界の変化は、その世界を映して文書につながっている窓の番号で変更台帳へ書く。フレームには窓ごとの写しを渡し、同じ世界の窓どうしは世界の写しを
 * 分け合う。</p>
 */
public final class Scene3DWorlds {
    /** ポインタの下の 3D の物が替わりうるときの知らせ先（物に {@code pointerenter} ほかの受け手がある場面だけが置く）。 */
    public interface HoverWatch {
        /** ポインタがビューの点 {@code (x, y)} にある（入力で動いたとき、とフレームごと）。 */
        void pointerAt(double x, double y);

        /** ポインタがビューの外へ出た。 */
        void pointerLeft();
    }

    /** 公開の場面の中身（{@link Scene3DWorld#facade}）が引き受けること。 */
    public interface PanelOwner {
        /** 要素が文書から外れた板のノード {@code node} を捨てる（{@code Object3D#dispose} と同じ手順で、受け手・子孫・子孫の板の要素も）。 */
        void disposePanel(int node);
    }

    private final ViewNodes view;
    /** 世界の番号の出所（{@code ViewSettings#ids}）。 */
    private final AtomicInteger ids;
    /** ビューの変更台帳（世界の変化の唯一の入口）。 */
    private final ChangeLedger ledger;
    /** フレームの写しを取っている間（組んだ板の大きさなど、その間の変化はこのフレームに入るので、次のフレームを頼まない）。 */
    private boolean folding;
    private final List<HoverWatch> watches = new ArrayList<>(1);
    /** 生きている世界（利用者の取っ手も映す窓も無くなった世界は、自然に消える）。 */
    private final Set<Scene3DWorld> worlds = Collections.newSetFromMap(new WeakHashMap<>());
    /** 世界を映したことのある窓（登録した順）。 */
    private final List<WeakReference<SceneViewport>> viewports = new ArrayList<>(1);
    /** 今配っているポインタのイベントが通った窓の番号（板の外なら 0）。 */
    private long through;
    /** 直近にフレームへ渡した写しの組（どの窓も変わっていなければ同じ実体を返す）と、それに入力元の窓を添えたもの。 */
    private Scene3DSnapshots lastSnapshots = Scene3DSnapshots.EMPTY, shown = Scene3DSnapshots.EMPTY;

    public Scene3DWorlds(ViewNodes view, AtomicInteger ids, ChangeLedger ledger) {
        this.view = view;
        this.ids = ids;
        this.ledger = ledger;
    }

    // ------------------------------------------------------------------ 世界と窓

    /** 新しい世界（番号は、文書が替わってもこのビューの中で 1 度だけ使う。描画器は形をこの番号で覚える）。 */
    public Scene3DWorld createWorld() {
        Scene3DWorld w = new Scene3DWorld(ids.getAndIncrement());
        w.onChange(() -> changed(w));
        worlds.add(w);
        return w;
    }

    /** 世界 {@code world} を終える: 映している窓は何も映さなくなる。 */
    public void close(Scene3DWorld world) {
        if (world.isClosed()) return;
        forEachViewport(v -> {
            if (v.state().world() == world) show(v, null);
        });
        worlds.remove(world);
        world.close();
    }

    /** 要素 {@code element} の窓（同じ要素にはいつも同じ実体）。3D の窓の要素でなければ null。 */
    public SceneViewport viewport(HtmlNode element) {
        if (element == null || !element.is(ElementRole.SCENE)) return null;
        if (element.attachment() instanceof SceneViewport v && v.view == view) return v;
        SceneViewport v = new SceneViewport(view, element);
        element.attachment(v);
        return v;
    }

    /**
     * 窓 {@code v} に世界 {@code world}（null なら何も）を映す。窓が値の変化をここへ知らせるのは、世界を映している間だけ（何も映さない窓の値は絵に出ない。
     * 文書が終わると世界も終わるので、要素が残っても、窓からここへは届かない）。
     */
    public void show(SceneViewport v, Scene3DWorld world) {
        if (world != null && !worlds.contains(world)) throw new IllegalArgumentException("別のビューの世界");
        v.state().onChange(world == null ? () -> { } : () -> announce(v));
        v.state().show(world);
        boolean known = false;
        for (WeakReference<SceneViewport> r : viewports) known |= r.get() == v;
        if (!known) viewports.add(new WeakReference<>(v));
        announce(v);
    }

    /** 世界を映したことのある窓を、登録した順に渡す（文書から外れている窓も）。 */
    public void forEachViewport(Consumer<SceneViewport> action) {
        for (int i = 0; i < viewports.size(); i++) {
            SceneViewport v = viewports.get(i).get();
            if (v != null) action.accept(v);
            else viewports.remove(i--);
        }
    }

    /** 要素 {@code e} が今の文書につながっているか。 */
    private boolean connected(HtmlNode e) {
        while (e.parent() != null) e = e.parent();
        return e == view.rootNode();
    }

    /** 要素 {@code e} が 3D の板の中にあるか。 */
    private static boolean insidePanel(HtmlNode e) {
        while (e != null && !e.is(ElementRole.SCENE_PANEL)) e = e.parent();
        return e != null;
    }

    /** 窓 {@code v} の要素が、今の文書につながっていればその節の番号（いなければ 0）。 */
    private int numberOf(SceneViewport v) { return connected(v.element()) ? v.element().nodeId() : 0; }

    private void changed(Scene3DWorld world) {
        if (!folding) forEachViewport(v -> {
            if (v.state().world() == world) announce(v);
        });
    }

    private void announce(SceneViewport v) {
        int number = folding ? 0 : numberOf(v);
        if (number != 0) ledger.appendViewport(number);
    }

    /** 凍結した台帳に、シーン {@code scene} に層のある窓の変化があるか（描き直しが要る。見えない窓は次に見えるときに写す）。 */
    public boolean changedOnScreen(DisplayScene scene) {
        if (scene == null) return false;
        for (int i = 0, n = ledger.frozenViewportCount(); i < n; i++) if (scene.layerByNodeId((int) ledger.frozenViewport(i)) != null) return true;
        return false;
    }

    // ------------------------------------------------------------------ 入力

    public void watchHover(HoverWatch watch) { watches.add(watch); }

    public void unwatchHover(HoverWatch watch) { watches.remove(watch); }

    /** 入力の振り分けが、ポインタの今の位置を知らせる。 */
    public void pointerAt(double x, double y) {
        for (int i = watches.size() - 1; i >= 0; i--) if (i < watches.size()) watches.get(i).pointerAt(x, y); // 受け手が自分やほかを外すことがある
    }

    public void pointerLeft() {
        for (int i = watches.size() - 1; i >= 0; i--) if (i < watches.size()) watches.get(i).pointerLeft();
    }

    /**
     * 当たり {@code hit} のイベントを配り始める: 板の中へ窓を通って届いた当たりなら、配り終える（{@link #leave}）まで、板の中の位置はその窓で写す。
     * {@code pressed} なら配り終えた後も、次の押下までその板の世界の入力元にする（文字の選択・スクロールバー・IME の候補の位置・一覧）。
     */
    public void enter(SceneHit hit, boolean pressed) {
        long via = hit == null ? 0L : hit.viewport();
        ViewportSnapshot v = via == 0L ? null : lastSnapshots.get(via);
        if (v == null) {
            leave();
            return;
        }
        if (pressed) forEachViewport(o -> {
            if (o.state().id() == via && o.state().world() != null) o.state().world().inputViewport(via);
        });
        through = via;
        shown = null;
    }

    public void leave() {
        if (through == 0L) return;
        through = 0L;
        shown = null;
    }

    /**
     * UI の画素 {@code (pixelX, pixelY)} にある窓を通して、3D の最も近いメッシュを選ぶ（2D のヒットテストと同じ座標・同じ前後関係: 上に重なった 2D の
     * 要素があればそちらが先に当たり、3D は選ばれない）。
     * @return 当たりが無い（3D 以外・外れ）なら null。結果の {@link Pick#hit} はこの呼び出しごとの新しいオブジェクト
     */
    public Pick pick(double pixelX, double pixelY) {
        SceneHit r = view.hitTest(pixelX, pixelY);
        if (r == null || r.node() == null || !(r.node().attachment() instanceof SceneViewport v) || v.view != view) return null;
        Scene3DWorld world = v.state().world();
        SceneLayer l = r.layer();
        float iw = Math.max(0f, l.w - l.bL() - l.bR() - l.pL() - l.pR()); // 描く範囲は内容の箱
        float ih = Math.max(0f, l.h - l.bT() - l.bB() - l.pT() - l.pB());
        if (world == null || iw <= 0f || ih <= 0f) return null;
        float lx = (float) (r.localX() - l.bL() - l.pL());
        float ly = (float) (r.localY() - l.bT() - l.pT());
        if (lx < 0f || lx > iw || ly < 0f || ly > ih) return null;
        Raycaster3D.Hit hit = new Raycaster3D.Hit();
        return world.caster().pickScreen(v.state().snapshot(), lx, ly, Math.round(iw), Math.round(ih), hit) ? new Pick(v, hit) : null;
    }

    /** {@link #pick} の結果: どの窓を通して、どのメッシュに当たったか。 */
    public record Pick(SceneViewport viewport, Raycaster3D.Hit hit) { }

    /** 当たった層が、ドラッグでカメラを回せる窓なら、その窓（回すのは {@code InputRouter}）。 */
    public ViewportState orbitTarget(SceneHit hit) {
        if (hit == null || hit.node() == null || !(hit.node().attachment() instanceof SceneViewport v) || v.view != view) return null;
        return v.state().orbitControls() && v.state().world() != null ? v.state() : null;
    }

    // ------------------------------------------------------------------ フレーム

    /** 文書から外した要素の板を捨てる（ビューがフレームの再スタイルの前に呼ぶ。中の板の要素も文書から外すので、組んだ後には捨てない）。 */
    public void dropDetachedPanels() {
        if (worlds.isEmpty()) return;
        for (Scene3DWorld w : List.copyOf(worlds)) {
            PanelNodes panels = w.panels();
            for (int i = 0; i < panels.count(); ) {
                if (connected((HtmlNode) panels.element(i))) i++;
                else if (panels.isAlive(i) && w.facade() instanceof PanelOwner o) {
                    o.disposePanel(panels.node(i)); // ほかの板も一緒に消えることがある
                    i = 0;
                } else panels.remove(panels.number(i));
            }
        }
    }

    /** 組んだ板の大きさを世界へ写す（外した要素の板は層が無いので、大きさ 0 で絵から消え、次のフレームの頭で捨てる）。 */
    private void fitPanels(DisplayScene scene) {
        for (Scene3DWorld w : worlds) {
            PanelNodes panels = w.panels();
            for (int i = panels.count() - 1; i >= 0; i--) {
                SceneLayer l = scene.layerByNodeId(panels.number(i));
                panels.fit(i, l == null ? 0f : l.w, l == null ? 0f : l.h);
            }
        }
    }

    /**
     * このフレームの窓の不変の写しの組（論理の側で、フレームを組むときに呼ぶ）。カメラの縦横比は写しに入れず、読み手（描画器と {@link #pick}）が
     * 描く範囲の縦横比で行列を作る。どの窓の写しも前と同じなら、前と同じ組を返す。
     */
    public Scene3DSnapshots snapshots(DisplayScene scene) {
        if (worlds.isEmpty() && lastSnapshots.size() == 0) return lastSnapshots;
        folding = true;
        try {
            fitPanels(scene);
            return lastSnapshots = fold();
        } finally {
            folding = false;
        }
    }

    private Scene3DSnapshots fold() {
        ViewportSnapshot[] now = new ViewportSnapshot[viewports.size()];
        int n = 0;
        for (int i = 0; i < viewports.size(); i++) {
            SceneViewport v = viewports.get(i).get();
            if (v == null) continue;
            int number = numberOf(v);
            v.state().connect(number, !insidePanel(v.element()));
            ViewportSnapshot s = number == 0 ? null : v.state().snapshot();
            if (s != null) now[n++] = s;
        }
        Scene3DSnapshots prev = lastSnapshots;
        boolean same = prev.size() == n;
        for (int i = 0; same && i < n; i++) same = prev.at(i) == now[i];
        if (same) return prev;
        shown = null;
        return Scene3DSnapshots.of(n == now.length ? now : java.util.Arrays.copyOf(now, n));
    }

    /** 直近のフレームの写しの組（無ければ空）。板の中の位置を写す窓（今のイベントの窓、次に押下の窓）を添える。 */
    public Scene3DSnapshots shown() {
        if (shown != null) return shown;
        long[] via = {through};
        for (int i = 0; i < lastSnapshots.size(); i++) {
            long input = inputViewport(lastSnapshots.at(i).world().worldId());
            if (input == 0L) continue;
            via = java.util.Arrays.copyOf(via, via.length + 1);
            via[via.length - 1] = input;
        }
        return shown = lastSnapshots.through(via);
    }

    private long inputViewport(long worldId) {
        for (Scene3DWorld w : worlds) if (w.worldId() == worldId) return w.inputViewport();
        return 0L;
    }

    /** 文書の寿命が終わった: 世界を全て終える（映している窓は何も映さなくなる）。 */
    public void close() {
        try (OwnedResources all = new OwnedResources()) { // 1 つが閉じられなくても残りを閉じる
            for (Scene3DWorld w : worlds) all.own(() -> close(w));
        }
    }
}
