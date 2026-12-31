package io.github.bulixengine.lwjgl;

import io.github.bulixengine.platform.window.Clipboard;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.window.CursorShape;
import io.github.bulixengine.platform.window.DragData;
import io.github.bulixengine.platform.window.DragFile;
import io.github.bulixengine.platform.window.DropEffect;
import io.github.bulixengine.platform.window.KeyCodes;
import io.github.bulixengine.platform.window.PlatformWindow;
import io.github.bulixengine.platform.window.PresentTarget;
import io.github.bulixengine.platform.window.WindowEvents;
import io.github.bulixengine.platform.window.WindowSpec;
import io.github.bulixengine.platform.window.WindowState;
import io.github.bulixengine.gl.GlSurface;
import io.github.bulixengine.platform.gpu.ForwardingGpuSurface;
import io.github.bulixengine.platform.gpu.GpuSurface;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWDropCallback;

import java.util.function.IntFunction;

/**
 * GLFW の窓 1 つ（計画書 §3.8 BX-259 ①・BX-260）: GL の面の窓（{@link LwjglGl}。BX-365A で描画器はエンジンが面の上に組む形にした）を開き、GLFW のコールバックを窓の口の
 * {@link WindowEvents} へ写す（座標は窓の描画先の画素。GLFW の画面の座標を画素の面の大きさで割り戻す）。倍率は GLFW の
 * content scale（macOS の Retina は画素の面が倍率で拡がり、Windows・Linux は窓を倍率で拡げて開く）。描画先は GPU（GL）。頁の求め
 * （{@link #perform}）は GLFW の窓の関数で行い、最大化・最小化・前面かは GLFW のコールバックで知らせる（最大化のボタンを OS へ示す口は
 * GLFW に無いので、スナップの配置は出ない）。
 * <p>制限（BX-361G）: GLFW は {@code glfwSetDropCallback}（ドロップ時のファイルパス通知）だけを提供するため、
 * ドロップ時に {@code dragenter → dragover → drop}（拒否時は {@code dragleave}）を合成する。
 * ビューから OS へのドラッグ開始（{@link #startDrag}）は持たない（既定で {@code false} を返す）。</p>
 */
final class GlfwWindow implements PlatformWindow {
    private final GlfwWindowSystem system;
    private final Glfw glfw;
    /** 面（コンテキストと窓）・受け口・カーソル。逆順に消す。 */
    private final OwnedResources mine = new OwnedResources();
    private final GlSurface gl;
    private final long handle;
    private final IntFunction<String> keyNames;
    /** 窓の描画先。GL の面（{@link #gl}）を包むので、面を作った後に作る（フィールドの初期化子では面がまだ null。BX-367F）。 */
    private final Target target;
    private final GlfwPointer pointer;
    private final float[] sx = new float[1], sy = new float[1];
    private final int[] ww = new int[1], wh = new int[1], fw = new int[1], fh = new int[1];
    /** 形ごとに作った GLFW のカーソル（0 はまだ作っていないか矢印）。 */
    private final long[] cursors = new long[CursorShape.values().length];
    /** ポインタを捕捉しているか、捕捉の間の前の位置（窓の座標）。 */
    private boolean locked;
    private double lockX, lockY;
    private final boolean resizable;

