package io.github.bulixengine.core.paint.gl;

import static io.github.bulixengine.core.paint.gl.Gl.*;

import io.github.bulixengine.core.diag.PipelineStage;
import io.github.bulixengine.core.diag.StageProfiler;
import io.github.bulixengine.core.kernel.gpu.rhi.GpuDevice;
import io.github.bulixengine.core.kernel.gpu.rhi.GpuTexture;
import io.github.bulixengine.core.paint.gpu.GpuSurfaceHost;

/**
 * GL のコンテキスト（{@link GlPlatform}）の上の {@link GpuSurfaceHost}: {@link GlDevice} の所有・コンテキストの切り替え・
 * 表示（blit + swap）・ホストとの共有のフェンス・GPU の時間の問い合わせだけを担う。描く命令の組み立ては
 * {@link io.github.bulixengine.core.paint.gpu.GpuRenderBackend} が持つ。GL は口 {@link GlApi} だけで呼ぶ（計画書 §3.8 M6c ③）。
 */
final class GlSurface implements GpuSurfaceHost {
    private static final int GPU_QUERY_RING = 4;

    private final GlPlatform platform;
    private final GlApi gl;
    private final boolean hostManaged;
    private GlDevice device;
    private int vao;
    private int blitFbo;
    private int enterDepth;
    private int[] gpuQueries;
    private final boolean[] gpuQueryPending = new boolean[GPU_QUERY_RING];
    private final int[] framebufferSize = new int[2];
    private int gpuQueryNext;
    private boolean gpuQueryOpen;
    private volatile double lastGpuMs = -1;
    private long renderFence;
    private boolean closed;

    /** 作った直後（このコンテキストが現在）の {@code platform} を受け、GL の物を作ってから前のコンテキストへ戻す。 */
    /** GPU の実行時間を記録する計測器（ビューのもの。M6f-4C）。 */
    private volatile StageProfiler profiler = StageProfiler.OFF;

    void profiler(StageProfiler p) {
        this.profiler = java.util.Objects.requireNonNull(p);
    }

    GlSurface(GlPlatform platform) {
        this.platform = platform;
        this.gl = platform.gl();
        this.hostManaged = platform.hostManaged();
        try {
            this.vao = gl.glGenVertexArrays();
            gl.glBindVertexArray(vao);
            this.device = new GlDevice(gl);
            this.device.setExclusiveContext(true); // 自前のコンテキスト（ホストの文脈とは別。ホスト共有時も enter/exit で切り替える）
            if (hostManaged) gl.glFinish();
        } catch (RuntimeException | Error e) {
            platform.exit();
            close();
            throw e;
        }
        platform.exit();
    }

    @Override
    public GpuDevice device() {
        return device;
    }

    @Override
    public void enter() {
        if (enterDepth++ > 0) return;
        platform.enter();
    }

    @Override
    public void exit() {
        if (--enterDepth > 0) return;
        enterDepth = 0;
        platform.exit();
    }

    @Override
    public boolean enableGpuTiming() {
        if (closed || !(gl.version(3, 3) || gl.extension("GL_ARB_timer_query"))) return false;
        if (gpuQueries != null) return true;
        enter();
        try {
            gpuQueries = new int[GPU_QUERY_RING];
            for (int i = 0; i < GPU_QUERY_RING; i++) gpuQueries[i] = gl.glGenQueries();
        } finally {
            exit();
        }
        return true;
    }

    @Override
    public double lastGpuMillis() {
        return lastGpuMs;
    }

    private void gpuCollect() {
        for (int i = 0; i < GPU_QUERY_RING; i++) {
            if (!gpuQueryPending[i]) continue;
            if (gl.glGetQueryObjecti(gpuQueries[i], GL_QUERY_RESULT_AVAILABLE) == GL_FALSE) continue;
            long ns = gl.glGetQueryObjecti64(gpuQueries[i], GL_QUERY_RESULT);
            gpuQueryPending[i] = false;
            lastGpuMs = ns / 1e6;
            profiler.record(PipelineStage.GPU, ns);
        }
    }

