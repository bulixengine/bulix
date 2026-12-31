package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.platform.media.NativeCall;

import com.sun.jna.Function;
import com.sun.jna.Native;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * テストの {@link NativeCall}（JNA。計画書 §3.8 BX-216 ③）。本番の JNA 版は MOD、FFM 版はデスクトップのモジュールにある。
 */
final class JnaTestCall implements NativeCall {
    private final Map<Long, NativeLibrary> libraries = new ConcurrentHashMap<>();
    private final Map<Long, Function> functions = new ConcurrentHashMap<>();
    private final Map<String, Long> opened = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong(1);

    /** 開いたライブラリは名前ごとに 1 つの番号を使い回す（デコーダを開くたびに表を伸ばさない）。 */
    @Override
    public long open(String library) {
        Long known = opened.get(library);
        if (known != null) return known;
        try {
            NativeLibrary lib = NativeLibrary.getInstance(library);
            synchronized (opened) {
                Long again = opened.get(library);
                if (again != null) return again;
                long id = ids.getAndIncrement();
                libraries.put(id, lib);
                opened.put(library, id);
                return id;
            }
        } catch (UnsatisfiedLinkError e) {
            return 0;
        }
    }

    @Override
    public long find(long library, String name) {
        NativeLibrary lib = libraries.get(library);
        if (lib == null) return 0;
        try {
            return Pointer.nativeValue(lib.getFunction(name));
        } catch (UnsatisfiedLinkError e) {
            return 0;
        }
    }

    @Override
    public long call(long function, String signature, long... args) {
        Function f = functions.computeIfAbsent(function, a -> Function.getFunction(new Pointer(a)));
        Object[] in = new Object[args.length];
        for (int i = 0; i < args.length; i++) {
            char k = signature.charAt(2 + i);
            in[i] = switch (k) {
                case 'i' -> (int) args[i];
                case 'j' -> args[i];
                case 'p' -> args[i] == 0 ? null : new Pointer(args[i]);
                default -> throw new IllegalArgumentException(signature);
            };
        }
        return switch (signature.charAt(0)) {
            case 'v' -> {
                f.invokeVoid(in);
                yield 0;
            }
            case 'i' -> f.invokeInt(in);
            case 'j' -> f.invokeLong(in);
            case 'p' -> Pointer.nativeValue(f.invokePointer(in));
            default -> throw new IllegalArgumentException(signature);
        };
    }

    @Override
    public long malloc(long bytes) {
        long p = Native.malloc(bytes);
        if (p != 0) new Pointer(p).setMemory(0, bytes, (byte) 0);
        return p;
    }

    @Override
    public void free(long address) {
        if (address != 0) Native.free(address);
    }

    @Override
    public int getInt(long address) {
        return new Pointer(address).getInt(0);
    }

    @Override
    public long getLong(long address) {
        return new Pointer(address).getLong(0);
    }

    @Override
    public void putInt(long address, int value) {
        new Pointer(address).setInt(0, value);
    }

    @Override
    public void putLong(long address, long value) {
        new Pointer(address).setLong(0, value);
    }

    @Override
    public void read(long address, byte[] dst, int off, int len) {
        new Pointer(address).read(0, dst, off, len);
    }

    @Override
    public void write(long address, byte[] src, int off, int len) {
        new Pointer(address).write(0, src, off, len);
    }
}
