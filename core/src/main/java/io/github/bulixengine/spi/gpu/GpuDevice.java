package io.github.bulixengine.spi.gpu;

import io.github.bulixengine.spi.gpu.description.BufferDesc;
import io.github.bulixengine.spi.gpu.description.PipelineDesc;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import org.jetbrains.annotations.ApiStatus;

/**
 * 描画 API 中立のデバイス（ENGINE_REARCHITECTURE_PLAN BX-092）。OpenGL・Vulkan の型は一切出さない。
 *
 * <p>設計規則: ①粒度は「パス」と「バッチ」（図形ごとの口は無い）②状態は明示（ブレンド・シザー・描画先は記述子と引数で渡す。
 * 「現在の GL 状態」に依らない）③座標は左上原点・事前乗算アルファで 1 つ（API ごとの違いはデバイス実装が吸収する）
 * ④デバイスの呼び出しは 1 本の描画スレッドから。</p>
 */
@ApiStatus.AvailableSince("2.0")
public interface GpuDevice extends AutoCloseable {
    GpuCaps caps();

    GpuBuffer createBuffer(BufferDesc desc);

    /**
     * {@link GpuBuffer#map()} が呼び手の direct バッファ {@code memory}（容量は {@code desc.size()}）そのものになるバッファ。CPU の写しを別に
     * 持たないので、呼び手が既に持つ中身を写し直さずに送れる。中身は {@link GpuBuffer#markDirty} で印を付けた範囲だけが、使う描画命令を積むときに
     * {@code memory} から読まれる。印を付けてから、それを使うフレームを積み終えるまで、描くのに使う範囲を書き換えないこと（使わない範囲は書いてよい）。
     */
    GpuBuffer createBuffer(BufferDesc desc, java.nio.ByteBuffer memory);

    GpuTexture createTexture(TextureDesc desc);

    /**
     * 画像: 中身 {@code pixels}（{@link GpuFrame#upload} と同じ並びで全面）の決まった、書き換えないテクスチャを作る（BX-396）。開いたフレームの
     * 間に、パスの外で呼ぶ。戻った時点から、このフレームの命令も、同じ組（{@link #shareGroup}）の別の装置も読める（作ったフレームの提出に
     * 失敗しても中身は残る）。描画先・{@link GpuFrame#upload} と {@link GpuFrame#copy} の先にはしない。形式は RGBA8 と RGBA8_SRGB。
     */
    GpuTexture createImage(TextureDesc desc, java.nio.ByteBuffer pixels);

    /**
     * 同じ組の装置が作った（か、これで分け合った）、まだ閉じていないテクスチャ {@code texture} を、この装置で使うための物を返す（写さない。パスの外で
     * 呼ぶ。フレームの間でも外でもよい）。GPU の実体は、最後の 1 つを閉じ、それぞれの装置が使い終えた後に壊れる。分け合えるのは次の 2 つ:
     *
     * <ul>
     *   <li>{@link #createImage} の画像。中身は変わらないので、どの装置からいつ読んでもよい。</li>
     *   <li>{@link #createTexture} の色の描画先（1 画素 1 サンプル）。中身は 1 つで、使う範囲（{@link GpuTexture#use}）は物ごと。命令が 1 本の列に
     *       並ぶ（同じ文脈・同じキューで、フレームを終えた順に動く）装置の間だけで使い、後のフレームは前のフレームが描いたものを見る（BX-403）。</li>
     * </ul>
     */
    GpuTexture shareTexture(GpuTexture texture);

    /** 物を分け合える装置の組の鍵（{@code equals} で比べる）。鍵の等しい装置の間で {@link #shareTexture} と {@link #sharePipeline} が使える。既定は自分だけ。 */
    default Object shareGroup() {
        return this;
    }

    /**
     * ホストが持つテクスチャを包む（コピーなし。閉じてもホストのテクスチャは消さない）。{@code nativeHandle} は GL ならテクスチャの名前、Vulkan なら
     * 同じ {@code VkDevice} の {@code VkImage}（{@code R8G8B8A8_UNORM}・{@code SAMPLED}。{@code SHADER_READ_ONLY_OPTIMAL} の配置で置いておく）。
     */
    GpuTexture wrapExternal(long nativeHandle, int width, int height);

    GpuPipeline createPipeline(PipelineDesc desc);

    /**
     * 同じ組の装置が作った（か、これで分け合った）、まだ閉じていない描く口 {@code of} と、シェーダーの組み立てを分け合って {@code desc} の描く口を作る
     * （BX-403。シェーダーと頂点の並びは {@code of} と同じで、重ね方などは違ってよい）。組み立てた物は、最後の 1 つを閉じ、それぞれの装置が使い終えた後に
     * 壊れる。既定は、分け合わずに自分で組み立てる。
     */
    default GpuPipeline sharePipeline(PipelineDesc desc, GpuPipeline of) {
        return createPipeline(desc);
    }

    /** リングの面を進める。フェンス待ちはここだけ。 */
    GpuFrame beginFrame();

    /** 結果をホストへ渡すための、API 固有のテクスチャ名（{@code TextureHandle} の中身）。 */
    long nativeHandle(GpuTexture texture);

    /**
     * GPU が同時に処理しうるフレームの数（{@link #beginFrame} のリングの段数。BX-313H）。あるフレームで使った資源は、その後にこの数だけ
     * {@link #beginFrame} を進めると GPU が使い終えている。閉じた資源の実体はそれまで残りうるので、予算の会計はそれまで数える。
     */
    default int framesInFlight() {
        return 3;
    }

    /** 記録列（texel buffer / SSBO）1 本に載せられる最大バイト数。 */
    default long maxBufferBytes() {
        return 64L * 1024 * 1024;
    }

    @Override
    void close();
}
