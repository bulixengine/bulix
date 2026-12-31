package io.github.bulixengine.core.l3_layout.flex_layout;

/**
 * flex の行の区画の測る段の要約の値（BX-354）: 測った区画は {@link FlexSegment} の欄、使い回す区画は前回の区画の鍵 {@link FlexSegment.Input}。
 * 容器全体の結果はこの値の足し合わせで決める（{@link FlexChunks}）。
 */
interface FlexStats {
    /** 行の数。 */
    int lines();

    /** 自然な交差軸の大きさ（折り返す容器は行の和〈間を除く〉、折り返さない容器は {@link FlexLines#crossParts} の最大）。 */
    float natural();

    /** ベースラインより上・下の最大（折り返さない容器）。 */
    float above();

    float below();

    /** 主軸の大きさと余白の和（間隔を除く）。 */
    float used();

    /** auto 余白の数。 */
    int autos();

    /** 項目の数。 */
    int count();
}
