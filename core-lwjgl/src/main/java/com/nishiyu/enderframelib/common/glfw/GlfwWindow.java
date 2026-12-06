package com.nishiyu.enderframelib.common.glfw;

import com.nishiyu.enderframelib.common.CursorShape;
import com.nishiyu.enderframelib.common.TextEditing;
import com.nishiyu.enderframelib.common.PlatformWindow;
import com.nishiyu.enderframelib.common.PresentTarget;
import com.nishiyu.enderframelib.common.WindowEvents;
import com.nishiyu.enderframelib.common.WindowSpec;
import com.nishiyu.enderframelib.common.WindowState;
import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.gl.GlRenderBackend;
import com.nishiyu.enderframelib.core.paint.gl.lwjgl.LwjglGl;
import org.lwjgl.glfw.Callbacks;
import org.lwjgl.glfw.GLFW;

import java.util.function.IntFunction;

/**
 * GLFW の窓 1 つ（計画書 §3.8 M6c ①・M6d）: GL の描画器の窓（{@link LwjglGl}）を開き、GLFW のコールバックを窓の口の
 * {@link WindowEvents} へ写す（座標は窓の描画先の画素。GLFW の画面の座標を画素の面の大きさで割り戻す）。倍率は GLFW の
 * content scale（macOS の Retina は画素の面が倍率で拡がり、Windows・Linux は窓を倍率で拡げて開く）。描画先は GPU（GL）。頁の求め
 * （{@link #perform}）は GLFW の窓の関数で行い、最大化・最小化・前面かは GLFW のコールバックで知らせる（最大化のボタンを OS へ示す口は
 * GLFW に無いので、スナップの配置は出ない）。
 */
final class GlfwWindow implements PlatformWindow {
    private final GlfwWindowSystem system;
    private final GlRenderBackend gl;
    private final long handle;
    private final IntFunction<String> keyNames;
    private final Target target = new Target();
    private final float[] sx = new float[1], sy = new float[1];
    private final int[] ww = new int[1], wh = new int[1], fw = new int[1], fh = new int[1];
    /** 形ごとに作った GLFW のカーソル（0 はまだ作っていないか矢印）。 */
    private final long[] cursors = new long[CursorShape.values().length];
    private boolean closed;
    private final boolean resizable;

