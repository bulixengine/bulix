package io.github.bulixengine.gl;

/**
 * GL のコンテキストと、それを出す窓の口（計画書 §3.8 M6c ③）。コンテキストを作る・現在にする・表示する（swap）・窓のイベントを
 * 回す、だけを持ち、描く命令は {@link #gl()} の口から {@link GlSurface} と {@link GlDevice} が呼ぶ。実装は LWJGL のモジュール
 * （GLFW の窓。ホストのコンテキストと共有する形を含む）と、デスクトップのモジュール（FFM の WGL。後の段）。
 *
 * <p>作った直後はこのコンテキストが現在で、{@link GlSurface} が GL の物を作ってから {@link #exit()} で戻す。呼び出しは 1 つの
 * スレッドから行い、{@link #enter()}・{@link #exit()} の入れ子は {@link GlSurface} が数える。</p>
 */
public interface GlPlatform extends AutoCloseable {
    /** このコンテキストの関数の口。 */
    GlApi gl();

    /** ホストのコンテキストと共有するか（真なら窓を持たず、{@link #exit()} でホストのコンテキストへ戻す）。 */
    boolean hostManaged();

    /** 物（テクスチャ）を分け合うコンテキストの組の鍵（{@code equals} で比べる。既定は、どことも分け合わない）。 */
    default Object shareGroup() {
        return this;
    }

    /** このコンテキストを現在にする（それまで現在だったものは {@link #exit()} のために覚える）。 */
    void enter();

    /** {@link #enter()} の前のコンテキストへ戻す（ホストと共有するときだけ。自分の窓のコンテキストは現在のまま置く）。 */
    void exit();

    /** 窓の描画先の画素の大きさを {@code out[0]}・{@code out[1]} に書く。 */
    void framebufferSize(int[] out);

    /** 窓の裏の面を表へ出す。 */
    void swapBuffers();

    /** 窓が閉じるよう求められたか。 */
    boolean shouldClose();

    /** 窓のイベントを回す。 */
    void pollEvents();

    /** 窓の実装の番号（GLFW の窓など。窓が無ければ 0）。 */
    long windowHandle();

    /** コンテキストと窓を消す。GL の物は {@link GlSurface} が先に消してある。 */
    @Override
    void close();
}
