package io.github.bulixengine.core.l2_document.dom.element_definitions;

/** 置換要素の大きさの決め方（レイアウトの {@code ReplacedFlow} が読む）。 */
public enum ReplacedContent {
    /** 置換要素でない。 */
    NONE,
    /** {@code img}（画像の画素数と {@code srcset} の密度）。 */
    IMAGE,
    /** {@code canvas}（{@code width}・{@code height} の属性。既定 300 x 150）。 */
    CANVAS,
    /** {@code svg}（{@code width}・{@code height}・{@code viewBox}）。 */
    SVG,
    /** {@code video}・{@code iframe}（読み込み前の既定の大きさ）。 */
    EMBED,
    /** {@code select}（選択肢の文字）。 */
    SELECT,
    /** {@code progress}。 */
    GAUGE,
    /** チェックボックス・ラジオボタン。 */
    CHECK,
    RANGE,
    COLOR,
    /** 他の {@code input}（文字・ボタンの入力欄）。 */
    FIELD,
    /** ホストの要素のうち画像として採寸されるもの（{@link ReplacedKind#IMAGE_LIKE}）。 */
    HOST_IMAGE,
    /** ホストの場面（{@link ReplacedKind#SCENE}。{@code viewport-3d} を含む）。 */
    HOST_SCENE;

    /** {@code img}・{@code canvas}・{@code svg} のどれか（画像として採寸する標準の置換要素）。 */
    public boolean image() {
        return this == IMAGE || this == CANVAS || this == SVG;
    }

    /** ホストの要素（{@code viewport-3d} を含む）。 */
    public boolean host() {
        return this == HOST_IMAGE || this == HOST_SCENE;
    }
}
