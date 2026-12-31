package io.github.bulixengine.core.l1_base.media.image_request;

/**
 * 画像 1 つを引いた結果（BX-397）: 読めたなら固有の画素数（見せる向きの幅と高さ。寸法を持たない SVG は 0）、読めなければ {@link #FAILED}。
 */
public record ImageResult(int width, int height) {
    /** 無い・取れない・画像でない。 */
    public static final ImageResult FAILED = new ImageResult(-1, -1);

    /** 画像として読めたか。 */
    public boolean loaded() {
        return this != FAILED;
    }
}
