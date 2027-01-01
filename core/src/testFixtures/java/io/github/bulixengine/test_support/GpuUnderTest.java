package io.github.bulixengine.test_support;

import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import org.junit.jupiter.api.Assumptions;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * 検証する GPU の描画器。OpenGL と Vulkan の違いはこの 3 つの値だけで、検証の側は装置を区別しない。描画器を開く手順と、装置の無い環境で試験を
 * 中断する手順は、ここだけに書く。中断するのは描画器を作れなかったときだけで、描く途中の失敗は試験の失敗になる。
 *
 * @param name       知らせに書く名前（{@code OpenGL}・{@code Vulkan}）
 * @param opener     描画器を作る口。装置が無ければ投げる
 * @param drawsOnCpu CPU で動く代用の装置（Mesa の llvmpipe・lavapipe）の描画器か
 */
public record GpuUnderTest(String name, Opener opener, Predicate<GpuRenderBackend> drawsOnCpu) {
    /** この JVM で 1 度でも開けた装置。後から開けなくなったら、装置が無いのではなく不具合。 */
    private static final Set<String> OPENED = ConcurrentHashMap.newKeySet();

    /** 描画器を作る口（幅・高さは CSS px、{@code dpr} は画素比）。 */
    @FunctionalInterface
    public interface Opener {
        GpuRenderBackend open(int width, int height, float dpr) throws Exception;
    }

    /** 描画器を作る。装置の無い環境なら、ここで試験を中断する。 */
    public GpuRenderBackend open(int width, int height, float dpr) {
        try {
            GpuRenderBackend b = opener.open(width, height, dpr);
            OPENED.add(name);
            return b;
        } catch (Throwable t) {
            if (OPENED.contains(name)) throw new AssertionError(name + " を開けていたのに、開けなくなった", t);
            return Assumptions.abort(name + " を使えない: " + t);
        }
    }

    /** 装置の無い環境なら、ここで試験を中断する。 */
    public void require() {
        open(8, 8, 1f).close();
    }

    /** 描画器を作って {@code check} に渡し、終わったら閉じる（画素比 1）。 */
    public void with(int width, int height, Consumer<GpuRenderBackend> check) {
        try (GpuRenderBackend b = open(width, height, 1f)) {
            check.accept(b);
        }
    }

    /** 差分で描いた画素と全面に描いた画素の、1 チャンネルに許す丸めの差。実物の GPU は 0、CPU で動く代用の装置は 1（BX-372）。 */
    public int rounding() {
        try (GpuRenderBackend b = open(8, 8, 1f)) {
            return drawsOnCpu.test(b) ? 1 : 0;
        }
    }
}
