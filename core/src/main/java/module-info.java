/**
 * Bulix のエンジン本体（{@code bulix-core}）。公開の面のパッケージ（{@code web}・{@code ui}・{@code host}・{@code extension}・
 * {@code platform}・{@code inspect}・{@code testing}）だけを export し、実装（{@code core}）と起動用の橋
 * （{@code internal}）は出さない（計画書 §2.5 の BX-367D）。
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

    exports io.github.bulixengine.web;
    exports io.github.bulixengine.ui;
    exports io.github.bulixengine.ui.css;
    exports io.github.bulixengine.host;
    exports io.github.bulixengine.extension;
    exports io.github.bulixengine.extension.scene3d;
    exports io.github.bulixengine.platform;
    exports io.github.bulixengine.platform.gpu;
    exports io.github.bulixengine.platform.media;
    exports io.github.bulixengine.platform.window;
    exports io.github.bulixengine.inspect;
    exports io.github.bulixengine.testing;

    // 起動用の橋（公開の型から実装へ）
    uses io.github.bulixengine.internal.EnginePlatform;
    provides io.github.bulixengine.internal.EnginePlatform with io.github.bulixengine.core.BuiltInEnginePlatform;

    // 装置（公式の装置のモジュールか利用者が出す）
    uses io.github.bulixengine.platform.gpu.GpuBackendProvider;
    uses io.github.bulixengine.platform.window.WindowSystem;
    uses io.github.bulixengine.platform.media.VideoDecoder;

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