    GlfwWindow(GlfwWindowSystem system, WindowSpec spec, WindowEvents events) {
        if (spec.render() == WindowSpec.Render.SOFTWARE) {
            throw new UnsupportedOperationException("GLFW の窓は GPU（OpenGL）でだけ描く（CPU で描くのは Win32 の窓）");
        }
        if (spec.render() == WindowSpec.Render.VULKAN) {
            throw new UnsupportedOperationException("GLFW の窓は Vulkan で描かない（Vulkan で描くのは Win32 の窓。M6c ⑤）");
        }
        this.system = system;
        this.gl = LwjglGl.backend(spec.width(), spec.height(), 1f, spec.visible(), spec.title(), spec.resizable());
        this.handle = gl.windowHandle();
        gl.clearColor(spec.clearColor());
        if (spec.images() != null) gl.images(spec.images());
        this.keyNames = printableKeyNames();

        GLFW.glfwSetFramebufferSizeCallback(handle, (win, w, h) -> {
            if (w > 0 && h > 0) events.resized(w, h);
        });
        GLFW.glfwSetWindowContentScaleCallback(handle, (win, x, y) -> events.scaleChanged(x));
        // Windows は窓の移動・大きさの変更の間、メッセージの回しを OS が握り glfwPollEvents から戻らない。受け手がこの中で描く
        GLFW.glfwSetWindowPosCallback(handle, (win, x, y) -> events.refresh());
        GLFW.glfwSetWindowRefreshCallback(handle, win -> events.refresh());
        GLFW.glfwSetCursorPosCallback(handle, (win, x, y) -> {
            GLFW.glfwGetWindowSize(win, ww, wh);
            GLFW.glfwGetFramebufferSize(win, fw, fh);
            events.mouseMoved(x * fw[0] / Math.max(1, ww[0]), y * fh[0] / Math.max(1, wh[0]));
        });
        GLFW.glfwSetCursorEnterCallback(handle, (win, entered) -> {
            if (!entered) events.mouseLeft();
        });
        GLFW.glfwSetMouseButtonCallback(handle, (win, button, action, mods) -> {
            if (button <= GLFW.GLFW_MOUSE_BUTTON_MIDDLE) events.mouseButton(button, action == GLFW.GLFW_PRESS);
        });
        GLFW.glfwSetScrollCallback(handle, (win, dx, dy) -> events.wheel(dx, dy));
        // 押下と押しっぱなしの繰り返しは押下、解放は解放（キーの値は GLFW の番号のまま。エンジンのキーは GLFW と同じ番号）
        GLFW.glfwSetKeyCallback(handle, (win, key, scancode, action, mods) -> events.key(key, mods, action != GLFW.GLFW_RELEASE));
        GLFW.glfwSetCharCallback(handle, (win, codePoint) -> events.character(codePoint));
        GLFW.glfwSetWindowMaximizeCallback(handle, (win, maximized) -> events.displayStateChanged(
                maximized ? WindowState.DisplayState.MAXIMIZED : WindowState.DisplayState.NORMAL));
        GLFW.glfwSetWindowIconifyCallback(handle, (win, iconified) -> events.displayStateChanged(iconified
                ? WindowState.DisplayState.MINIMIZED
                : GLFW.glfwGetWindowAttrib(win, GLFW.GLFW_MAXIMIZED) == GLFW.GLFW_TRUE
                        ? WindowState.DisplayState.MAXIMIZED : WindowState.DisplayState.NORMAL));
        GLFW.glfwSetWindowFocusCallback(handle, (win, focused) -> events.focusChanged(focused));
        this.resizable = spec.resizable();
    }

    /** 頁の求めを GLFW の窓の関数で行う（閉じるは閉じる求めの印。大きさを変えられない窓は最大化しない）。 */
    @Override
    public void perform(Command command) {
        if (closed) return;
        switch (command) {
            case CLOSE -> GLFW.glfwSetWindowShouldClose(handle, true);
            case MINIMIZE -> GLFW.glfwIconifyWindow(handle);
            case MAXIMIZE -> {
                if (resizable) GLFW.glfwMaximizeWindow(handle);
            }
            case RESTORE -> GLFW.glfwRestoreWindow(handle);
        }
    }

    /**
     * 印字キーの表示名の不変の表（GLFW の {@code glfwGetKeyName}。キーボードの配列に依る）。GLFW はメインのスレッドでしか呼べないので、
     * 窓のスレッドで 1 度だけ引いて表にし、論理のスレッドはその表を読む（旧 {@code Keys.nameProvider} の static をやめた）。
     */
    private static IntFunction<String> printableKeyNames() {
        String[] names = new String[GLFW.GLFW_KEY_LAST + 1];
        // GLFW が名前を持つのは印字キーだけ（他のキーを問うと GLFW_INVALID_VALUE を出す）: 空白〜`・WORLD_1/2・テンキー
        int[][] printable = {{GLFW.GLFW_KEY_SPACE, GLFW.GLFW_KEY_GRAVE_ACCENT}, {GLFW.GLFW_KEY_WORLD_1, GLFW.GLFW_KEY_WORLD_2},
                {GLFW.GLFW_KEY_KP_0, GLFW.GLFW_KEY_KP_EQUAL}};
        for (int[] range : printable) {
            for (int k = range[0]; k <= range[1]; k++) {
                if (GLFW.glfwGetKeyScancode(k) > 0) names[k] = GLFW.glfwGetKeyName(k, 0);
            }
        }
        return code -> code >= 0 && code < names.length ? names[code] : null;
    }

