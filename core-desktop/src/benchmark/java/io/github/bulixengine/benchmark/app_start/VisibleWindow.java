package io.github.bulixengine.benchmark.app_start;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;

/** 画面に見えている窓を、題で探す（Windows だけ。測る側のプロセスから、測られる側に手を入れずに見る）。 */
final class VisibleWindow {
    private static final boolean WINDOWS = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).startsWith("windows");

    private VisibleWindow() { }

    static boolean canLook() {
        return WINDOWS;
    }

    /** 題が {@code title} の見える窓を持つプロセスの番号（無ければ 0。いくつもあれば、いちばん手前の窓）。 */
    static long owner(String title) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment name = arena.allocateFrom(title, StandardCharsets.UTF_16LE), pid = arena.allocate(JAVA_INT);
            long window = 0;
            while ((window = (long) User32.FIND.invokeExact(0L, window, MemorySegment.NULL, name)) != 0) {
                if ((int) User32.IS_VISIBLE.invokeExact(window) == 0) continue;
                int thread = (int) User32.PROCESS_OF.invokeExact(window, pid);
                return Integer.toUnsignedLong(pid.get(JAVA_INT, 0));
            }
            return 0;
        } catch (Throwable t) {
            throw new IllegalStateException("窓を探せない", t);
        }
    }

    /** Windows でだけ触る（ほかの OS では読み込まない）。 */
    private static final class User32 {
        private static final SymbolLookup LIBRARY = SymbolLookup.libraryLookup("user32", Arena.global());
        static final MethodHandle FIND = function("FindWindowExW", JAVA_LONG, JAVA_LONG, JAVA_LONG, ADDRESS, ADDRESS);
        static final MethodHandle IS_VISIBLE = function("IsWindowVisible", JAVA_INT, JAVA_LONG);
        static final MethodHandle PROCESS_OF = function("GetWindowThreadProcessId", JAVA_INT, JAVA_LONG, ADDRESS);

        private static MethodHandle function(String name, MemoryLayout result, MemoryLayout... arguments) {
            return Linker.nativeLinker().downcallHandle(LIBRARY.find(name).orElseThrow(), FunctionDescriptor.of(result, arguments));
        }
    }
}
