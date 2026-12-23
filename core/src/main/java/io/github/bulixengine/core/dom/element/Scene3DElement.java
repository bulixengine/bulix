package io.github.bulixengine.core.dom.element;

import java.util.Map;

/**
 * 3D のビューポート {@code <scene-3d>} の定義（M6f-5C）。エンジンの標準の要素ではなく、公式の 3D 拡張（{@code host.OfficialExtensions#scene3d}）を
 * 入れたビューの語彙と、内部の global の文脈（MOD・内部の試験。M6f-7 で消す）だけが持つ。持たない文書の {@code <scene-3d>} は名前の
 * 知られていない要素（置換要素でなく、3D の世界も作らない）。
 *
 * <p>固有サイズ 300×150 の場面（幅は親へ広がらない。CSS の {@code canvas} と同じ）。名前は {@code Scene3DTags#SCENE} と同じ値
 * （{@code core.dom} は 3D の層へ依存しないので写して持つ。一致は {@code ElementDefinitionTest} が確かめる）。</p>
 */
public final class Scene3DElement {
    private Scene3DElement() {}

    public static final String NAME = "scene-3d";

    private static final HostSize SIZE = new HostSize(300, 150, Float.NaN, false);

    private static final CustomElementPainter PAINTER = new CustomElementPainter() {
        @Override public ReplacedKind kind() { return ReplacedKind.SCENE; }
        @Override public HostSize sceneSize(Map<String, String> attributes) { return SIZE; }
    };

    /** 定義（役割 {@link ElementRole#SCENE}: 押下を自分で受け、描画器が 3D の世界を引く）。 */
    public static final ElementDefinition DEFINITION = new ElementDefinition(NAME, ElementRole.SCENE, ReplacedContent.HOST_SCENE, true, false, true,
            false, ElementDefinition.Focus.NONE, false, false, ControlKind.NONE, true, true, ElementPart.SCENE, PAINTER);

    public static final String PANEL_NAME = "ui-panel-3d";

    /** 3D の板に貼る文書の部分木 {@code <ui-panel-3d>}（P6c。箱の組み方は {@code div} と同じで、役割だけが違う）。 */
    public static final ElementDefinition PANEL = StandardElements.plain(PANEL_NAME, ElementRole.SCENE_PANEL);
}
