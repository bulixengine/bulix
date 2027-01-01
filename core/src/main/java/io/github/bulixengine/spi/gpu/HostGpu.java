package io.github.bulixengine.spi.gpu;

import io.github.bulixengine.api.frame.GpuApi;
import org.jetbrains.annotations.ApiStatus;

import java.util.Objects;

/**
 * ホスト（ゲームなど）が既に持っている GPU の上に描く（{@code View.Builder#hostDevice(HostGpu)}。BX-398）。GPU へ命令する者は、ビューごとに次の
 * どれか 1 つだけで、2 つを並べて動かさない（足りないときに黙って別の選び方へ逃げることもしない）。
 *
 * <table>
 *   <caption>GPU へ命令する者の選び方</caption>
 *   <tr><th>選び方</th><th>書き方</th><th>命令する者</th></tr>
 *   <tr><td>自前</td><td>{@code hostDevice} を渡さない</td><td>エンジン（エンジンが自分の文脈・装置を持つ）</td></tr>
 *   <tr><td>場所を借りる</td><td>{@link #openGl}・{@link #vulkan}</td><td>エンジン（ホストの文脈・装置の中で描く。自分のものは作らない）</td></tr>
 *   <tr><td>ホストの描画エンジンに合わせる</td><td>{@link #device}</td><td>ホスト（{@link GpuDevice} をホストが自分の描画エンジンの上に作る）</td></tr>
 * </table>
 *
 * <p>どの形でも、GPU に触る仕事は全てホストの番（{@link HostTurn}）の中で動き、結果は {@code View#texture()} でコピーなしに返る。装置・文脈・キューは
 * ホストが所有し続ける（エンジンは壊さない。面を閉じた後も使える）。</p>
 *
 * <p>共通の約束: ①ビューを作る・描く（{@code View#frame}・{@code View#render}）・大きさを変えるのは、番がその場で動く所（ホストの描画スレッド）から
 * 呼ぶ。{@code close} はどのスレッドからでもよい。②描画から戻れば、結果のテクスチャをホストがそのまま読んでよい（同じ文脈・同じキューに後から出した命令が
 * 順に読む。待つ口は要らない）。読んでよいのは次の描画まで。③ホストが描いたテクスチャを要素の中身として渡せる（{@code HostDrawing#texture}）。
 * ほかの文脈・スレッドで描いたものなら、描き終わりの同期を添える。</p>
 */
@ApiStatus.AvailableSince("2.0")
public sealed interface HostGpu permits HostGpu.OpenGl, HostGpu.Vulkan, HostGpu.Device {

    /** 描く API（{@link GpuApi#GL}・{@link GpuApi#VULKAN}。ホストが装置を渡すなら {@link GpuApi#HOST}）。 */
    GpuApi api();

    /** GPU を使ってよい番。 */
    HostTurn turn();

    /**
     * OpenGL: 番 {@code turn} の中で現在の文脈で描く（OpenGL 3.2 以上。足りなければビューを作る所で理由つきの例外）。文脈を作った道具（GLFW・SDL・
     * EGL・WGL など）は問わず、窓の番号も要らない。エンジンが番の中で変えた GL の状態は、番の終わりに元へ戻し、
     * ホストが残した状態は描く結果に効かない（互換プロファイルの画素の転送の補正 {@code glPixelTransfer}・{@code glPixelMap} だけは、既定のまま渡す）。
     */
    static HostGpu openGl(HostTurn turn) {
        return new OpenGl(turn);
    }

    /**
     * Vulkan: ホストの {@code VkInstance}・{@code VkPhysicalDevice}・{@code VkDevice} とグラフィックスキュー。
     * Vulkan 1.1 以上で、グラフィックス対応のキューファミリを指すこと。エンジンは追加の拡張・機能を要求しない。
     * キューへ出す・装置を待つのは番 {@code turn} の中だけなので、ホストはその間だけ同じキューと装置を使わない（外部同期）。
     */
    static HostGpu vulkan(long instance, long physicalDevice, long device, int queueFamily, long queue, HostTurn turn) {
        return new Vulkan(instance, physicalDevice, device, queueFamily, queue, turn);
    }

    /**
     * ホストの描画エンジンに合わせる: ホストが自分の描画エンジンの上に作った装置 {@code device} へ、番 {@code turn} の中で命令する。エンジンは GL・Vulkan の
     * 実装のモジュールを使わない。シェーダーは {@link io.github.bulixengine.spi.gpu.description.ShaderProgram ShaderProgram} の GLSL か SPIR-V から作る。
     * {@code View#texture()} は {@link GpuDevice#nativeHandle} の値を返す。装置はホストが閉じる（エンジンは作った物だけを閉じる）。
     */
    static HostGpu device(GpuDevice device, HostTurn turn) {
        return new Device(device, turn);
    }

    /** {@link #openGl} の実体。 */
    record OpenGl(HostTurn turn) implements HostGpu {
        public OpenGl {
            Objects.requireNonNull(turn, "turn");
        }

        @Override public GpuApi api() { return GpuApi.GL; }
    }

    /** {@link #vulkan} の実体。 */
    record Vulkan(long instance, long physicalDevice, long device, int queueFamily, long queue, HostTurn turn) implements HostGpu {
        public Vulkan {
            if (instance == 0) throw new IllegalArgumentException("instance handle must be non-zero");
            if (physicalDevice == 0) throw new IllegalArgumentException("physicalDevice handle must be non-zero");
            if (device == 0) throw new IllegalArgumentException("device handle must be non-zero");
            if (queue == 0) throw new IllegalArgumentException("queue handle must be non-zero");
            if (queueFamily < 0) throw new IllegalArgumentException("queueFamily must be >= 0");
            Objects.requireNonNull(turn, "turn");
        }

        @Override public GpuApi api() { return GpuApi.VULKAN; }
    }

    /** {@link #device} の実体。 */
    record Device(GpuDevice device, HostTurn turn) implements HostGpu {
        public Device {
            Objects.requireNonNull(device, "device");
            Objects.requireNonNull(turn, "turn");
        }

        @Override public GpuApi api() { return GpuApi.HOST; }
    }
}
