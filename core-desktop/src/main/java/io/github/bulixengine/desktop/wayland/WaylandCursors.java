package io.github.bulixengine.desktop.wayland;

import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.platform.window.CursorShape;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;

/**
 * ポインタの形（計画書 §3.8 M6j。CSS の {@code cursor}）: コンポジタが {@code wp_cursor_shape_manager_v1} を持てば形の番号を渡し
 * （名前は CSS と同じ）、無ければ {@code libwayland-cursor} の XCursor のテーマから画像を引いてポインタの面に載せる（CSS の名前、
 * 無ければ昔の X の名前、それも無ければ矢印）。テーマは倍率ごとに読み直す。ポインタ 1 つ（{@code wl_pointer}）に 1 つ。
 */
final class WaylandCursors implements AutoCloseable {
    private static final int SIZE = 24;
    private static final Map<CursorShape, String> LEGACY = new EnumMap<>(Map.ofEntries(
            Map.entry(CursorShape.DEFAULT, "left_ptr"), Map.entry(CursorShape.POINTER, "hand2"), Map.entry(CursorShape.TEXT, "xterm"),
            Map.entry(CursorShape.WAIT, "watch"), Map.entry(CursorShape.PROGRESS, "left_ptr_watch"), Map.entry(CursorShape.MOVE, "fleur"),
            Map.entry(CursorShape.NOT_ALLOWED, "crossed_circle"), Map.entry(CursorShape.HELP, "question_arrow"),
            Map.entry(CursorShape.EW_RESIZE, "sb_h_double_arrow"), Map.entry(CursorShape.NS_RESIZE, "sb_v_double_arrow"),
            Map.entry(CursorShape.NWSE_RESIZE, "bottom_right_corner"), Map.entry(CursorShape.NESW_RESIZE, "bottom_left_corner"),
            Map.entry(CursorShape.GRAB, "openhand"), Map.entry(CursorShape.GRABBING, "closedhand"), Map.entry(CursorShape.CROSSHAIR, "crosshair")));

    private static final class Lib {
        static final SymbolLookup CURSOR = SymbolLookup.libraryLookup("libwayland-cursor.so.0", Arena.global());
        static final MethodHandle load = Wl.fn(CURSOR, "wl_cursor_theme_load", Wl.j(JAVA_LONG, JAVA_INT, JAVA_LONG));
        static final MethodHandle destroy = Wl.fn(CURSOR, "wl_cursor_theme_destroy", Wl.v(JAVA_LONG));
        static final MethodHandle get = Wl.fn(CURSOR, "wl_cursor_theme_get_cursor", Wl.j(JAVA_LONG, JAVA_LONG));
        static final MethodHandle buffer = Wl.fn(CURSOR, "wl_cursor_image_get_buffer", Wl.j(JAVA_LONG));
    }

    private final WlConnection connection;
    private final WaylandGlobals globals;
    private final long pointer;
    private long shapeDevice, surface, theme;
    private int themeScale;

    WaylandCursors(WlConnection connection, WaylandGlobals globals, long pointer) {
        this.connection = connection;
        this.globals = globals;
        this.pointer = pointer;
        if (globals.cursorShapeManager != 0L) {
            shapeDevice = connection.req(globals.cursorShapeManager, WlProtocol.WP_CURSOR_SHAPE_MANAGER_V1_GET_POINTER).n().o(pointer)
                    .create(WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1, 1, (p, op, e) -> {});
        }
    }

    /** ポインタが入った出来事の {@code serial} で、倍率 {@code scale} の窓の上の形を {@code shape} にする。 */
    void set(int serial, CursorShape shape, int scale) {
        if (shape == CursorShape.NONE) {
            connection.req(pointer, WlProtocol.WL_POINTER_SET_CURSOR).u(serial).o(0L).i(0).i(0).send();
            return;
        }
        if (shapeDevice != 0L) {
            connection.req(shapeDevice, WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SET_SHAPE).u(serial).u(shapeNumber(shape)).send();
            return;
        }
        themed(serial, shape, scale);
    }

