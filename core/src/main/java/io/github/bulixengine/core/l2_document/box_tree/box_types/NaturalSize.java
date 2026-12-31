package io.github.bulixengine.core.l2_document.box_tree.box_types;

/**
 * 画像の固有の大きさ（CSS Images 3 §5.1 の natural dimensions と natural aspect ratio）。無い値は NaN。ラスタの画像は幅・高さ・比が揃い、
 * SVG は {@code width}・{@code height} の絶対の長さと {@code viewBox} の比だけを持つことがある（BX-323B ②）。
 */
public record NaturalSize(float width, float height, float ratio) {

    /** 画素数 {@code w × h} の画像（幅・高さ・比が揃う）。 */
    public static NaturalSize ofPixels(int w, int h) {
        return new NaturalSize(w, h, h > 0 ? (float) w / h : Float.NaN);
    }

    /** 固有の幅を持つか。 */
    public boolean hasWidth() {
        return width > 0;
    }

    /** 固有の高さを持つか。 */
    public boolean hasHeight() {
        return height > 0;
    }

    /** 固有の比を持つか。 */
    public boolean hasRatio() {
        return ratio > 0;
    }

    /** 解像度 {@code density}（{@code image-set()} の {@code 2x} なら 2）で割った大きさ（比は変えない）。 */
    public NaturalSize per(double density) {
        if (density == 1.0) return this;
        return new NaturalSize((float) (width / density), (float) (height / density), ratio);
    }
}
