package io.github.bulixengine.host;

import io.github.bulixengine.extension.Extension;
import org.jetbrains.annotations.ApiStatus;

/**
 * エンジンに付いてくる公式の拡張（M6f-5C）。どれも既定では入らない: ビュー（{@code View.Builder#extension}）かエンジンの既定
 * （{@code BulixEngine.Builder#extension}）で明示して入れる。
 */
@ApiStatus.AvailableSince("2.0")
public final class OfficialExtensions {
    private OfficialExtensions() {}

    /**
     * 3D のビューポート {@code <scene-3d>}（固有サイズ 300 x 150 の場面。子の {@code <mesh-3d>} ほかで世界を書く）と、それを Java から
     * 操作するサービス {@link io.github.bulixengine.extension.scene3d.Scene3D}。呼ぶたびに新しい拡張を返す（ビューごとに 1 つ入れる）。
     */
    public static Extension scene3d() {
        return BulixEngine.platform().scene3dExtension();
    }
}
