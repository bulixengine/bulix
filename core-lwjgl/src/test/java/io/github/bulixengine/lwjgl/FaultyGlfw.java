package io.github.bulixengine.lwjgl;

import io.github.bulixengine.test_support.Faults;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import org.lwjgl.opengl.GLCapabilities;

/**
 * 失敗を注入できる GLFW の口（BX-389）。{@code real} なら数えてから実物の GLFW を呼び（窓の試験）、そうでなければ作った物と今の
 * コンテキストだけを覚える偽物になる。
 */
final class FaultyGlfw extends Glfw {
    /** ホストのコンテキスト（偽物だけ。GLFW の窓の番号と重ならない）。 */
    static final long HOST = 7;

    final Faults faults;
    private final boolean real;
    long current;
    boolean running;

    FaultyGlfw(Faults faults, boolean real) {
        this.faults = faults;
        this.real = real;
    }

    @Override
    AutoCloseable printErrors() {
        int id = faults.make("受け口");
        AutoCloseable printing = real ? super.printErrors() : () -> { };
        return () -> {
            printing.close();
            faults.delete("受け口", id);
        };
    }

    @Override
    boolean init() {
        if (faults.fails("init")) return false;
        return running = !real || super.init();
    }

    @Override
    void terminate() {
        faults.step("terminate", false, () -> {
            running = false;
            if (real) super.terminate();
        });
    }

    @Override long currentContext() { return real ? super.currentContext() : current; }

    @Override
    void makeCurrent(long window) {
        faults.step("makeCurrent", false, () -> {
            if (window != 0 && window != HOST && !faults.alive("窓", ids.getOrDefault(window, -1))) faults.misuse("もう無い窓を現在にした");
            if (real) super.makeCurrent(window);
            current = window;
        });
    }

    @Override GLCapabilities capabilities() { return real ? super.capabilities() : null; }

    @Override
    void capabilities(GLCapabilities caps) {
        faults.step("setCapabilities", false, () -> { if (real) super.capabilities(caps); });
    }

    @Override
    GLCapabilities createCapabilities() {
        GLCapabilities[] made = new GLCapabilities[1];
        faults.step("createCapabilities", true, () -> { if (real) made[0] = super.createCapabilities(); });
        return made[0];
    }

    @Override
    void swapInterval(int frames) {
        faults.step("swapInterval", false, () -> { if (real) super.swapInterval(frames); });
    }

    /** 実物の番号 → 数えるための番号。 */
    private final Map<Long, Integer> ids = new HashMap<>();
    /** 受け口を消した回数。 */
    int freedCallbacks;

    /** 種類 {@code kind} の物を作る（{@code make} が 0 を返したら、作れなかった）。 */
    private long made(String kind, LongSupplier make) {
        if (faults.fails("作る " + kind)) return 0;
        long handle = make.getAsLong();
        if (handle != 0) ids.put(handle, faults.made(kind));
        return handle;
    }

    private void delete(String kind, long handle, Runnable does) {
        faults.step("消す " + kind, false, () -> {
            does.run();
            faults.gone(kind, ids.getOrDefault(handle, -1));
        });
    }

    @Override
    long createWindow(int width, int height, String title, boolean visible, boolean resizable, boolean scale, long shareWith) {
        if (!running && shareWith == 0) faults.misuse("GLFW を初期化せずに窓を作った");
        return made("窓", () -> real ? super.createWindow(width, height, title, visible, resizable, scale, shareWith) : 100 + ids.size());
    }

    @Override
    void destroyWindow(long window) {
        if (current == window) faults.misuse("現在のコンテキストの窓を消した");
        delete("窓", window, () -> { if (real) super.destroyWindow(window); });
    }

    @Override
    void freeCallbacks(long window) {
        faults.step("freeCallbacks", false, () -> {
            super.freeCallbacks(window);
            freedCallbacks++;
        });
    }

    @Override long createCursor(int standard) { return made("カーソル", () -> super.createCursor(standard)); }

    @Override void destroyCursor(long cursor) { delete("カーソル", cursor, () -> super.destroyCursor(cursor)); }
}
