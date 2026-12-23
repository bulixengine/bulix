package io.github.bulixengine.common.view;

import io.github.bulixengine.core.dom.node.ChangeLedger;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.paint.scene.SceneHit;
import io.github.bulixengine.core.paint.scene.SceneLayer;
import io.github.bulixengine.core.scene3d.PanelNodes;
import io.github.bulixengine.core.scene3d.Raycaster3D;
import io.github.bulixengine.core.paint.scene.DisplayScene;
import io.github.bulixengine.core.scene3d.Scene3DSnapshot;
import io.github.bulixengine.core.scene3d.Scene3DSnapshots;
import io.github.bulixengine.core.scene3d.Scene3DWorld;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 1 つのビューの {@code <scene-3d>} の 3D ワールド（M4-4a で {@code UiView} から分けた部品。{@link EngineView#scene3d()}）。DOM の節の番号ごとに
 * 世界とレイキャスト（BVH を持つので使い回す）を持ち、子要素（{@code <mesh-3d>} など）の属性を世界へ写す。文書を捨てると全て捨てる。
 */
public final class Scene3DWorlds {
    /** ポインタの下の 3D の物が替わりうるときの知らせ先（物に {@code pointerenter} ほかの受け手がある場面だけが置く）。 */
    public interface HoverWatch {
        /** ポインタがビューの点 {@code (x, y)} にある（入力で動いたとき、とフレームごと）。 */
        void pointerAt(double x, double y);

        /** ポインタがビューの外へ出た。 */
        void pointerLeft();
    }

    private final ViewNodes view;
    /** ビューの変更台帳（世界の変化の唯一の入口）。 */
    private final ChangeLedger ledger;
    /** 文書の記述を世界へ写している間（このフレームの変更なので、次のフレームを頼まない）と、その間に変わったか。 */
    private boolean folding, folded;
    private final List<HoverWatch> watches = new ArrayList<>(1);
    private final Map<Long, Scene3DWorld> worlds = new ConcurrentHashMap<>();
    private final Map<Long, Raycaster3D> raycasters = new ConcurrentHashMap<>();
    /** 直近にフレームへ渡した写しの組（どのワールドも変わっていなければ同じ実体を返す）。 */
    private Scene3DSnapshots lastSnapshots = Scene3DSnapshots.EMPTY;
    /** 子要素の属性を 3D ワールドへ写す（全体を組むフレームは文書の全部、ほかは台帳が触れたシーンだけ）。 */
    private Scene3DDomSync sync = new Scene3DDomSync(this::getOrCreate, this::drop);

    Scene3DWorlds(ViewNodes view, ChangeLedger ledger) {
        this.view = view;
        this.ledger = ledger;
    }

    /** DOM の節の番号に紐づく 3D ワールド（未作成なら null）。 */
    public Scene3DWorld world(long nodeId) {
        return worlds.get(nodeId);
    }

    /** DOM の節の番号に紐づく 3D ワールドを取得または新規作成する。 */
    public Scene3DWorld getOrCreate(long nodeId) {
        return worlds.computeIfAbsent(nodeId, id -> {
            Scene3DWorld w = new Scene3DWorld(id);
            w.onChange(() -> changed(id));
            return w;
        });
    }

    private void changed(long nodeId) {
        if (folding) folded = true;
        else ledger.appendWorld(nodeId);
    }

    /** 要素 ID の {@code <scene-3d>} の 3D ワールドを取得または作成する（要素が無ければ null）。 */
    public Scene3DWorld byElementId(String elementId) {
        HtmlNode node = view.findNode(elementId);
        return node == null ? null : getOrCreate(node.nodeId());
    }

    /** 凍結した台帳に、シーン {@code scene} に層のある世界の変化があるか（描き直しが要る。見えない世界は次に見えるときに写す）。 */
    boolean changedOnScreen(DisplayScene scene) {
        if (scene == null) return false;
        for (int i = 0, n = ledger.frozenWorldCount(); i < n; i++) if (scene.layerByNodeId((int) ledger.frozenWorld(i)) != null) return true;
        return false;
    }

    // ------------------------------------------------------------------ ポインタの下の物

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
     * UI の画素 {@code (pixelX, pixelY)} にある {@code <scene-3d>} を通して、3D の最も近いメッシュを選ぶ（2D のヒットテストと同じ座標・同じ
     * 前後関係: 上に重なった 2D の要素があればそちらが先に当たり、3D は選ばれない）。
     * @return 当たりが無い（3D 以外・外れ）なら null。結果の {@link Pick#hit} はこの呼び出しごとの新しいオブジェクト
     */
    public Pick pick(double pixelX, double pixelY) {
        SceneHit r = view.hitTest(pixelX, pixelY);
        if (r == null || r.node() == null || !Scene3DDomSync.scene(r.node())) return null;
        long worldId = r.node().nodeId();
        Scene3DWorld world = worlds.get(worldId);
        SceneLayer l = r.layer();
        float iw = Math.max(0f, l.w - l.bL - l.bR - l.pL - l.pR); // 描く範囲は内容の箱（P6c。以前は余白を除かず、余白のある場面の当たりがずれた）
        float ih = Math.max(0f, l.h - l.bT - l.bB - l.pT - l.pB);
        if (world == null || iw <= 0f || ih <= 0f) return null;
        float lx = (float) (r.localX() - l.bL - l.pL);
        float ly = (float) (r.localY() - l.bT - l.pT);
        if (lx < 0f || lx > iw || ly < 0f || ly > ih) return null;
        Raycaster3D.Hit hit = new Raycaster3D.Hit();
        Raycaster3D rc = raycasters.computeIfAbsent(worldId, k -> new Raycaster3D());
        synchronized (rc) {
            if (!rc.pickScreen(world.snapshot(), lx, ly, Math.round(iw), Math.round(ih), hit)) return null;
        }
        return new Pick(worldId, r.baseId() + "_scene", hit);
    }

    /**
     * 当たった層が、マウスでカメラを回せる {@code <scene-3d>}（{@code data-orbit="true"} / {@code "1"}、または世界の
     * {@link Scene3DWorld#orbitControls()}）なら、その世界（M4-4b で {@code StandaloneView} から移した。回すのは {@code InputRouter}）。
     */
    public Scene3DWorld orbitTarget(SceneHit hit) {
        if (hit == null || hit.node() == null || !Scene3DDomSync.scene(hit.node())) return null;
        Scene3DWorld w = world(hit.node().nodeId()); // nodeId は int なので、long の口で引く（Map#get へ直接渡すと Integer になり当たらない）
        String orbit = hit.layer().values().attr("data-orbit");
        return w != null && ("true".equalsIgnoreCase(orbit) || "1".equals(orbit) || w.orbitControls()) ? w : null;
    }

    /** 組んだ板の大きさを世界へ写す（このフレームの変化なので、次のフレームを頼まない）。 */
    private void fitPanels(DisplayScene scene) {
        boolean was = folding;
        folding = true;
        try {
            for (Scene3DWorld w : worlds.values()) {
                PanelNodes panels = w.panels();
                for (int i = 0, n = panels.count(); i < n; i++) {
                    SceneLayer l = scene.layerByNodeId(panels.number(i));
                    panels.fit(i, l == null ? 0f : l.w, l == null ? 0f : l.h);
                }
            }
        } finally {
            folding = was;
        }
    }

    /**
     * このフレームの 3D ワールドの不変の写しの組（M4-5b。論理の側で、フレームを組むときに呼ぶ）。カメラの縦横比は写しに入れず、読み手
     * （描画器と {@link #pick}）が描く範囲の縦横比で行列を作る。どのワールドの写しも前と同じなら、前と同じ組を返す。
     */
    public Scene3DSnapshots snapshots(DisplayScene scene) {
        if (worlds.isEmpty()) return lastSnapshots = Scene3DSnapshots.EMPTY;
        fitPanels(scene);
        Scene3DSnapshot[] now = new Scene3DSnapshot[worlds.size()];
        int n = 0;
        for (Scene3DWorld w : worlds.values()) if (n < now.length) now[n++] = w.snapshot();
        Scene3DSnapshots prev = lastSnapshots;
        boolean same = prev.size() == n;
        for (int i = 0; same && i < n; i++) same = prev.get(now[i].worldId()) == now[i];
        if (!same) lastSnapshots = Scene3DSnapshots.of(n == now.length ? now : java.util.Arrays.copyOf(now, n));
        return lastSnapshots;
    }

    /** 直近のフレームの写しの組（無ければ空）。 */
    Scene3DSnapshots shown() { return lastSnapshots; }

    /** {@link #pick} の結果: どの {@code <scene-3d>}（世界の nodeId・表示項目の id）の、どのメッシュに当たったか。 */
    public record Pick(long worldId, String itemId, Raycaster3D.Hit hit) {
    }

    /**
     * 3D の記述（子要素の属性・束縛）を世界へ写す: {@code full}（全体を組むフレーム）は台帳を読まずに最初から、ほかは凍結した変更台帳が触れた
     * シーンだけ。写しの後で初めて変わった世界があったかを返す（このフレームで描き直す）。毎フレーム通るので確保しない。
     */
    boolean sync(HtmlNode root, boolean full) {
        folding = true;
        folded = false;
        try {
            if (full) sync.syncAll(root);
            else sync.syncChanges(root, ledger);
        } finally {
            folding = false;
        }
        return folded;
    }

    /** {@code <scene-3d>} が文書から外れた: その世界とレイキャストを捨てる（次の写しの組から消える）。 */
    private void drop(long nodeId) {
        Scene3DWorld gone = worlds.remove(nodeId);
        if (gone != null) gone.close();
        raycasters.remove(nodeId);
    }

    /** 文書を捨てた: 世界・レイキャスト・写しの記憶を全て捨てる。 */
    void clear() {
        for (Scene3DWorld w : worlds.values()) w.close();
        worlds.clear();
        watches.clear();
        lastSnapshots = Scene3DSnapshots.EMPTY;
        raycasters.clear();
        sync = new Scene3DDomSync(this::getOrCreate, this::drop);
    }
}
