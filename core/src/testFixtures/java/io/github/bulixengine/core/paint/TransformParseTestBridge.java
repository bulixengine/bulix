package io.github.bulixengine.core.paint;

/** 他パッケージのテストから 描画の transform 解釈（算出値の関数の列を行列にして分ける）を使うための窓口。 */
public final class TransformParseTestBridge {
    private TransformParseTestBridge() {}

    /** {@code {translateX, translateY}}。 */
    public static float[] translate(String transform, float boxW, float boxH) {
        float[] tr = io.github.bulixengine.core.css.Transforms.toTrs(io.github.bulixengine.core.css.Transforms.matrix(
                io.github.bulixengine.core.css.TransformList.parse(transform),
                new io.github.bulixengine.core.css.Transforms.Context(boxW, boxH, 0f, 0f, 16f, 16f)));
        return new float[]{tr[0], tr[1]};
    }
}
