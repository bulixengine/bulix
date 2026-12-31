package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraSpec;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.ViewLook;

/**
 * 窓 1 つの、ある時点の不変の写し（{@code ViewportState#snapshot}）: 映す世界の写しと、窓のカメラと仕上げの値。同じ世界を映す窓どうしは、同じ
 * {@link Scene3DSnapshot} の実体を分け合う。
 *
 * @param id     窓の番号（文書の要素の節の番号。描画器は描画先をこの番号で、形を {@link Scene3DSnapshot#worldId} で引く）
 * @param world  映す世界の写し
 * @param camera 写したカメラ（書き換えない。縦横比は読み手が {@link #cameraInto} で入れる）
 * @param look   仕上げの値
 * @param panels 世界の中の HTML の板を映すか（板の中に置いた窓は映さない。自分の入っている板を映して終わらなくなるのを避ける）
 */
public record ViewportSnapshot(long id, Scene3DSnapshot world, CameraSpec camera, ViewLook look, boolean panels) {

    /** この窓が映す、文書の節 {@code number} を貼った板のノード（無ければ -1）。 */
    public int nodeOfPanel(int number) { return panels ? world.nodeOfPanel(number) : -1; }

    /** 写したカメラを {@code dst}（読み手の作業用）へ写し、描く範囲 {@code width × height} の縦横比を入れる。 */
    public CameraSpec cameraInto(CameraSpec dst, int width, int height) {
        dst.copyFrom(camera);
        if (width > 0 && height > 0) dst.setAspect((float) width / (float) height);
        return dst;
    }

    /** 描く範囲 {@code width × height} の点（正規化した座標）を通るレイを {@code ray} へ（{@link CameraSpec#ray}）。 */
    public float ray(double x, double y, int width, int height, float[] ray) {
        return cameraInto(new CameraSpec(), width, height).ray(x, y, ray);
    }
}
