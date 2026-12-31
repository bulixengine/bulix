package io.github.bulixengine.core.l4_paint.scene_building.scene_layer;

/** 組んでいないチャンク（{@link SceneChunk#isUnbuilt}。BX-271）を、読み手が層に組む口。組んだ層は記憶しない。 */
public interface UnbuiltSource {
    /** チャンク {@code c} の層を、入力から窓を掛けずに組む（{@code withOps} なら描画命令も）。 */
    SceneLayer[] build(SceneChunk c, boolean withOps);
}
