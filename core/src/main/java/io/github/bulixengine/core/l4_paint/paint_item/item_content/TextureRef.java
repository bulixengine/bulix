package io.github.bulixengine.core.l4_paint.paint_item.item_content;

/**
 * 外部（ホストが持つ）GPU テクスチャへの、描画 API に依存しない不透明な参照。ホストのテクスチャの口（{@code HostTextures#texture}）が項目ごとに
 * 返す（BX-323B ② で、文書の {@code src} に {@code texture:<handle>@<幅>x<高さ>?uv=…} と書いて描くたびに区切り直す独自の URL の形を消した。
 * 文書が GPU の番号を直に指す口は無い。決定 CH）。
 *
 * <p>{@code handle} の意味は描画バックエンドが決める（OpenGL ならテクスチャ名＝{@code GL_TEXTURE_2D}、Vulkan なら
 * ホストが払い出す ID など）。コアは数値としてしか扱わない。画素の中身は持たないので、ピクセル配列への読み戻し・複製をせず、
 * アイテムのアイコン・3D ビューの FBO・ミニマップのテクスチャをそのまま貼れる。</p>
 *
 * <p>{@code u0,v0,u1,v1} は貼る範囲（0〜1、<b>見た目の左上が原点</b>）。アトラスの 1 区画を貼るのに使う。
 * {@code flipY} は、テクスチャが下から上へ並んでいる（FBO へ描いたもの）ことを表す。範囲は見た目の向きのまま指定する。
 * テクスチャの補間・折り返しはホストが付けた設定のまま（ドット絵なら {@code GL_NEAREST}）。</p>
 *
 * @param width  テクスチャの幅（画素）。固有の大きさ・範囲の画素への換算に使う
 * @param height テクスチャの高さ（画素）
 */
public record TextureRef(long handle, int width, int height, float u0, float v0, float u1, float v1, boolean flipY) {
    public TextureRef(long handle, int width, int height) {
        this(handle, width, height, 0f, 0f, 1f, 1f, false);
    }

    /** 範囲の画素（幅）。 */
    public float regionWidth() {
        return (u1 - u0) * width;
    }

    public float regionHeight() {
        return (v1 - v0) * height;
    }

    public boolean isValid() {
        return handle > 0 && width > 0 && height > 0 && u1 > u0 && v1 > v0 && u0 >= 0 && v0 >= 0 && u1 <= 1.0001f && v1 <= 1.0001f;
    }
}
