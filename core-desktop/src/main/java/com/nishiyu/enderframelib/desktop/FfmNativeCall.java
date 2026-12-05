package com.nishiyu.enderframelib.desktop;

import com.nishiyu.enderframelib.core.media.os.NativeCall;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * OS の関数を呼ぶ口 {@link NativeCall} の FFM 版（計画書 §3.8 M6i。決定 CF）。JDK の {@code java.lang.foreign} だけで呼び、
 * JNA も同梱のネイティブも使わない（MOD の JNA 版と同じ約束）。
 *
 * <ul>
 *   <li>ライブラリは OS の読み込みの仕組み（{@code LoadLibrary}・{@code dlopen}）で開き、プロセスの終わりまで閉じない（JNA 版と同じ）。
 *       名前ごとに 1 つの番号を使い回す。</li>
 *   <li>関数の形 {@code "戻り:引数…"} ごとに 1 つの下向きの呼び出しの口（{@link Linker#downcallHandle(FunctionDescriptor, Linker.Option...)}）
 *       を作って覚え、関数の位置は呼ぶたびに最初の引数で渡す。</li>
 *   <li>確保と解放は C の実行時ライブラリの {@code calloc}・{@code free}（OS のデコーダへ渡す構造体と、JNA 版の {@code Native.malloc} と同じ）。</li>
 *   <li>読み書きは位置を {@code long} で受ける口なので、全てのアドレスを指す面を 1 つ持ち、長さの確かめは呼び手の約束に任せる
 *       （JNA の {@code Pointer} と同じ）。</li>
 * </ul>
 * スレッド安全（表は並行の写像で、口と面は不変）。
 */
public final class FfmNativeCall implements NativeCall {
    private final Linker linker = Linker.nativeLinker();
    /** 全てのアドレスを指す面（読み書きの位置は {@code long} で受ける）。 */
    private final MemorySegment all = MemorySegment.NULL.reinterpret(Long.MAX_VALUE);
    private final Map<Long, SymbolLookup> libraries = new ConcurrentHashMap<>();
    private final Map<String, Long> opened = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong(1);
    private final Map<String, MethodHandle> handles = new ConcurrentHashMap<>();
    private final MethodHandle calloc, free;

    public FfmNativeCall() {
        SymbolLookup c = linker.defaultLookup();
        calloc = linker.downcallHandle(c.find("calloc").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG));
        free = linker.downcallHandle(c.find("free").orElseThrow(), FunctionDescriptor.ofVoid(ValueLayout.ADDRESS));
    }

    @Override
    public long open(String library) {
        Long known = opened.get(library);
        if (known != null) return known;
        SymbolLookup lookup;
        try {
            lookup = SymbolLookup.libraryLookup(library, Arena.global());
        } catch (IllegalArgumentException e) {
            return 0; // 無いライブラリ
        }
        synchronized (opened) {
            Long again = opened.get(library);
            if (again != null) return again;
            long id = ids.getAndIncrement();
            libraries.put(id, lookup);
            opened.put(library, id);
            return id;
        }
    }

    @Override
    public long find(long library, String name) {
        SymbolLookup lookup = libraries.get(library);
        if (lookup == null) return 0;
        return lookup.find(name).map(MemorySegment::address).orElse(0L);
    }

    @Override
    public long call(long function, String signature, long... args) {
        if (function == 0) throw new IllegalArgumentException("関数の位置が 0: " + signature);
        if (signature.length() != 2 + args.length || signature.charAt(1) != ':') {
            throw new IllegalArgumentException("形と引数の数が合わない: " + signature + " / " + args.length);
        }
        MethodHandle h = handles.computeIfAbsent(signature, this::link);
        Object[] in = new Object[args.length + 1];
        in[0] = MemorySegment.ofAddress(function);
        for (int i = 0; i < args.length; i++) {
            in[i + 1] = switch (signature.charAt(2 + i)) {
                case 'i' -> (int) args[i];
                case 'j' -> args[i];
                case 'p' -> MemorySegment.ofAddress(args[i]);
                default -> throw new IllegalArgumentException(signature);
            };
        }
        Object r;
        try {
            r = h.invokeWithArguments(in);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
        return switch (signature.charAt(0)) {
            case 'v' -> 0;
            case 'i' -> (int) r;
            case 'j' -> (long) r;
            case 'p' -> ((MemorySegment) r).address();
            default -> throw new IllegalArgumentException(signature);
        };
    }

    /** 形 {@code "戻り:引数…"} の呼び出しの口（最初の引数に関数の位置を取る）。 */
    private MethodHandle link(String signature) {
        MemoryLayout[] params = new MemoryLayout[signature.length() - 2];
        for (int i = 0; i < params.length; i++) params[i] = layout(signature, signature.charAt(2 + i));
        char ret = signature.charAt(0);
        FunctionDescriptor d = ret == 'v' ? FunctionDescriptor.ofVoid(params) : FunctionDescriptor.of(layout(signature, ret), params);
        return linker.downcallHandle(d);
    }

    private static MemoryLayout layout(String signature, char k) {
        return switch (k) {
            case 'i' -> ValueLayout.JAVA_INT;
            case 'j' -> ValueLayout.JAVA_LONG;
            case 'p' -> ValueLayout.ADDRESS;
            default -> throw new IllegalArgumentException("形の文字が分からない: " + signature);
        };
    }

    @Override
    public long malloc(long bytes) {
        if (bytes <= 0) throw new IllegalArgumentException("bytes " + bytes);
        try {
            return ((MemorySegment) calloc.invokeExact(1L, bytes)).address();
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    @Override
    public void free(long address) {
        if (address == 0) return;
        try {
            free.invokeExact(MemorySegment.ofAddress(address));
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    @Override
    public int getInt(long address) {
        return all.get(ValueLayout.JAVA_INT_UNALIGNED, address);
    }

    @Override
    public long getLong(long address) {
        return all.get(ValueLayout.JAVA_LONG_UNALIGNED, address);
    }

    @Override
    public short getShort(long address) {
        return all.get(ValueLayout.JAVA_SHORT_UNALIGNED, address);
    }

    @Override
    public void putInt(long address, int value) {
        all.set(ValueLayout.JAVA_INT_UNALIGNED, address, value);
    }

    @Override
    public void putLong(long address, long value) {
        all.set(ValueLayout.JAVA_LONG_UNALIGNED, address, value);
    }

    @Override
    public void read(long address, byte[] dst, int off, int len) {
        MemorySegment.copy(all, ValueLayout.JAVA_BYTE, address, dst, off, len);
    }

    @Override
    public void write(long address, byte[] src, int off, int len) {
        MemorySegment.copy(src, off, all, ValueLayout.JAVA_BYTE, address, len);
    }

    /** NUL で終わる UTF-8 の文字列を読む（{@code max} バイトまで。1 度の走査で）。 */
    @Override
    public String readCString(long address, int max) {
        if (address == 0) return "";
        int n = 0;
        while (n < max && all.get(ValueLayout.JAVA_BYTE, address + n) != 0) n++;
        byte[] b = new byte[n];
        read(address, b, 0, n);
        return new String(b, java.nio.charset.StandardCharsets.UTF_8);
    }
}
