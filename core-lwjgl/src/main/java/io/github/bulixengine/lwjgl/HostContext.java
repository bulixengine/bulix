package io.github.bulixengine.lwjgl;

import io.github.bulixengine.gl.GlApi;
import io.github.bulixengine.gl.GlPlatform;
import io.github.bulixengine.platform.gpu.HostTurn;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;

/**
 * ホストのコンテキストをそのまま借りる {@link GlPlatform}（BX-398。{@link io.github.bulixengine.platform.gpu.HostGpu#openGl}）。窓もコンテキストも作らず、
 * 切り替えもしない: ホストの番の中で現在のコンテキストの関数を呼ぶだけ。GLFW には触らないので、コンテキストを作った道具を問わない。
 *
 * <p>LWJGL の関数は、スレッドに付いた能力（{@link GLCapabilities}）を通して呼ばれる。ホストが付けてあればそれを使い、LWJGL を使わずにコンテキストを
 * 作ったホストなら、初めの番で作ったものを番の間だけ付ける。</p>
 */
final class HostContext implements GlPlatform {
    private final HostTurn turn;
    private final LwjglGlApi gl;
    /** この番でスレッドに能力を付けたか（{@link #exit} が外す）。 */
    private boolean attached;

    /** 番 {@code turn} の中で呼ぶ。現在のコンテキストが OpenGL 3.2 に足りなければ投げる。 */
    HostContext(HostTurn turn) {
        this.turn = turn;
        GLCapabilities caps = current();
        if (caps == null) {
            try {
                caps = GL.createCapabilities(); // スレッドにも付く
            } catch (IllegalStateException none) {
                throw new IllegalStateException("ホストの番の中で、現在の GL のコンテキストが無い", none);
            }
            attached = true;
        }
        this.gl = new LwjglGlApi(caps);
        if (caps.OpenGL32) return;
        exit();
        throw new IllegalStateException("ホストのコンテキストが OpenGL 3.2 に満たない（3.2 以上のコンテキストで渡す）");
    }

    /** このスレッドに付いた能力（無ければ null。LWJGL は確かめる設定なら投げ、切ってあれば null を返す）。 */
    private static GLCapabilities current() {
        try {
            return GL.getCapabilities();
        } catch (IllegalStateException none) {
            return null;
        }
    }

    @Override public GlApi gl() { return gl; }

    @Override public boolean borrowed() { return true; }

    /** 同じ番のビューは、同じ 1 つのコンテキストで描く。 */
    @Override public Object shareGroup() { return turn; }

    @Override
    public void enter() {
        if (current() != null) return;
        GL.setCapabilities(gl.capabilities());
        attached = true;
    }

    @Override
    public void exit() {
        if (!attached) return;
        attached = false;
        GL.setCapabilities(null);
    }

    private static IllegalStateException noWindow() {
        return new IllegalStateException("ホストのコンテキストを借りる面には、表示する窓が無い");
    }

    @Override public void framebufferSize(int[] out) { throw noWindow(); }
    @Override public void swapBuffers() { throw noWindow(); }
    @Override public boolean shouldClose() { return false; }
    @Override public void pollEvents() { }
    @Override public long windowHandle() { return 0L; }

    /** コンテキストはホストの物なので、何も消さない。 */
    @Override public void close() { }
}
