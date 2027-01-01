package io.github.bulixengine.core.l2_document.dom.html_elements;

import io.github.bulixengine.api.canvas.CanvasRenderingContext2D;

/**
 * {@code <canvas>} の描く文脈と画素の持ち主（BX-366B）。実装は上の層（{@code core.l2_document.box_tree.box_types.CanvasContext2D}）にあり、{@link Factory}（SPI）で作る
 * （ノードの型が描画・ラスタの型を知らずに済むよう。{@code raster.ColorSyntax} と同じ逆転）。要素ごとに 1 つ。
 */
public interface CanvasBacking {
    /** 公開の 2D の文脈（要素ごとに同じもの）。 */
    CanvasRenderingContext2D context();

    /** 大きさの属性を書いた（{@code canvas.width = …}）: 同じ値でも中身と状態を初めに戻す（HTML §4.12.5）。 */
    void sizeAttributeSet();

    /** 作り手（SPI。実装は {@code core.l2_document.box_tree.box_types.CanvasContexts}。{@code META-INF/services} で登録）。 */
    interface Factory {
        /** 要素 {@code element} の描く文脈と画素（要素が初めて {@code getContext("2d")} を呼んだときに 1 度だけ）。 */
        CanvasBacking create(CanvasElement element);

        /** 登録された作り手（同梱の実装が無い環境では、使った時点で例外）。 */
        static Factory get() {
            return Holder.INSTANCE;
        }

        final class Holder {
            private static final Factory INSTANCE = load();

            private static Factory load() {
                for (Factory f : java.util.ServiceLoader.load(Factory.class, Factory.class.getClassLoader())) return f;
                throw new IllegalStateException("CanvasBacking.Factory の実装（core.l2_document.box_tree.box_types.CanvasContexts）が見つかりません（META-INF/services を確認）");
            }

            private Holder() {}
        }
    }
}
