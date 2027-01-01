/**
 * Bulix のエンジン本体（{@code bulix-core}）。呼ぶ側の面 {@code api} と、機能や装置を作って差し込む側の面 {@code spi} だけを export し、
 * 実装（{@code core}）と、その間の橋（{@code api_bridge}）は出さない（計画書 §2.5 の BX-367D・BX-421）。
 *
 * <p>サービスは全てここで {@code uses} する。エンジンの中の口（DOM・Canvas・色・画像・字形・起動）の実装は本体が {@code provides} し、
 * 装置（GPU・窓・動画の復号・OS の呼び出し）の実装は公式の装置のモジュール（{@code bulix-gl} ほか）か利用者が出す。クラスパスで使う
 * 利用者のために {@code META-INF/services} にも同じ登録を置く（{@code JpmsDescriptorTest} が両者の一致を見る）。</p>
 */
module io.github.bulixengine.core {
    requires static transitive org.jetbrains.annotations; // 注釈（CLASS 保持）。実行時には要らない
    requires org.slf4j;
    requires com.google.gson; // glTF の読み込みだけが使う（公開の署名に出さない）
    requires java.desktop; // ImageIO・javax.sound の既定の画像の復号と音の出口
    requires java.management; // 段ごとの計測（StageProfiler）
    requires jdk.management; // スレッドごとの確保量（com.sun.management.ThreadMXBean）
    requires java.net.http;
    requires java.xml;

    // 呼ぶ側
    exports io.github.bulixengine.api;
    exports io.github.bulixengine.api.accessibility;
    exports io.github.bulixengine.api.canvas;
    exports io.github.bulixengine.api.cssom;
    exports io.github.bulixengine.api.devtools;
    exports io.github.bulixengine.api.dom;
    exports io.github.bulixengine.api.event;
    exports io.github.bulixengine.api.form;
    exports io.github.bulixengine.api.frame;
    exports io.github.bulixengine.api.html;
    exports io.github.bulixengine.api.input;
    exports io.github.bulixengine.api.observer;
    exports io.github.bulixengine.api.scene3d;
    exports io.github.bulixengine.api.scene3d.animation;
    exports io.github.bulixengine.api.scene3d.camera;
    exports io.github.bulixengine.api.scene3d.light;
    exports io.github.bulixengine.api.scene3d.material;
    exports io.github.bulixengine.api.scene3d.math;
    exports io.github.bulixengine.api.selection;
    exports io.github.bulixengine.api.signal;
    exports io.github.bulixengine.api.testing;
    exports io.github.bulixengine.api.transfer;
    exports io.github.bulixengine.api.ui;
    exports io.github.bulixengine.api.ui.css;

    // 機能や装置を作って差し込む側
    exports io.github.bulixengine.spi;
    exports io.github.bulixengine.spi.element;
    exports io.github.bulixengine.spi.font;
    exports io.github.bulixengine.spi.gpu;
    exports io.github.bulixengine.spi.gpu.description;
    exports io.github.bulixengine.spi.image;
    exports io.github.bulixengine.spi.lifetime;
    exports io.github.bulixengine.spi.media;
    exports io.github.bulixengine.spi.window;

    // 起動用の橋（公開の型から実装へ）
    uses io.github.bulixengine.api_bridge.EnginePlatform;
    provides io.github.bulixengine.api_bridge.EnginePlatform with io.github.bulixengine.core.BuiltInEnginePlatform;

    // 装置（公式の装置のモジュールか利用者が出す）
    uses io.github.bulixengine.spi.gpu.GpuBackendProvider;
    uses io.github.bulixengine.spi.window.WindowSystem;
    uses io.github.bulixengine.spi.media.VideoDecoder;

    // エンジンの中の層をまたぐ口（低い層の型が高い層の実装を引く）
    uses io.github.bulixengine.core.l2_document.dom.html_elements.CanvasBacking.Factory;
    uses io.github.bulixengine.core.l2_document.dom.node_tree.NodeQueries;
    uses io.github.bulixengine.core.l1_base.raster.canvas_2d.ColorSyntax;
    uses io.github.bulixengine.core.l1_base.raster.image_decoding.ImageDecoder;
    uses io.github.bulixengine.core.l1_base.text.font.color_glyphs.ColrV1Renderer;
    provides io.github.bulixengine.core.l2_document.dom.html_elements.CanvasBacking.Factory with io.github.bulixengine.core.l2_document.box_tree.box_types.CanvasContexts;
    provides io.github.bulixengine.core.l2_document.dom.node_tree.NodeQueries with io.github.bulixengine.core.l2_document.dom.DomNodeServices;
    provides io.github.bulixengine.core.l1_base.raster.canvas_2d.ColorSyntax with io.github.bulixengine.core.l2_document.css.property_values.color.CssColorSyntax;
    provides io.github.bulixengine.core.l1_base.raster.image_decoding.ImageDecoder with io.github.bulixengine.core.l1_base.raster.awt_decoder.AwtImageDecoder;
    provides io.github.bulixengine.core.l1_base.text.font.color_glyphs.ColrV1Renderer with io.github.bulixengine.core.l1_base.raster.canvas_2d.ColrV1Painter;
}
