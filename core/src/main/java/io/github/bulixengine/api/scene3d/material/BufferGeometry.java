package io.github.bulixengine.api.scene3d.material;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 三角形の形。{@link io.github.bulixengine.api.scene3d.Scene#createBufferGeometry Scene#createBufferGeometry} で作った空の形へ頂点の値を入れるか、箱・球・板の口で作る。
 *
 * <p>頂点の値: {@code position}（3 つずつ。必須）・{@code normal}（3。向きだけを使い、長さは問わない。無ければ面から求める）・{@code uv}（2。無ければ 0。画像の左上が (0, 0)）・
 * {@code color}（3 か 4。材質の色に掛ける sRGB の赤・緑・青と不透明さ。無ければ白）・{@code light}（2。空の光とブロックの光の届く割合。無ければ
 * 1 と 0）。{@code color} と {@code light} は 0〜1 で、256 段に丸める。{@code light} の 1 つ目はその場所に届く主ライトと環境光の割合、2 つ目は
 * {@link io.github.bulixengine.api.scene3d.Scene#setBlockLight Scene#setBlockLight} の光の割合（{@link Material#setLightMap} の表があれば、2 つで表を引く）。</p>
 *
 * <p>骨で動かす形（{@link io.github.bulixengine.api.scene3d.Scene#createSkinnedMesh Scene#createSkinnedMesh}）は {@code skinIndex}（4。動かす骨の、骨組みの中の番号）と {@code skinWeight}（4。その重み。合計が
 * 1 になるようにそろえる）も入れる。</p>
 *
 * <p>値は {@link #update} したとき（と、初めて物に使ったとき）に取り込み、使っている全ての物に効く。配列を使い回して書き換え、同じくらいの
 * 大きさで取り込み続ける間、頂点の数に比例する確保はしない（チャンクの組み直しに使う）。GPU へは変わった形だけを送る。</p>
 *
 * <p>透ける材質の三角形は、物どうしは奥から順に、1 つの形の中では番号の順に描く。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface BufferGeometry {

    /** 頂点の値の配列を決める（取り込むのは {@link #update}）。{@code null} なら外す。 */
    BufferGeometry setAttribute(String name, @Nullable BufferAttribute attribute);

    /**
     * 頂点の値（入れていなければ {@code null}）。箱・球・板・glTF の形では、今の値の写し。その法線は長さ 1 にそろい、軸に沿わない向きは丸めてある
     * （ずれは 0.004 度まで）。
     */
    @Nullable
    BufferAttribute getAttribute(String name);

    /**
     * 三角形の頂点の番号（3 つずつ。外から見て反時計回り）の配列を決める（写さない。取り込むのは {@link #update}）。{@code null} なら、頂点を
     * 3 つずつ順に使う。
     */
    BufferGeometry setIndex(int @Nullable [] indices);

    /** 三角形の頂点の番号の配列（入れていなければ {@code null}。箱・球・板・glTF の形では写し）。 */
    int @Nullable [] getIndex();

    /**
     * 配列の今の中身を取り込む。
     *
     * @throws IllegalStateException {@code position} が無い・書き換えられない形・捨てた形
     * @throws IllegalArgumentException 頂点の数が揃わない・番号が範囲の外・有限でない値（形は前のまま）
     */
    void update();

    /**
     * 配列の頭から {@code vertexCount} 個の頂点と {@code indexCount} 個の番号だけを取り込む（大きめの配列を使い回すとき）。番号の配列が無い形では
     * {@code indexCount} は使う頂点の数。0 なら何も描かない。
     */
    void update(int vertexCount, int indexCount);

    /** 書き換えられないか（箱・球・板・glTF）。 */
    boolean isFrozen();

    /**
     * 形を捨て、メモリを手放す。使っている物は残り、形の無い物になる（{@link io.github.bulixengine.api.scene3d.Mesh#setGeometry Mesh#setGeometry} で付け直せる）。もう 1 度呼んでも何も起きない。
     */
    void dispose();
}
