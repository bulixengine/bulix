package io.github.bulixengine.core.l1_base.raster;

/**
 * 書き換えない画素の中身の名前（{@link Pixmap#content}。BX-396）と、その持ち主への口。名前の等しい面は画素も等しいので、GPU のテクスチャをビューの間で
 * 分け合う鍵になる。GPU の側は、いつ手放してよいかをここで聞く（描く側だけの使った時の表を別に作らない）。どのスレッドからでもよい。
 */
public interface ImageContent {
    /** 今どこかのビューが描いているか（そのビューの直近の描画が引いた。範囲だけの描き直しで塗らなかった画像も含む）。 */
    boolean shown();

    /** 最後に描いた描画の番号（ビューの間で通し）。 */
    long drawn();

    /** 使うビューが 1 つも無くなったか（もう引かれない）。 */
    boolean released();

    /** 元の画像から作った一部か（切り出し・向きの直し）。{@link #shown} は元の画像の答えなので、この一部がまだ描かれているとは限らない。 */
    default boolean isPart() { return false; }
}
