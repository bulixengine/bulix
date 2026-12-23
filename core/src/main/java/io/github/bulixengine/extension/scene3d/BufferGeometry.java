package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 三角形の形。{@link Scene#createBufferGeometry} で作った空の形へ頂点の値を入れるか、箱・球・板の口で作る。
 *
 * <p>頂点の値: {@code position}（3 つずつ。必須）・{@code normal}（3。無ければ面から求める）・{@code uv}（2。無ければ 0）・
 * {@code tangent}（4。無ければ +X）。初めて物に使うと形は固まり、その後は書き換えられない（{@link IllegalStateException}。動く形は後の版で扱う）。
 * 形は場面が終わるまで残る。</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface BufferGeometry {

    /** 頂点の値を入れる。 */
    BufferGeometry setAttribute(String name, BufferAttribute attribute);

    /** 頂点の値（入れていなければ {@code null}）。 */
    @Nullable
    BufferAttribute getAttribute(String name);

    /** 三角形の頂点の番号（3 つずつ。外から見て反時計回り）。入れなければ、頂点を 3 つずつ順に使う。 */
    BufferGeometry setIndex(int... indices);

    /** 三角形の頂点の番号の写し（入れていなければ {@code null}）。 */
    int @Nullable [] getIndex();

    /** もう書き換えられないか（物に使った・箱や glTF の形）。 */
    boolean isFrozen();
}
