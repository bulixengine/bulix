package io.github.bulixengine.core.kernel.gpu.shader;

/** 3D の物を描くシェーダーの種類（{@link Scene3DPrograms}。M9-13C）。 */
public enum Scene3DKind {
    /** 影の深さだけを書く。 */
    DEPTH,
    /** 色と画像だけを描く。 */
    PLAIN,
    /** 照明は受けないが、光の表か光る色を使う。 */
    UNLIT,
    /** 照明を受ける（光の表と光る色も使える）。 */
    LIT
}
