package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.paint.scene.SceneHit;
import com.nishiyu.enderframelib.core.paint.scene.SceneLayer;
import com.nishiyu.enderframelib.core.scene3d.Raycaster3D;
import com.nishiyu.enderframelib.core.scene3d.Scene3DTags;
import com.nishiyu.enderframelib.core.scene3d.Scene3DWorld;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 1 つのビューの {@code <scene-3d>} の 3D ワールド（M4-4a で {@code UiView} から分けた部品。{@link EngineView#scene3d()}）。DOM の節の番号ごとに
 * 世界とレイキャスト（BVH を持つので使い回す）を持ち、子要素（{@code <mesh-3d>} など）の属性を世界へ写す。文書を捨てると全て捨てる。
 */
public final class Scene3DWorlds {
    private final EngineView view;
    private final Map<Long, Scene3DWorld> worlds = new ConcurrentHashMap<>();
    private final Map<Long, Raycaster3D> raycasters = new ConcurrentHashMap<>();
    /** 子要素の属性を 3D ワールドへ写す（文書を入れたときと、再スタイル・再レイアウトを伴うフレームで走る）。 */
    private Scene3DDomSync sync = new Scene3DDomSync(this::getOrCreate);

    Scene3DWorlds(EngineView view) {
        this.view = view;
    }

    /** DOM の節の番号に紐づく 3D ワールド（未作成なら null）。 */
    public Scene3DWorld world(long nodeId) {
        return worlds.get(nodeId);
    }

    /** DOM の節の番号に紐づく 3D ワールドを取得または新規作成する。 */
    public Scene3DWorld getOrCreate(long nodeId) {
        return worlds.computeIfAbsent(nodeId, Scene3DWorld::new);
    }

    /** 要素 ID の {@code <scene-3d>} の 3D ワールドを取得または作成する（要素が無ければ null）。 */
    public Scene3DWorld byElementId(String elementId) {
        HtmlNode node = view.findNode(elementId);
        return node == null ? null : getOrCreate(node.nodeId());
    }

    /** 表示中の全 3D ワールドの変更回数の合計（{@link Scene3DWorld#changeCount()}）。増えていれば 3D の見た目が変わった。 */
    public long changeSignature() {
        if (worlds.isEmpty()) return 0L;
        long sum = 0;
        for (Scene3DWorld w : worlds.values()) sum += w.changeCount();
        return sum;
    }

    /**
     * UI の画素 {@code (pixelX, pixelY)} にある {@code <scene-3d>} を通して、3D の最も近いメッシュを選ぶ（2D のヒットテストと同じ座標・同じ
     * 前後関係: 上に重なった 2D の要素があればそちらが先に当たり、3D は選ばれない）。
     * @return 当たりが無い（3D 以外・外れ）なら null。結果の {@link Pick#hit} はこの呼び出しごとの新しいオブジェクト
     */
    public Pick pick(double pixelX, double pixelY) {
        SceneHit r = view.hitTest(pixelX, pixelY);
        if (r == null || r.node() == null || !Scene3DTags.isScene(r.node().tag)) return null;
        long worldId = r.node().nodeId();
        Scene3DWorld world = worlds.get(worldId);
        SceneLayer l = r.layer();
        float iw = Math.max(0f, l.w - l.bL - l.bR);
        float ih = Math.max(0f, l.h - l.bT - l.bB);
        if (world == null || iw <= 0f || ih <= 0f) return null;
        float lx = (float) (r.localX() - l.bL);
        float ly = (float) (r.localY() - l.bT);
        if (lx < 0f || lx > iw || ly < 0f || ly > ih) return null;
        Raycaster3D.Hit hit = new Raycaster3D.Hit();
        Raycaster3D rc = raycasters.computeIfAbsent(worldId, k -> new Raycaster3D());
        synchronized (rc) {
            if (!rc.pickScreen(world, lx, ly, Math.round(iw), Math.round(ih), hit)) return null;
        }
        return new Pick(worldId, r.baseId() + "_scene", hit);
    }

    /**
     * 当たった層が、マウスでカメラを回せる {@code <scene-3d>}（{@code data-orbit="true"} / {@code "1"}、または世界の
     * {@link Scene3DWorld#orbitControls()}）なら、その世界（M4-4b で {@code StandaloneView} から移した。回すのは {@link InputRouter}）。
     */
    public Scene3DWorld orbitTarget(SceneHit hit) {
        if (hit == null || hit.node() == null || !Scene3DTags.isScene(hit.node().tag)) return null;
        Scene3DWorld w = world(hit.node().nodeId()); // nodeId は int なので、long の口で引く（Map#get へ直接渡すと Integer になり当たらない）
        String orbit = hit.layer().values().attr("data-orbit");
        return w != null && ("true".equalsIgnoreCase(orbit) || "1".equals(orbit) || w.orbitControls()) ? w : null;
    }

    /** {@link #pick} の結果: どの {@code <scene-3d>}（世界の nodeId・表示項目の id）の、どのメッシュに当たったか。 */
    public record Pick(long worldId, String itemId, Raycaster3D.Hit hit) {
    }

    /** 3D の記述（子要素の属性・束縛）を世界へ写す。 */
    void sync(HtmlNode root) {
        sync.sync(root);
    }

    /** 文書を捨てた: 世界・レイキャスト・写しの記憶を全て捨てる。 */
    void clear() {
        worlds.clear();
        raycasters.clear();
        sync = new Scene3DDomSync(this::getOrCreate);
    }
}
