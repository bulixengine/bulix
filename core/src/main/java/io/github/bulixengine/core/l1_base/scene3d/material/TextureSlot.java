package io.github.bulixengine.core.l1_base.scene3d.material;

/**
 * 材質に貼る画像 1 枚の持ち場。中身を書き換えても替わらず、利用者の取っ手と GPU のテクスチャは、この実体で同じ画像だと見分ける。材質と写しが持つのは
 * 中身のその時の版（{@link Texture3D}。不変）で、描いている途中のフレームには後の書き換えが見えない。
 */
public final class TextureSlot {
    /** 今の版（論理の側だけが読み書きする。描画の側は写しの材質から版を受け取る）。 */
    private Texture3D now;
    /** 捨てたか（論理の側が書き、描画の側が読む）。 */
    private volatile boolean disposed;

    TextureSlot(Texture3D first) {
        now = first;
    }

    public Texture3D now() { return now; }

    public void now(Texture3D next) { now = next; }

    /**
     * もう使わないと知らせる（{@code Scene3DWorld#disposeTexture}）。前に取った写しはまだ読めるので画素は残し、描画の側は、映す写しが使わなく
     * なったフレームで GPU のテクスチャを放す。
     */
    public void dispose() { disposed = true; }

    public boolean isDisposed() { return disposed; }
}
