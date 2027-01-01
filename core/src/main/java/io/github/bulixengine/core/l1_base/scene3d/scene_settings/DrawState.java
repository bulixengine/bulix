package io.github.bulixengine.core.l1_base.scene3d.scene_settings;

import io.github.bulixengine.spi.gpu.description.BlendOp;
import io.github.bulixengine.spi.gpu.description.CompareOp;

/**
 * 材質のうち、画素を描画先へ重ねるときの設定（色を決める設定は {@code MaterialDesc}）。どの組も描く口（パイプライン）1 つに当たる。
 *
 * @param blending     透ける材質の重ね方（{@link BlendOp#PREMULTIPLIED} = ふつう。{@link BlendOp#ADDITIVE}・{@link BlendOp#MULTIPLY} なら、
 *                     不透明の材質も透ける材質として描く）
 * @param depthFunc    既にある奥行きとの比べ方
 * @param depthWrite   奥行きを書くか（null なら、不透明の材質だけが書く）
 * @param colorWrite   色を書くか
 * @param offsetFactor 奥行きのずらしの、面の傾きに掛ける分（{@code glPolygonOffset}）
 * @param offsetUnits  奥行きのずらしの、見分けられる最小の差に掛ける分
 */
public record DrawState(BlendOp blending, CompareOp depthFunc, Boolean depthWrite, boolean colorWrite, float offsetFactor, float offsetUnits) {
    public static final DrawState DEFAULT = new DrawState(BlendOp.PREMULTIPLIED, CompareOp.LESS_EQUAL, null, true, 0f, 0f);

    public DrawState withBlending(BlendOp mode) { return new DrawState(mode, depthFunc, depthWrite, colorWrite, offsetFactor, offsetUnits); }

    public DrawState withDepthFunc(CompareOp func) { return new DrawState(blending, func, depthWrite, colorWrite, offsetFactor, offsetUnits); }

    public DrawState withDepthWrite(boolean on) { return new DrawState(blending, depthFunc, on, colorWrite, offsetFactor, offsetUnits); }

    public DrawState withColorWrite(boolean on) { return new DrawState(blending, depthFunc, depthWrite, on, offsetFactor, offsetUnits); }

    public DrawState withOffset(float factor, float units) { return new DrawState(blending, depthFunc, depthWrite, colorWrite, factor, units); }

    /** 結果が、先に描いた物に依るか（より手前の物で上書きするだけの描き方ではない）。 */
    public boolean needsOthersFirst() { return !colorWrite || depthFunc != CompareOp.LESS_EQUAL && depthFunc != CompareOp.LESS; }
}
