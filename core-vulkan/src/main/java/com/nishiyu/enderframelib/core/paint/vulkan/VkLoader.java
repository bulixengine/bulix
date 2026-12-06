package com.nishiyu.enderframelib.core.paint.vulkan;

import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.util.Locale;

/**
 * Vulkan のローダ（Windows は {@code vulkan-1}、Linux は {@code libvulkan.so.1}、macOS は {@code libvulkan.1.dylib}）を FFM で開き、
 * 関数の番地を {@code vkGetInstanceProcAddr}・{@code vkGetDeviceProcAddr} で引く（計画書 §3.8 M6c ⑤。LWJGL を使わない）。
 * 1 つのコンテキスト（{@link VkContext}）が 1 つ持ち、閉じるとローダの参照を返す。
 */
final class VkLoader implements AutoCloseable {
    private static final Linker LINKER = Linker.nativeLinker();
    /** {@code PFN_vkVoidFunction vkGet*ProcAddr(handle, const char* pName)}。 */
    private static final MethodHandle GET_PROC = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_LONG, JAVA_LONG, JAVA_LONG));

    private final Arena arena;
    private final MemorySegment getInstanceProcAddr;
    private MemorySegment getDeviceProcAddr = MemorySegment.NULL;

    VkLoader() {
        if (JAVA_LONG.byteSize() != java.lang.foreign.ValueLayout.ADDRESS.byteSize()) {
            throw new IllegalStateException("Vulkan の FFM の呼び出しは 64 ビットの環境だけ");
        }
        Arena a = Arena.ofShared();
        try {
            SymbolLookup lib = SymbolLookup.libraryLookup(libraryName(), a);
            this.getInstanceProcAddr = lib.find("vkGetInstanceProcAddr")
                    .orElseThrow(() -> new IllegalStateException("Vulkan のローダに vkGetInstanceProcAddr が無い"));
            this.arena = a;
        } catch (RuntimeException e) {
            a.close();
            throw e;
        }
    }

    /** この OS の Vulkan のローダの名前。 */
    static String libraryName() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) return "vulkan-1";
        if (os.contains("mac")) return "libvulkan.1.dylib";
        return "libvulkan.so.1";
    }

    /** Vulkan のローダを開けるか（開いてすぐ閉じる。Vulkan の初期化はしない）。 */
    static boolean available() {
        try (Arena a = Arena.ofConfined()) {
            return SymbolLookup.libraryLookup(libraryName(), a).find("vkGetInstanceProcAddr").isPresent();
        } catch (Throwable t) {
            return false;
        }
    }

    /** {@code vkGetInstanceProcAddr(instance, name)}（{@code instance} が 0 ならローダの関数）。 */
    MemorySegment instanceProc(long instance, String name) {
        return proc(getInstanceProcAddr, instance, name);
    }

    /** {@code vkGetDeviceProcAddr(device, name)}（{@code instance} から 1 度だけ引く）。 */
    MemorySegment deviceProc(long instance, long device, String name) {
        if (getDeviceProcAddr.address() == 0L) getDeviceProcAddr = instanceProc(instance, "vkGetDeviceProcAddr");
        if (getDeviceProcAddr.address() == 0L) return instanceProc(instance, name);
        MemorySegment s = proc(getDeviceProcAddr, device, name);
        return s.address() != 0L ? s : instanceProc(instance, name);
    }

    /** {@code instance}・{@code device}（まだ無ければ 0）で引いた関数の表。 */
    VkFunctions functions(long instance, long device) {
        return new VkFunctions((name, level) -> switch (level) {
            case 0 -> instanceProc(0L, name);
            case 1 -> instance == 0L ? MemorySegment.NULL : instanceProc(instance, name);
            default -> instance == 0L ? MemorySegment.NULL : device == 0L ? instanceProc(instance, name) : deviceProc(instance, device, name);
        });
    }

    private static MemorySegment proc(MemorySegment fn, long handle, String name) {
        try (Arena a = Arena.ofConfined()) {
            long p = (long) GET_PROC.invokeExact(fn, handle, a.allocateFrom(name).address());
            return p == 0L ? MemorySegment.NULL : MemorySegment.ofAddress(p);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    @Override
    public void close() {
        arena.close();
    }
}
