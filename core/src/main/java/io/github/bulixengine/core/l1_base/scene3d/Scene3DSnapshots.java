package io.github.bulixengine.core.l1_base.scene3d;

import io.github.bulixengine.core.l1_base.scene3d.material.TextureSlot;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;

/**
 * 1 フレームの、3D を映す窓の写しの組（フレームの値 {@code SceneSource#scene3d()} が持ち、描画器と当たり判定は窓の要素の節の番号でここから引く）。
 * 不変。窓はふつう数枚なので、配列を線形に引く。
 */
public final class Scene3DSnapshots {
    /** 3D の窓の無いフレーム。 */
    public static final Scene3DSnapshots EMPTY = new Scene3DSnapshots(new ViewportSnapshot[0], new long[0]);

    private final ViewportSnapshot[] viewports;
    /** 板の中の位置を写すのに先に選ぶ窓の番号（先のものほど優先。{@link #viewportOf}）。 */
    private final long[] preferred;

    private Scene3DSnapshots(ViewportSnapshot[] viewports, long[] preferred) {
        this.viewports = viewports;
        this.preferred = preferred;
    }

    /** {@code viewports} の写しを持つ組（配列は複製する）。空なら {@link #EMPTY}。 */
    public static Scene3DSnapshots of(ViewportSnapshot... viewports) {
        return viewports.length == 0 ? EMPTY : new Scene3DSnapshots(viewports.clone(), EMPTY.preferred);
    }

    /** 同じ写しの組で、板の中の位置を窓 {@code preferred} のうち、その板を映す最初のもので写すもの。 */
    public Scene3DSnapshots through(long... preferred) { return new Scene3DSnapshots(viewports, preferred.clone()); }

    /** 番号 {@code id} の窓の写し（無ければ null）。 */
    public ViewportSnapshot get(long id) {
        for (ViewportSnapshot v : viewports) if (v.id() == id) return v;
        return null;
    }

    /** 画像 {@code image} を貼った材質を持つ世界を、どれかの窓が映しているか。 */
    public boolean uses(TextureSlot image) {
        for (ViewportSnapshot v : viewports) if (v.world().uses(image)) return true;
        return false;
    }

    /** 番号 {@code worldId} の世界を映す窓があるか。 */
    public boolean shows(long worldId) {
        for (ViewportSnapshot v : viewports) if (v.world().worldId() == worldId) return true;
        return false;
    }

    /**
     * 文書の節 {@code number} を貼った板の、中の位置を写す窓（板が絵に出ていなければ null）。先に選ぶ窓（{@link #through}）がその板を映していれば
     * それ、無ければ最初に映している窓。
     */
    public ViewportSnapshot viewportOf(int number) {
        for (long id : preferred) {
            ViewportSnapshot v = get(id);
            if (v != null && v.nodeOfPanel(number) >= 0) return v;
        }
        for (ViewportSnapshot v : viewports) if (v.nodeOfPanel(number) >= 0) return v;
        return null;
    }

    /** 全ての写しを読み終えるまで確保する（{@code Scene3DSnapshot#retain}）。1 つでも読めなければ、どれも確保せずに偽。 */
    public boolean retain() {
        for (int i = 0; i < viewports.length; i++) {
            if (viewports[i].world().retain()) continue;
            while (--i >= 0) viewports[i].world().release();
            return false;
        }
        return true;
    }

    public void release() {
        for (ViewportSnapshot v : viewports) v.world().release();
    }

    public int size() { return viewports.length; }

    /** {@code i} 番目の写し（{@code 0 <= i < size()}）。 */
    public ViewportSnapshot at(int i) { return viewports[i]; }
}
