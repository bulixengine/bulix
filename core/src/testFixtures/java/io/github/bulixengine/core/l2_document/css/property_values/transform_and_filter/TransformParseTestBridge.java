package io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter;

/** 他パッケージのテストから 描画の transform 解釈（算出値の関数の列を行列にして分ける）を使うための窓口。 */
public final class TransformParseTestBridge {
    private TransformParseTestBridge() {}

    /** {@code {translateX, translateY}}。 */
    public static float[] translate(String transform, float boxW, float boxH) {
        float[] tr = io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.Transforms.toTrs(io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.Transforms.matrix(
                io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.TransformList.parse(transform),
                new io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.Transforms.Context(boxW, boxH)));
        return new float[]{tr[0], tr[1]};
    }
}