    @Override
    public void beginTiming() {
        if (gpuQueries == null) return;
        gpuCollect();
        if (gpuQueryPending[gpuQueryNext]) return;
        gl.glBeginQuery(GL_TIME_ELAPSED, gpuQueries[gpuQueryNext]);
        gpuQueryOpen = true;
    }

    @Override
    public void endTiming() {
        if (!gpuQueryOpen) return;
        gl.glEndQuery(GL_TIME_ELAPSED);
        gpuQueryOpen = false;
        gpuQueryPending[gpuQueryNext] = true;
        gpuQueryNext = (gpuQueryNext + 1) % GPU_QUERY_RING;
    }

    @Override
    public void publishFrame() {
        if (!hostManaged) return;
        if (renderFence != 0) {
            gl.glDeleteSync(renderFence);
            renderFence = 0;
        }
        if (!gl.version(3, 2)) {
            gl.glFinish();
            return;
        }
        renderFence = gl.glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        gl.glFlush();
    }

    @Override
    public void waitForRender() {
        if (closed || renderFence == 0) return;
        gl.glWaitSync(renderFence, 0, GL_TIMEOUT_IGNORED);
    }

    @Override
    public void waitForHost(long fence) {
        if (closed || fence == 0L || !gl.version(3, 2)) return;
        enter();
        try {
            gl.glWaitSync(fence, 0, GL_TIMEOUT_IGNORED);
        } finally {
            exit();
        }
    }

    @Override
    public void finish() {
        if (closed) return;
        enter();
        try {
            gl.glFinish();
        } finally {
            exit();
        }
    }

    @Override
    public void present(GpuTexture colorTarget, int width, int height) {
        if (hostManaged) throw new IllegalStateException("共有コンテキストには表示するウィンドウが無い");
        enter();
        try {
            platform.framebufferSize(framebufferSize);
            if (blitFbo == 0) blitFbo = gl.glGenFramebuffers();
            int texId = (int) device.nativeHandle(colorTarget);
            int prevRead = gl.glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
            int prevDraw = gl.glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
            boolean scissor = gl.glIsEnabled(GL_SCISSOR_TEST);
            boolean blend = gl.glIsEnabled(GL_BLEND);
            gl.glBindFramebuffer(GL_READ_FRAMEBUFFER, blitFbo);
            gl.glFramebufferTexture2D(GL_READ_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texId, 0);
            gl.glBindFramebuffer(GL_DRAW_FRAMEBUFFER, 0);
            gl.glDisable(GL_SCISSOR_TEST);
            gl.glDisable(GL_BLEND);
            // RHI の描画先は行を上から持ち、ウィンドウ（既定の描画先）は下から: 上下を返すのはここだけ（M9-2G）
            gl.glBlitFramebuffer(0, 0, width, height, 0, framebufferSize[1], framebufferSize[0], 0, GL_COLOR_BUFFER_BIT, GL_NEAREST);
            if (blend) gl.glEnable(GL_BLEND);
            if (scissor) gl.glEnable(GL_SCISSOR_TEST);
            gl.glBindFramebuffer(GL_READ_FRAMEBUFFER, prevRead);
            gl.glBindFramebuffer(GL_DRAW_FRAMEBUFFER, prevDraw);
            platform.swapBuffers();
        } finally {
            exit();
        }
    }

    @Override
    public boolean shouldClose() {
        return platform.shouldClose();
    }

    @Override
    public void pollEvents() {
        platform.pollEvents();
    }

    @Override
    public long windowHandle() {
        return platform.windowHandle();
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        enter();
        try {
            if (blitFbo != 0) {
                gl.glDeleteFramebuffers(blitFbo);
                blitFbo = 0;
            }
            if (vao != 0) {
                gl.glDeleteVertexArrays(vao);
                vao = 0;
            }
            if (gpuQueries != null) {
                for (int q : gpuQueries) gl.glDeleteQueries(q);
                gpuQueries = null;
            }
            if (renderFence != 0) {
                gl.glDeleteSync(renderFence);
                renderFence = 0;
            }
            if (device != null) {
                device.close();
                device = null;
            }
            if (hostManaged) gl.glFinish();
        } finally {
            exit();
            platform.close();
        }
    }
}
