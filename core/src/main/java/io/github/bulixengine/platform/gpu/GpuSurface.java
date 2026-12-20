package io.github.bulixengine.platform.gpu;

import org.jetbrains.annotations.ApiStatus;

/**
 * 描画器が描く面（M6f-7A で装置の契約にした）: 装置（{@link #device()}）と、文脈の切り替え・提示・共有のフェンス・GPU の時間の計測など
 * 窓の系やドライバに結び付く処理。エンジンの描画器は API に依らない描画をこの上に組み、窓も GL・Vulkan の型も持たない。面は
 * {@link GpuBackendProvider#openSurface}（窓の無い面）か窓の描画先（{@code PresentTarget#surface}）が作り、描画器が閉じる。
 * 呼ぶのは描画器の 1 本のスレッドだけ。
 */
@ApiStatus.AvailableSince("2.0")
public interface GpuSurface extends AutoCloseable {
    /** この面の装置。 */
    GpuDevice device();

    /** 面の文脈を今のスレッドで使えるようにする（入れ子にしてよい。{@link #exit} と対）。 */
    default void enter() {}

    /** {@link #enter} の対（外側の {@code exit} で前の文脈へ戻す）。 */
    default void exit() {}

    /** GPU の実行時間の計測を始める。計測できれば真。 */
    default boolean enableGpuTiming() { return false; }

    /** 最後に測れた 1 フレームの GPU の時間（ミリ秒。まだ無ければ負）。 */
    default double lastGpuMillis() { return -1; }

    /** 測れた GPU の時間（ナノ秒）を知らせる先（ビューの段の計測器。既定は知らせない）。 */
    default void onGpuTime(java.util.function.LongConsumer nanos) {}

    /** 1 フレームの描画の命令の前に呼ぶ（GPU の時間の計測の始まり）。 */
    default void beginTiming() {}

    /** 1 フレームの描画の命令の後に呼ぶ。 */
    default void endTiming() {}

    /** 描き終えたフレームをホストが読めるようにする（ホストと共有する面ならフェンスを置く）。 */
    default void publishFrame() {}

    /** {@link #publishFrame} で置いたフェンスまでホスト側で待つ。 */
    default void waitForRender() {}

    /** ホストのコンテキストが置いたフェンス（GL なら {@code GLsync}）を、このコンテキストの以後の命令に待たせる。対応しない実装は何もしない。 */
    default void waitForHost(long fence) {}

    /** 出した命令を全て終えるまで待つ。 */
    default void finish() {}

    /** 窓の面なら、描画器の色のテクスチャ {@code colorTarget}（{@code width × height}、行は上から）を窓へ出す。窓の無い面は何もしない。 */
    default void present(GpuTexture colorTarget, int width, int height) {}

    /** 窓の面なら、窓が閉じるよう求められたか。 */
    default boolean shouldClose() { return false; }

    /** 窓の面なら、窓の系の出来事を処理する。 */
    default void pollEvents() {}

    /** 窓の面なら、窓のネイティブのハンドル（無ければ 0）。 */
    default long windowHandle() { return 0L; }

    /** 面の資源（自前の文脈なら文脈も）を消す。共有の文脈とホストの装置は消さない。 */
    @Override
    default void close() {}
}
