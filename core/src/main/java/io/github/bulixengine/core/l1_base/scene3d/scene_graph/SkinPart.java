package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

/**
 * 骨で動く物のノードの設定（{@link NodePart}）。形の頂点はノード自身の姿勢によらず、骨の行列だけで動く（glTF のスキンと同じ）。
 */
public record SkinPart(Skeleton3D skeleton) implements NodePart {
}