    @Override
    public int pixelWidth() {
        GLFW.glfwGetFramebufferSize(handle, fw, fh);
        return fw[0];
    }

    @Override
    public int pixelHeight() {
        GLFW.glfwGetFramebufferSize(handle, fw, fh);
        return fh[0];
    }

    @Override
    public float contentScale() {
        GLFW.glfwGetWindowContentScale(handle, sx, sy);
        return sx[0] > 0f ? sx[0] : 1f;
    }

    @Override
    public boolean closeRequested() {
        return GLFW.glfwWindowShouldClose(handle);
    }

    @Override
    public PresentTarget target() {
        return target;
    }

    @Override
    public IntFunction<String> keyNames() {
        return keyNames;
    }

    @Override
    public TextEditing.Clipboard clipboard() {
        return new TextEditing.Clipboard() {
            @Override
            public String get() {
                String text = GLFW.glfwGetClipboardString(handle);
                return text != null ? text : "";
            }

            @Override
            public void set(String text) {
                GLFW.glfwSetClipboardString(handle, text);
            }
        };
    }

    /**
     * ポインタの形（M6c ②）: GLFW の標準の形へ写す（無い形は矢印。{@code none} は隠す）。GLFW は IME と窓の当たり判定を受けられない
     * ので、{@code app-region} と IME の候補の位置はこの窓では効かない（既知の制限）。
     */
    @Override
    public void cursor(CursorShape shape) {
        if (closed) return;
        if (shape == CursorShape.NONE) {
            GLFW.glfwSetInputMode(handle, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_HIDDEN);
            return;
        }
        GLFW.glfwSetInputMode(handle, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
        int i = shape.ordinal();
        int standard = standardCursor(shape);
        if (cursors[i] == 0L && standard != GLFW.GLFW_ARROW_CURSOR) cursors[i] = GLFW.glfwCreateStandardCursor(standard);
        GLFW.glfwSetCursor(handle, cursors[i]); // 0 は窓の既定（矢印）
    }

    private static int standardCursor(CursorShape shape) {
        return switch (shape) {
            case POINTER, GRAB, GRABBING -> GLFW.GLFW_POINTING_HAND_CURSOR;
            case TEXT, VERTICAL_TEXT -> GLFW.GLFW_IBEAM_CURSOR;
            case CROSSHAIR, CELL -> GLFW.GLFW_CROSSHAIR_CURSOR;
            case EW_RESIZE, COL_RESIZE -> GLFW.GLFW_RESIZE_EW_CURSOR;
            case NS_RESIZE, ROW_RESIZE -> GLFW.GLFW_RESIZE_NS_CURSOR;
            case NWSE_RESIZE -> GLFW.GLFW_RESIZE_NWSE_CURSOR;
            case NESW_RESIZE -> GLFW.GLFW_RESIZE_NESW_CURSOR;
            case MOVE, ALL_SCROLL -> GLFW.GLFW_RESIZE_ALL_CURSOR;
            case NOT_ALLOWED, NO_DROP -> GLFW.GLFW_NOT_ALLOWED_CURSOR;
            default -> GLFW.GLFW_ARROW_CURSOR;
        };
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        system.closed();
        for (long c : cursors) if (c != 0L) GLFW.glfwDestroyCursor(c);
        Callbacks.glfwFreeCallbacks(handle);
        gl.close(); // GL の物・コンテキスト・窓を消す（最後の窓なら GLFW を終える）
    }

    /** 窓の GL の面へ直に描く描画先。 */
    private final class Target implements PresentTarget {
        @Override
        public Kind kind() {
            return Kind.GPU;
        }

        @Override
        public RenderBackend backend() {
            return gl;
        }

        @Override
        public void resize(int cssW, int cssH, float scale) {
            gl.resize(cssW, cssH, scale);
        }

        @Override
        public void present() {
            gl.present();
        }

        @Override
        public void close() {
            GlfwWindow.this.close();
        }
    }
}
