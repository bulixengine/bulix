package io.github.bulixengine.gl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.platform.gpu.GpuSurface;
import io.github.bulixengine.platform.gpu.HostTurnContract;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * ホストの番の契約を、GL の偽物（{@link FaultyGl}）で確かめる（BX-398。筋書きは {@link HostTurnContract}）。ホストの GL の状態は、番の外ではいつも
 * ホストが置いた値のままで（走査の途中で呼ばれたホストからも見える）、描く命令を出す時点ではエンジンの要る値になっている。
 */
class GlHostTurnTest {
    /** ホストの文脈を借りる口の偽物（窓も文脈も作らない）。 */
    private static final class Borrowed implements GlPlatform {
        final FaultyGl gl;
        int depth, closes;

        Borrowed(FaultyGl gl) {
            this.gl = gl;
            this.depth = 1;
        }

        @Override public GlApi gl() { return gl.api; }
        @Override public boolean borrowed() { return true; }
        @Override public void enter() { depth++; }
        @Override public void exit() { depth--; }
        @Override public void framebufferSize(int[] out) { throw new AssertionError("窓は無い"); }
        @Override public void swapBuffers() { throw new AssertionError("窓は無い"); }
        @Override public boolean shouldClose() { return false; }
        @Override public void pollEvents() { }
        @Override public long windowHandle() { return 0; }
        @Override public void close() { closes++; }
    }

    private record Fake(FaultyGl gl, Borrowed[] platform) implements HostTurnContract.Gpu {
        Fake(boolean modern) {
            this(new FaultyGl(modern, true), new Borrowed[1]);
        }

        @Override public GpuSurface open() { return new GlSurface(platform[0] = new Borrowed(gl)); }
        @Override public void watch(Consumer<String> calls) { gl.watch = calls; }
        @Override public void failAt(int n) { gl.failAt = n; }
        @Override public int calls() { return gl.calls; }
        @Override public void assertHostState(String when) { gl.assertHostState(when); }

        @Override
        public void assertNothingLeft(String when) {
            gl.assertNothingLeft(when);
            if (platform[0] == null) return;
            assertEquals(1, platform[0].closes, when + ": 口を閉じた回数");
            assertEquals(0, platform[0].depth, when + ": 番に入ったまま");
        }
    }

    @Test
    void everyGlCallIsInsideTheTurnAndLeavesTheHostState() {
        HostTurnContract.check(() -> new Fake(true));
    }

    @Test
    void theSameOnTheOldestContext() {
        HostTurnContract.check(() -> new Fake(false));
    }

    /** ホストが自分の区間の GPU の時間を測り、問い合わせの結果の行き先のバッファを結んでいても、エンジンの測りは混ざらない。 */
    @Test
    void timingDoesNotTouchTheHostsQueries() {
        FaultyGl gl = new FaultyGl(true, true);
        GlSurface s = new GlSurface(new Borrowed(gl));
        assertTrue(s.enableGpuTiming());
        for (int i = 0; i < 6; i++) {
            s.beginTiming();
            s.endTiming();
        }
        assertEquals(null, gl.counts.get("glBeginQuery"));
        assertTrue(gl.counts.get("glQueryCounter") >= 8);
        gl.assertHostState("計測の後");
        s.close();
        gl.assertNothingLeft("閉じた後");
    }
}
