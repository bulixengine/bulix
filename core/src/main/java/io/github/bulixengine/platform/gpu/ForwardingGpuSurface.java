package io.github.bulixengine.platform.gpu;

import org.jetbrains.annotations.ApiStatus;

import java.util.function.LongConsumer;

/**
 * 別の面へ全てを渡す {@link GpuSurface}（M6f-7A）。窓の系が面の一部の振る舞い（提示の前に窓の飾りを描く・閉じるときに窓も閉じる）を
 * 足すときに、変える口だけを上書きして使う。
 */
@ApiStatus.AvailableSince("2.0")
public abstract class ForwardingGpuSurface implements GpuSurface {
    private final GpuSurface delegate;

    protected ForwardingGpuSurface(GpuSurface delegate) {
        if (delegate == null) throw new IllegalArgumentException("delegate が無い");
        this.delegate = delegate;
    }

    /** 渡す先の面。 */
    protected final GpuSurface delegate() {
        return delegate;
    }

    @Override public GpuDevice device() { return delegate.device(); }
    @Override public void enter() { delegate.enter(); }
    @Override public void exit() { delegate.exit(); }
    @Override public boolean enableGpuTiming() { return delegate.enableGpuTiming(); }
    @Override public double lastGpuMillis() { return delegate.lastGpuMillis(); }
    @Override public void onGpuTime(LongConsumer nanos) { delegate.onGpuTime(nanos); }
    @Override public void beginTiming() { delegate.beginTiming(); }
    @Override public void endTiming() { delegate.endTiming(); }
    @Override public void publishFrame() { delegate.publishFrame(); }
    @Override public void waitForRender() { delegate.waitForRender(); }
    @Override public void waitForHost(long fence) { delegate.waitForHost(fence); }
    @Override public void finish() { delegate.finish(); }
    @Override public void present(GpuTexture colorTarget, int width, int height) { delegate.present(colorTarget, width, height); }
    @Override public boolean shouldClose() { return delegate.shouldClose(); }
    @Override public void pollEvents() { delegate.pollEvents(); }
    @Override public long windowHandle() { return delegate.windowHandle(); }
    @Override public void close() { delegate.close(); }
}
