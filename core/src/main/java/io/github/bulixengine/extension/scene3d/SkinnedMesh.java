package io.github.bulixengine.extension.scene3d;

import org.jetbrains.annotations.ApiStatus;

/**
 * 骨で動く物（glTF のスキンのモデルか {@link Scene#createSkinnedMesh}）。形の頂点は骨だけで動き、この物自身の位置・回転・拡大は効かない
 * （glTF と同じ。モデルを動かすときは、骨も入っている親を動かす）。当たり判定も動いた後の形で行う。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface SkinnedMesh extends Mesh {

    Skeleton getSkeleton();
}
