package io.github.bulixengine.spi.window;

import io.github.bulixengine.spi.gpu.GpuSurface;
import org.jetbrains.annotations.ApiStatus;

import java.util.function.Consumer;

/**
 * CPU の描画先で開く窓 1 つを、開いたまま GPU の描画先に替える口（BX-407C）。GPU の装置の用意は時間が掛かるので、窓のスレッドの外で済ませ
 * （{@link #prepare}）、窓に触るのは最後の {@link #attach} だけにする。用意は窓を開くのと同時に始まり、用意の間も、窓は
 * CPU で描いて出来事に答え続ける。窓の系が {@link WindowSystem#gpuUpgrade()} で渡し、エンジンは 1 つの窓に 1 度だけ使う。
 */
@ApiStatus.AvailableSince("2.0")
public interface GpuUpgrade {
    /**
     * 窓に触らずに GPU の面を作り、{@code use} に渡す。窓のスレッドではないスレッドで 1 度呼ぶ（窓は、まだ開いている途中のことがある）。
     *
     * <p>{@code use} は、窓が面を受け取る（{@link #attach} が戻る）か、要らないと決まるまで戻らない。要らないときは {@code use} の中で面を閉じる。
     * 面はその間、{@link GpuSurface#enter} と {@link GpuSurface#exit} の間だけこのスレッドに結ばれ、外では窓のスレッドが {@link #attach} で
     * 受け取れる。用意のためだけの物（見えない窓ほか）は {@code use} が戻ってから消す。</p>
     *
     * @throws RuntimeException 面を作れない（{@code use} は呼ばない。窓は CPU の描画先のまま）
     */
    void prepare(Consumer<? super GpuSurface> use);

    /**
     * {@link #prepare} が渡した面を、同じ系が {@link WindowSpec.Render#SOFTWARE} で開いた {@code window} につなぐ。窓のスレッドで、{@code use} が戻る前に 1 度呼ぶ。戻った後の {@link PlatformWindow#target()} は、
     * その面を持つ GPU の描画先。画面には、面を次に出すまで、前に出した画素が残る。
     *
     * @throws RuntimeException つなげない（面は用意のスレッドへ返し、窓は CPU の描画先のまま使える）
     */
    void attach(PlatformWindow window);
}
