package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.GpuSurface;

/**
 * GL のコンテキスト（{@link GlPlatform}）の上の {@link GpuSurface}: {@link GlDevice} の所有・コンテキストの切り替え・
 * 表示（blit + swap）・ホストとの共有のフェンス・GPU の時間の問い合わせだけを担う。描く命令の組み立ては
 * エンジンの描画器が持つ（M6f-7A: 描画器はエンジンが面の上に組む）。GL は口 {@link GlApi} だけで呼ぶ（計画書 §3.8 M6c ③）。
 *
 * <p>受け取ったコンテキストの持ち主になる（作る途中で失敗したときも消す）。GL の物は {@link #drawn} が持ち、コンテキストを現在にして逆順に消して
 * から、コンテキストを消す。どれかが投げても残りを消す（M6a-14）。</p>
 */
public final class GlSurface implements GpuSurface {
    private static final int GPU_QUERY_RING = 4;

    private final GlPlatform platform;
    private final GlApi gl;
    private final boolean hostManaged;
    /** コンテキストと、その中の物（{@link #drawn} を消す手順）。 */
    private final OwnedResources mine = new OwnedResources();
    /** このコンテキストの GL の物（コンテキストを現在にして消す）。 */
    private final OwnedResources drawn = new OwnedResources();
    private final GlDevice device;
    private int blitFbo;
    private int enterDepth;
    private int[] gpuQueries;
    private final boolean[] gpuQueryPending = new boolean[GPU_QUERY_RING];
    private final int[] framebufferSize = new int[2];
    private int gpuQueryNext;
    private boolean gpuQueryOpen;
    private volatile double lastGpuMs = -1;
    private long renderFence;

    /** GPU の実行時間を知らせる先（ビューの段の計測器。M6f-4C・M6f-7A）。 */
    private volatile java.util.function.LongConsumer gpuTime = ns -> { };

    @Override
    public void onGpuTime(java.util.function.LongConsumer nanos) {
        this.gpuTime = java.util.Objects.requireNonNull(nanos);
    }

    /** 作った直後（このコンテキストが現在）の {@code platform} を受け、GL の物を作ってから前のコンテキストへ戻す。 */
    public GlSurface(GlPlatform platform) {
        this.platform = mine.own(platform);
        this.enterDepth = 1; // 作った直後はこのコンテキストが現在
        mine.own(this::closeDrawn);
        try {
            this.gl = platform.gl();
            this.hostManaged = platform.hostManaged();
            try {
                if (hostManaged) drawn.own(gl::glFinish); // 最後に、消した命令をホストの側から見えるようにする
                drawn.own(this::dropRenderFence);
                gl.glBindVertexArray(GlNames.vertexArray(gl, drawn));
                this.device = drawn.own(new GlDevice(gl));
                this.device.shareGroup(platform.shareGroup());
                this.device.setExclusiveContext(true); // 自前のコンテキスト（ホストの文脈とは別。ホスト共有時も enter/exit で切り替える）
                if (hostManaged) gl.glFinish();
            } finally {
                exit();
            }
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    /** GL の物を消す。コンテキストを現在にできなければ何も消さない（ほかのコンテキストの同じ番号の物を消さない。コンテキストと一緒に消える）。 */
    private void closeDrawn() {
        enter();
        try {
            drawn.close();
        } finally {
            exit();
        }
    }

    private void dropRenderFence() {
        long fence = renderFence;
        renderFence = 0;
        if (fence != 0) gl.glDeleteSync(fence);
    }

    @Override
    public GpuDevice device() {
        return device;
    }

    @Override
    public void enter() {
        if (enterDepth == 0) platform.enter();
        enterDepth++;
    }

    @Override
    public void exit() {
        if (enterDepth == 0 || --enterDepth > 0) return;
        platform.exit();
    }

    @Override
    public boolean enableGpuTiming() {
        if (mine.isClosed() || !(gl.version(3, 3) || gl.extension("GL_ARB_timer_query"))) return false;
        if (gpuQueries != null) return true;
        enter();
        OwnedResources made = new OwnedResources();
        try {
            int[] queries = new int[GPU_QUERY_RING];
            for (int i = 0; i < GPU_QUERY_RING; i++) queries[i] = GlNames.query(gl, made);
            drawn.own(made);
            gpuQueries = queries; // 全て作れてから使う
        } catch (RuntimeException | Error e) {
            made.closeAfter(e);
            throw e;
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
            gpuTime.accept(ns);
        }
    }

    @Override
    public void beginTiming() {
        if (gpuQueries == null) return;
        gpuCollect();
        if (gpuQueryPending[gpuQueryNext]) return;
        gpuQueryOpen = true;
        gl.glBeginQuery(GL_TIME_ELAPSED, gpuQueries[gpuQueryNext]);
    }

    @Override
    public void endTiming() {
        if (!gpuQueryOpen) return;
        gpuQueryOpen = false;
        gl.glEndQuery(GL_TIME_ELAPSED);
        gpuQueryPending[gpuQueryNext] = true;
        gpuQueryNext = (gpuQueryNext + 1) % GPU_QUERY_RING;
    }

    @Override
    public void publishFrame() {
        if (!hostManaged) return;
        dropRenderFence();
        if (!gl.version(3, 2)) {
            gl.glFinish();
            return;
        }
        renderFence = gl.glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        gl.glFlush();
    }

    @Override
    public void waitForRender() {
        if (mine.isClosed() || renderFence == 0) return;
        gl.glWaitSync(renderFence, 0, GL_TIMEOUT_IGNORED);
    }

    @Override
    public void waitForHost(long fence) {
        if (mine.isClosed() || fence == 0L || !gl.version(3, 2)) return;
        enter();
        try {
            gl.glWaitSync(fence, 0, GL_TIMEOUT_IGNORED);
        } finally {
            exit();
        }
    }

    @Override
    public void finish() {
        if (mine.isClosed()) return;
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
            if (blitFbo == 0) blitFbo = GlNames.framebuffer(gl, drawn);
            int texId = (int) device.nativeHandle(colorTarget);
            // 自前の窓のコンテキストなので、フレームの外の状態はいつも同じ（窓の描画先・鋏なし・混ぜない）: 問い合わせずに使い、そこへ戻す
            try {
                gl.glBindFramebuffer(GL_READ_FRAMEBUFFER, blitFbo);
                gl.glFramebufferTexture2D(GL_READ_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texId, 0);
                // RHI の描画先は行を上から持ち、ウィンドウ（既定の描画先）は下から: 上下を返すのはここだけ（M9-2G）
                gl.glBlitFramebuffer(0, 0, width, height, 0, framebufferSize[1], framebufferSize[0], 0, GL_COLOR_BUFFER_BIT, GL_NEAREST);
            } finally {
                gl.glBindFramebuffer(GL_FRAMEBUFFER, 0);
            }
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
        mine.close();
    }
}
