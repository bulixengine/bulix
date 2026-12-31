package io.github.bulixengine.core.l4_paint.box_painting.image_placement;

import io.github.bulixengine.core.l4_paint.paint_item.item_content.ImageFitMode;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.ObjectPosition;

/**
 * {@code object-fit} と {@code object-position}（CSS Images 3 §5.5・§5.6）。
 * 置換要素の中身（画像・キャンバス・SVG）を、要素の内容ボックスのどこにどの大きさで置くかを決める。
 */
public final class ObjectFit {

    private ObjectFit() {}

    /** 中身の具体的な大きさ（CSS px）。{@code none} は固有の大きさ、{@code scale-down} は none と contain の小さい方。 */
    public static float[] objectSize(ImageFitMode fit, float imgW, float imgH, float boxW, float boxH) {
        if (!(imgW > 0) || !(imgH > 0)) return new float[]{boxW, boxH};
        float contain = Math.min(boxW / imgW, boxH / imgH);
        float cover = Math.max(boxW / imgW, boxH / imgH);
        return switch (fit == null ? ImageFitMode.FILL : fit) {
            case CONTAIN -> new float[]{imgW * contain, imgH * contain};
            case COVER -> new float[]{imgW * cover, imgH * cover};
            case NONE -> new float[]{imgW, imgH};
            case SCALE_DOWN -> contain < 1f ? new float[]{imgW * contain, imgH * contain} : new float[]{imgW, imgH};
            case COVER_SCALE_DOWN -> cover < 1f ? new float[]{imgW * cover, imgH * cover} : new float[]{imgW, imgH};
            case FILL -> new float[]{boxW, boxH};
        };
    }

    /**
     * 中身の置き場所。{@code position} は解いた {@code object-position}（null は {@code 50% 50%}）。
     *
     * <p>置く矩形の辺は画素（局所の CSS px の整数）に寄せる。項目の箱は組み立てで整数に丸めてあり（{@code ItemComposer}）、背景の画像の
     * タイルも同じく箱ごと寄る。中身だけ端数の位置に貼ると、画像の中の色の境が隣の行・列と混ざって 1 画素ぼける（WPT の
     * {@code object-position-svg-001i}・{@code 001p} は背景の位置の参照と比べる。Chrome も貼る矩形を画素に寄せる）。左上と右下を別々に
     * 寄せるので、隣の要素と継ぎ目が開かない。BX-323B ②。</p>
     */
    public static ImagePlacement place(ImageFitMode fit, ObjectPosition position, float imgW, float imgH, float boxW, float boxH) {
        float[] size = objectSize(fit, imgW, imgH, boxW, boxH);
        ObjectPosition p = position == null ? ObjectPosition.CENTER : position;
        float x = p.x(boxW - size[0]), y = p.y(boxH - size[1]);
        float x0 = snap(x), y0 = snap(y);
        float w = snap(x + size[0]) - x0, h = snap(y + size[1]) - y0;
        // 1 画素に満たない中身は寄せると消えるので、端数のまま置く
        return w > 0 && h > 0 ? new ImagePlacement(x0, y0, w, h) : new ImagePlacement(x, y, size[0], size[1]);
    }

    private static float snap(float v) {
        return Float.isFinite(v) ? Math.round(v) : v;
    }
}
