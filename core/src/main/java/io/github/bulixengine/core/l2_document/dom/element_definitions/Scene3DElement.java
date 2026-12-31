package io.github.bulixengine.core.l2_document.dom.element_definitions;

import java.util.Map;

/**
 * 3D を映す窓 {@code <viewport-3d>} と、世界の中の板に貼る部分木の定義。エンジンの標準の要素ではなく、公式の 3D 拡張
 * （{@code host.OfficialExtensions#scene3d}）を入れたビューの語彙だけが持つ。持たない文書の {@code <viewport-3d>} は名前の知られていない要素
 * （置換要素でなく、3D の世界も作らない）。
 *
 * <p>窓は固有サイズ 300×150 の場面（幅は親へ広がらない。CSS の {@code canvas} と同じ）で、中の要素は描かない。</p>
 */
public final class Scene3DElement {
    private Scene3DElement() {}

    public static final String NAME = "viewport-3d";

    private static final HostSize SIZE = new HostSize(300, 150, Float.NaN, false);

    private static final CustomElementPainter PAINTER = new CustomElementPainter() {
        @Override public ReplacedKind kind() { return ReplacedKind.SCENE; }
        @Override public HostSize sceneSize(Map<String, String> attributes) { return SIZE; }
    };

    /** 定義（役割 {@link ElementRole#SCENE}: 押下を自分で受け、描画器が 3D の世界を引く）。 */
    public static final ElementDefinition DEFINITION = new ElementDefinition(NAME, ElementRole.SCENE, ReplacedContent.HOST_SCENE, true, false, true,
            false, ElementDefinition.Focus.NONE, false, false, ControlKind.NONE, true, true, ElementPart.SCENE, PAINTER);

    /** 板の要素の内部の名前（HTML では書けない字で始まる。板は {@code Scene#createPanel} だけが作る）。 */
    public static final String PANEL_NAME = "#panel-3d";

    /** 3D の板に貼る文書の部分木（BX-213J。箱の組み方は {@code div} と同じで、役割だけが違う）。 */
    public static final ElementDefinition PANEL = StandardElements.plain(PANEL_NAME, ElementRole.SCENE_PANEL);
}