    /** CSS の名前の形の番号（{@code wp_cursor_shape_device_v1.shape}。名前は CSS の {@code -} を {@code _} にしたもの）。 */
    static int shapeNumber(CursorShape shape) {
        return switch (shape) {
            case DEFAULT, NONE -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_DEFAULT;
            case CONTEXT_MENU -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_CONTEXT_MENU;
            case HELP -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_HELP;
            case POINTER -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_POINTER;
            case PROGRESS -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_PROGRESS;
            case WAIT -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_WAIT;
            case CELL -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_CELL;
            case CROSSHAIR -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_CROSSHAIR;
            case TEXT -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_TEXT;
            case VERTICAL_TEXT -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_VERTICAL_TEXT;
            case ALIAS -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_ALIAS;
            case COPY -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_COPY;
            case MOVE -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_MOVE;
            case NO_DROP -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_NO_DROP;
            case NOT_ALLOWED -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_NOT_ALLOWED;
            case GRAB -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_GRAB;
            case GRABBING -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_GRABBING;
            case ALL_SCROLL -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_ALL_SCROLL;
            case ZOOM_IN -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_ZOOM_IN;
            case ZOOM_OUT -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_ZOOM_OUT;
            case EW_RESIZE -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_EW_RESIZE;
            case NS_RESIZE -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_NS_RESIZE;
            case NESW_RESIZE -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_NESW_RESIZE;
            case NWSE_RESIZE -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_NWSE_RESIZE;
            case COL_RESIZE -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_COL_RESIZE;
            case ROW_RESIZE -> WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_SHAPE_ROW_RESIZE;
        };
    }

    /** XCursor のテーマの画像をポインタの面に載せる（テーマが無ければ何もしない: コンポジタの形のまま）。 */
    private void themed(int serial, CursorShape shape, int scale) {
        try {
            if (theme == 0L || themeScale != scale) {
                if (theme != 0L) Lib.destroy.invokeExact(theme);
                theme = (long) Lib.load.invokeExact(0L, SIZE * scale, globals.shm);
                themeScale = scale;
            }
            if (theme == 0L) return;
            long cursor = find(shape.name().toLowerCase(Locale.ROOT).replace('_', '-'));
            if (cursor == 0L && LEGACY.containsKey(shape)) cursor = find(LEGACY.get(shape));
            if (cursor == 0L) cursor = find("left_ptr");
            if (cursor == 0L) return;
            // struct wl_cursor { unsigned image_count; struct wl_cursor_image **images; char *name; }
            MemorySegment c = MemorySegment.ofAddress(cursor).reinterpret(24);
            long image = MemorySegment.ofAddress(c.get(JAVA_LONG, 8)).reinterpret(8).get(JAVA_LONG, 0);
            // struct wl_cursor_image { uint32 width, height, hotspot_x, hotspot_y, delay }
            MemorySegment img = MemorySegment.ofAddress(image).reinterpret(20);
            long buffer = (long) Lib.buffer.invokeExact(image);
            if (surface == 0L) {
                surface = connection.req(globals.compositor, WlProtocol.WL_COMPOSITOR_CREATE_SURFACE).n()
                        .create(WlProtocol.WL_SURFACE, connection.version(globals.compositor), (p, op, e) -> {});
            }
            if (connection.version(surface) >= 3) connection.req(surface, WlProtocol.WL_SURFACE_SET_BUFFER_SCALE).i(scale).send();
            connection.req(surface, WlProtocol.WL_SURFACE_ATTACH).o(buffer).i(0).i(0).send();
            connection.req(surface, WlProtocol.WL_SURFACE_DAMAGE).i(0).i(0).i(Integer.MAX_VALUE).i(Integer.MAX_VALUE).send();
            connection.req(surface, WlProtocol.WL_SURFACE_COMMIT).send();
            connection.req(pointer, WlProtocol.WL_POINTER_SET_CURSOR).u(serial).o(surface)
                    .i(img.get(JAVA_INT, 8) / scale).i(img.get(JAVA_INT, 12) / scale).send();
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        }
    }

    private long find(String name) throws Throwable {
        try (Arena a = Arena.ofConfined()) {
            return (long) Lib.get.invokeExact(theme, a.allocateFrom(name).address());
        }
    }

    @Override
    public void close() {
        try {
            if (shapeDevice != 0L) connection.req(shapeDevice, WlProtocol.WP_CURSOR_SHAPE_DEVICE_V1_DESTROY).destroy();
            if (surface != 0L) connection.req(surface, WlProtocol.WL_SURFACE_DESTROY).destroy();
            if (theme != 0L) Lib.destroy.invokeExact(theme);
        } catch (Throwable t) {
            throw Wl.rethrow(t);
        } finally {
            shapeDevice = surface = theme = 0L;
        }
    }
}
