package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/**
 * 場面 1 つの今の量（{@link Scene#getStats}。聞いたときだけ数える）。同じ場面を何枚の窓で映しても 1 度だけ数え、窓ごとの量は
 * {@link ViewportStats} が持つ。
 *
 * @param objects             生きている物の数（まだ場面に足していない物も含む）
 * @param drawable            描ける物の数（場面に付いていて、隠れておらず、形を持つ）
 * @param triangles           描ける物の三角形の数の和
 * @param geometryBytes       形の置き場として確保したメモリ（ヒープの外。空きも含む）
 * @param boundsTreeRebuilds  当たり判定の境界箱の木を作り直した回数（物の増減・表示の切り替え・木が悪くなったとき）
 * @param boundsTreeUpdates   木を保ったまま、動いた物の箱だけを直した回数
 */
@ApiStatus.AvailableSince("2.0")
public record SceneStats(int objects, int drawable, long triangles, long geometryBytes, int boundsTreeRebuilds, int boundsTreeUpdates) {
}
