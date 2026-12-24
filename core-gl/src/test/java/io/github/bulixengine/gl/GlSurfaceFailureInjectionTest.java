package io.github.bulixengine.gl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.LoadOp;
import io.github.bulixengine.platform.gpu.TextureDesc;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * GL の面（窓の面と、ホストと共有する面）を作る・使う・閉じる間の全ての GL と窓の口の呼び出しを 1 つずつ失敗させる（M6a-14）。どの位置で失敗しても、
 * 残る物 0・コンテキストの状態の差 0・コンテキストを閉じた回数 1 で、ホストのコンテキストが現在に戻る。
 */
class GlSurfaceFailureInjectionTest {
    /** 窓の口の偽物: 今のコンテキストと閉じた回数を数え、呼び出しを {@link FaultyGl} と同じ番号で失敗させる。 */
    private static final class Platform implements GlPlatform {
        final FaultyGl gl;
        final boolean shared;
        boolean current = true;
        int closes, swaps;

        Platform(FaultyGl gl, boolean shared) {
            this.gl = gl;
            this.shared = shared;
        }

        @Override public GlApi gl() { return gl.api; }
        @Override public boolean hostManaged() { return shared; }
        @Override public void enter() { gl.step("enter", true, () -> current = true); } // 投げたら切り替わっていない
        @Override public void exit() { gl.step("exit", false, () -> current = !shared); }
        @Override public void framebufferSize(int[] out) { gl.step("framebufferSize", false, () -> out[0] = out[1] = 8); }
        @Override public void swapBuffers() { gl.step("swapBuffers", false, () -> swaps++); }
        @Override public boolean shouldClose() { return false; }
        @Override public void pollEvents() { }
        @Override public long windowHandle() { return 1; }
        @Override public void close() { gl.step("close", false, () -> closes++); }
    }

    private GlSurface surface;
    private boolean closing;

    private void life(Platform platform) {
        GlSurface s = surface = new GlSurface(platform);
        s.enter();
        GpuTexture color;
        try {
            color = s.device().createTexture(TextureDesc.rgba8(8, 8, true));
        } finally {
            s.exit();
        }
        s.enableGpuTiming();
        for (int i = 0; i < 3; i++) {
            s.enter();
            try {
                s.beginTiming();
                GpuFrame f = s.device().beginFrame();
                try {
                    f.beginPass(color, LoadOp.CLEAR, 0, null).end();
                } finally {
                    f.end();
                }
                s.endTiming();
                s.publishFrame();
            } finally {
                s.exit();
            }
            s.waitForHost(5);
            s.waitForRender();
            if (!platform.shared) s.present(color, 8, 8);
        }
        s.finish();
        closing = true;
        s.close();
    }

    @Test void everyCallOfAWindowSurfaceMayFail() { failEveryCall(false); }

    @Test void everyCallOfASharedSurfaceMayFail() { failEveryCall(true); }

    private void failEveryCall(boolean shared) {
        Platform whole = new Platform(new FaultyGl(true, false), shared);
        life(whole);
        check(whole, "失敗なし");
        assertEquals(shared ? 0 : 3, whole.swaps);
        assertTrue(whole.gl.calls > 200, "呼び出しの数: " + whole.gl.calls);

        List<String> wrong = new ArrayList<>();
        for (int at = 1; at <= whole.gl.calls; at++) {
            Platform p = new Platform(new FaultyGl(true, false), shared);
            p.gl.failAt = at;
            surface = null;
            closing = false;
            FaultyGl.Injected injected = assertThrows(FaultyGl.Injected.class, () -> life(p));
            String when = at + " 番目の失敗 " + injected.getMessage();
            try {
                assertEquals(!shared, p.current, when + ": 現在のコンテキスト");
                if (surface != null) {
                    surface.close();
                    surface.close();
                }
                if (closing && injected.getMessage().equals("enter")) {
                    // 閉じるときにコンテキストへ切り替えられない: 何も消さずに（ほかのコンテキストの同じ番号の物を消さない）コンテキストごと閉じる
                    assertEquals(1, p.closes, when);
                    assertEquals(List.of(), p.gl.misuse, when);
                } else {
                    check(p, when);
                }
            } catch (AssertionError | RuntimeException e) {
                wrong.add(when + " → " + String.valueOf(e.getMessage()).replace('\n', ' '));
            }
        }
        assertEquals(0, wrong.size(), () -> wrong.size() + " 箇所: " + String.join("\n", wrong.subList(0, Math.min(12, wrong.size()))));
    }

    private static void check(Platform p, String when) {
        p.gl.assertNothingLeft(when);
        assertEquals(1, p.closes, when + ": コンテキストを閉じた回数");
        p.gl.state.remove("vertexArray"); // 面の頂点の配列は、消すまで結んだまま
        p.gl.assertHostState(when);
    }
}