    GlfwWindow(GlfwWindowSystem system, WindowSpec spec, WindowEvents events) {
        if (spec.render() == WindowSpec.Render.SOFTWARE) {
            throw new UnsupportedOperationException("GLFW の窓は GPU（OpenGL）でだけ描く（CPU で描くのは Win32 の窓）");
        }
        if (spec.render() == WindowSpec.Render.VULKAN) {
            throw new UnsupportedOperationException("GLFW の窓は Vulkan で描かない（Vulkan で描くのは Win32 の窓。BX-259 ⑤）");
        }
        this.system = system;
        this.glfw = system.glfw();
        this.gl = mine.own(LwjglGl.surface(glfw, spec.width(), spec.height(), 1f, spec.visible(), spec.title(), 0L, spec.resizable()));
        try {
            this.handle = gl.windowHandle();
            this.target = new Target();
            this.keyNames = printableKeyNames();
            mine.own(() -> glfw.freeCallbacks(handle));

            GLFW.glfwSetFramebufferSizeCallback(handle, (win, w, h) -> {
                if (w > 0 && h > 0) events.resized(w, h);
            });
            GLFW.glfwSetWindowContentScaleCallback(handle, (win, x, y) -> events.scaleChanged(x));
            // Windows は窓の移動・大きさの変更の間、メッセージの回しを OS が握り glfwPollEvents から戻らない。受け手がこの中で描く
            GLFW.glfwSetWindowPosCallback(handle, (win, x, y) -> events.refresh());
            GLFW.glfwSetWindowRefreshCallback(handle, win -> events.refresh());
            this.pointer = new GlfwPointer(events, (x, y) -> {
                GLFW.glfwGetWindowSize(handle, ww, wh);
                GLFW.glfwGetFramebufferSize(handle, fw, fh);
                double kx = fw[0] / (double) Math.max(1, ww[0]), ky = fh[0] / (double) Math.max(1, wh[0]);
                if (locked) { // 捕捉の間の位置は、画面の端で止まらない仮の座標
                    double dx = x - lockX, dy = y - lockY;
                    lockX = x;
                    lockY = y;
                    events.mouseMovedBy(dx * kx, dy * ky, heldModifiers(handle));
                } else {
                    events.mouseMoved(x * kx, y * ky, heldModifiers(handle));
                }
            }, GLFW.glfwGetPlatform() != GLFW.GLFW_PLATFORM_WAYLAND);
            GLFW.glfwSetCursorPosCallback(handle, (win, x, y) -> pointer.moved(x, y));
            GLFW.glfwSetCursorEnterCallback(handle, (win, entered) -> {
                if (!entered) {
                    pointer.left();
                    return;
                }
                double[] x = new double[1], y = new double[1];
                GLFW.glfwGetCursorPos(win, x, y);
                pointer.entered(x[0], y[0]);
            });
            GLFW.glfwSetMouseButtonCallback(handle, (win, button, action, mods) -> {
                if (button <= GLFW.GLFW_MOUSE_BUTTON_MIDDLE) pointer.button(button, action == GLFW.GLFW_PRESS, mods);
            });
            GLFW.glfwSetScrollCallback(handle, (win, dx, dy) -> pointer.wheel(dx, dy, heldModifiers(win)));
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
            GLFW.glfwSetDropCallback(handle, (win, count, names) -> {
                List<Path> paths = new ArrayList<>(Math.max(0, count));
                for (int i = 0; i < count; i++) {
                    String p = GLFWDropCallback.getName(names, i);
                    if (p != null && !p.isEmpty()) paths.add(Path.of(p));
                }
                if (paths.isEmpty()) return;
                double[] cx = new double[1], cy = new double[1];
                GLFW.glfwGetCursorPos(win, cx, cy);
                GLFW.glfwGetWindowSize(win, ww, wh);
                GLFW.glfwGetFramebufferSize(win, fw, fh);
                double px = cx[0] * fw[0] / Math.max(1, ww[0]);
                double py = cy[0] * fh[0] / Math.max(1, wh[0]);
                dispatchDropPaths(events, px, py, paths);
            });
            this.resizable = spec.resizable();
            system.opened(mine);
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    /** 今押している修飾キー（移動とホイールの知らせは修飾キーを運ばない）。 */
    private static int heldModifiers(long win) {
        return (down(win, GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_RIGHT_SHIFT) ? KeyCodes.MOD_SHIFT : 0)
                | (down(win, GLFW.GLFW_KEY_LEFT_CONTROL, GLFW.GLFW_KEY_RIGHT_CONTROL) ? KeyCodes.MOD_CONTROL : 0)
                | (down(win, GLFW.GLFW_KEY_LEFT_ALT, GLFW.GLFW_KEY_RIGHT_ALT) ? KeyCodes.MOD_ALT : 0)
                | (down(win, GLFW.GLFW_KEY_LEFT_SUPER, GLFW.GLFW_KEY_RIGHT_SUPER) ? KeyCodes.MOD_SUPER : 0);
    }

    private static boolean down(long win, int left, int right) {
        return GLFW.glfwGetKey(win, left) == GLFW.GLFW_PRESS || GLFW.glfwGetKey(win, right) == GLFW.GLFW_PRESS;
    }

    /** GLFW のドロップ通知から {@code enter → over → drop}（または {@code leave}）を合成する（BX-361G）。 */
    static DropEffect dispatchDropPaths(WindowEvents events, double x, double y, List<Path> paths) {
        if (paths == null || paths.isEmpty()) return DropEffect.NONE;
        List<DragFile> files = new ArrayList<>(paths.size());
        for (Path p : paths) files.add(DragFile.ofPath(p));
        DragData data = DragData.ofFiles(files);
        events.dragEnter(x, y, 0, data);
        DropEffect over = events.dragOver(x, y, 0, data);
        if (over != DropEffect.NONE) {
            return events.dragDrop(x, y, 0, data);
        }
        events.dragLeave();
        return DropEffect.NONE;
    }

    /** 頁の求めを GLFW の窓の関数で行う（閉じるは閉じる求めの印。大きさを変えられない窓は最大化しない）。 */
    @Override
    public void perform(Command command) {
        if (mine.isClosed()) return;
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
    public Clipboard clipboard() {
        return new Clipboard() {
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
     * ポインタの形（BX-259 ②）: GLFW の標準の形へ写す（無い形は矢印。{@code none} は隠す）。GLFW は IME と窓の当たり判定を受けられない
     * ので、{@code app-region} と IME の候補の位置はこの窓では効かない（既知の制限）。
     */
    @Override
    public void cursor(CursorShape shape) {
        if (mine.isClosed() || locked) return;
        if (shape == CursorShape.NONE) {
            GLFW.glfwSetInputMode(handle, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_HIDDEN);
            return;
        }
        GLFW.glfwSetInputMode(handle, GLFW.GLFW_CURSOR, GLFW.GLFW_CURSOR_NORMAL);
        int i = shape.ordinal();
        int standard = standardCursor(shape);
        if (cursors[i] == 0L && standard != GLFW.GLFW_ARROW_CURSOR) {
            long made = glfw.createCursor(standard);
            if (made != 0L) mine.own(() -> glfw.destroyCursor(made));
            cursors[i] = made;
        }
        GLFW.glfwSetCursor(handle, cursors[i]); // 0 は窓の既定（矢印）
    }

    /** ポインタの捕捉（{@code GLFW_CURSOR_DISABLED}。放すと GLFW がカーソルを元の所へ戻す。BX-213J）。前面でない窓は捕捉しない。 */
    @Override
    public boolean pointerLock(boolean on) {
        if (mine.isClosed() || on == locked) return locked;
        if (on && GLFW.glfwGetWindowAttrib(handle, GLFW.GLFW_FOCUSED) != GLFW.GLFW_TRUE) return false;
        if (on) {
            double[] x = new double[1], y = new double[1];
            GLFW.glfwGetCursorPos(handle, x, y);
            lockX = x[0];
            lockY = y[0];
        }
        locked = on;
        pointer.captureChanged();
        GLFW.glfwSetInputMode(handle, GLFW.GLFW_CURSOR, on ? GLFW.GLFW_CURSOR_DISABLED : GLFW.GLFW_CURSOR_NORMAL);
        return locked;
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
        system.closed(mine);
    }

    /** 窓の GL の面へ直に描く描画先（エンジンの描画器が閉じた面は窓ごと閉じる）。 */
    private final class Target implements PresentTarget {
        private final GpuSurface surface = new ForwardingGpuSurface(gl) {
            @Override
            public void close() {
                GlfwWindow.this.close(); // GLFW の窓はコンテキストと一体: 窓の後始末（コールバック・カーソル）の後に面を消す
            }
        };

        @Override
        public Kind kind() {
            return Kind.GPU;
        }

        @Override
        public GpuSurface surface() {
            return surface;
        }

        @Override
        public void close() {
            GlfwWindow.this.close();
        }
    }
}
