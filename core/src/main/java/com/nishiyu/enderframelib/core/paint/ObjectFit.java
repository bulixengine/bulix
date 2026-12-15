package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.paint.model.ImageFitMode;
import com.nishiyu.enderframelib.core.paint.model.ObjectPosition;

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
     */
    public static ImagePlacement place(ImageFitMode fit, ObjectPosition position, float imgW, float imgH, float boxW, float boxH) {
        float[] size = objectSize(fit, imgW, imgH, boxW, boxH);
        ObjectPosition p = position == null ? ObjectPosition.CENTER : position;
        return new ImagePlacement(p.x(boxW - size[0]), p.y(boxH - size[1]), size[0], size[1]);
    }
}
