package io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources;

/** 3D の物を描くシェーダーの種類（{@link Scene3DPrograms}。BX-405C・BX-405D）。後の種類ほど重い。 */
public enum Scene3DKind {
    /** 影の深さだけを書く。 */
    DEPTH,
    /** 色と画像だけを描く。 */
    PLAIN,
    /** 頂点の光（環境光・ブロックの光・光の表）も使う。見る向きにも光の向きにも依らないので、法線は要らない。 */
    MATTE,
    /** {@link #MATTE} に、光る色を足す。 */
    GLOW,
    /** 照明を受ける材質で、面の向きも使う: 直射の光（指向性・ポイント・スポット）と影、粗さが 1 でない面の環境光の照り返し。{@link #GLOW} の計算を全て含む。 */
    LIT
}
