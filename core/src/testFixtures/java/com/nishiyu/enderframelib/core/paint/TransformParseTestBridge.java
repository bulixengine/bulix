package com.nishiyu.enderframelib.core.paint;

/** 他パッケージのテストから 描画の transform 解釈（算出値の関数の列を行列にして分ける）を使うための窓口。 */
public final class TransformParseTestBridge {
    private TransformParseTestBridge() {}

    /** {@code {translateX, translateY}}。 */
    public static float[] translate(String transform, float boxW, float boxH) {
        float[] tr = com.nishiyu.enderframelib.core.paint.model.Transforms.toTrs(com.nishiyu.enderframelib.core.paint.model.Transforms.matrix(
                com.nishiyu.enderframelib.core.css.TransformList.parse(transform),
                new com.nishiyu.enderframelib.core.paint.model.Transforms.Context(boxW, boxH, 0f, 0f, 16f, 16f)));
        return new float[]{tr[0], tr[1]};
    }
}
