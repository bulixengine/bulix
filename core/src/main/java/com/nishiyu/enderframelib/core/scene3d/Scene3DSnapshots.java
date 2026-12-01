package com.nishiyu.enderframelib.core.scene3d;

/**
 * 1 フレームの 3D ワールドの写しの組（M4-5b。フレームの値 {@code SceneSource#scene3d()} が持ち、描画器は {@code <scene-3d>} の項目の
 * ワールドの番号でここから引く）。不変。ワールドはふつう数個なので、番号と写しの配列を線形に引く。
 */
public final class Scene3DSnapshots {
    /** 3D ワールドの無いフレーム。 */
    public static final Scene3DSnapshots EMPTY = new Scene3DSnapshots(new Scene3DSnapshot[0]);

    private final Scene3DSnapshot[] snapshots;

    private Scene3DSnapshots(Scene3DSnapshot[] snapshots) {
        this.snapshots = snapshots;
    }

    /** {@code snapshots} の写しを持つ組（配列は複製する）。空なら {@link #EMPTY}。 */
    public static Scene3DSnapshots of(Scene3DSnapshot... snapshots) {
        return snapshots.length == 0 ? EMPTY : new Scene3DSnapshots(snapshots.clone());
    }

    /** ワールドの番号 {@code worldId} の写し（無ければ null）。 */
    public Scene3DSnapshot get(long worldId) {
        for (Scene3DSnapshot s : snapshots) if (s.worldId() == worldId) return s;
        return null;
    }

    public int size() {
        return snapshots.length;
    }

    /** {@code i} 番目の写し（{@code 0 <= i < size()}）。 */
    public Scene3DSnapshot at(int i) {
        return snapshots[i];
    }
}
