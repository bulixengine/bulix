package io.github.bulixengine.desktop;

import io.github.bulixengine.test_support.Faults;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

/** 失敗を注入できる区画（BX-389）: 開くのと閉じるのを {@link Faults} で数える本物の区画。 */
public final class FaultyArena implements Arena {
    private final Faults faults;
    private final int id;
    private final Arena real;

    public FaultyArena(Faults faults) {
        this(faults, false);
    }

    /** {@code shared} なら、どのスレッドからでも使って閉じられる区画。 */
    public FaultyArena(Faults faults, boolean shared) {
        this.faults = faults;
        this.id = faults.make("区画");
        this.real = shared ? Arena.ofShared() : Arena.ofConfined();
    }

    @Override public MemorySegment allocate(long bytes, long align) { return real.allocate(bytes, align); }

    @Override public MemorySegment.Scope scope() { return real.scope(); }

    @Override
    public void close() {
        faults.step("消す 区画", false, () -> {
            real.close();
            faults.gone("区画", id);
        });
    }
}
