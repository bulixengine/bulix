package io.github.bulixengine.core.l5_host.scene3d_api.scene_nodes;

import io.github.bulixengine.core.l5_host.scene3d_api.scene_assets.SceneAssets;
import io.github.bulixengine.extension.scene3d.Object3D;
import io.github.bulixengine.extension.scene3d.Object3DListener;
import io.github.bulixengine.extension.scene3d.Scene;
import java.util.List;

/**
 * 物の取っ手（{@link NodeImpl}）が、生きている場面の中身（{@code SceneParts}。{@code Scene3DWorld#facade}）へ頼むこと。番号はどれも世界のノードの番号
 * （{@code NULL_NODE} は場面そのもの）。
 */
public interface NodeHost {
    Scene scene();

    SceneAssets assets();

    /** 捨てたノードに付いていた板の、形・材質・要素を捨てる。 */
    void dropPanels();

    /** 板の中身の要素（文書の節の番号 {@code number}）。 */
    io.github.bulixengine.web.Element panelElement(int number);

    /** 生きているノード {@code id} の取っ手。 */
    Object3D at(int id);

    void attach(Object3D child, int parent);

    void detach(Object3D child, int parent);

    List<Object3D> children(int parent);

    /** {@code root} の子孫で、名前が {@code name} の最初の物（無ければ null）。 */
    Object3D find(int root, String name);

    void listen(int node, String type, Object3DListener listener);

    void unlisten(int node, String type, Object3DListener listener);

    /** ノード {@code id} と子孫を捨てる前に、受け手を外す。 */
    void forget(int id);
}
