package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.test_support.Faults;
import io.github.bulixengine.platform.media.NativeCall;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * 失敗を注入できる OS の口（BX-389）。ネイティブのメモリは塊ごとの配列で持ち、確保と解放を {@link Faults} で数える。塊の外・返した後の番地を
 * 読み書きしたら使い方の誤りにする。関数の中身は OS ごとの偽物（{@link FaultyMediaFoundation}・{@link FaultyGStreamer}）が書く。
 */
abstract class FaultyNative implements NativeCall {
    protected final Faults faults;
    /** 塊の先頭の番地 → 中身と、数えている塊なら番号（数えない塊は 0）。 */
    private final TreeMap<Long, Block> memory = new TreeMap<>();
    private final Map<Long, String> functions = new HashMap<>();
    private long nextAddress = 1L << 20, nextFunction = 1L << 40;

    private record Block(byte[] bytes, int id) { }

    FaultyNative(Faults faults) {
        this.faults = faults;
    }

    /** 名前の関数を呼ぶ。 */
    abstract long invoke(String function, long[] args);

    @Override
    public long open(String library) {
        return faults.fails("開く " + library) ? 0L : 1L;
    }

    @Override
    public long find(long library, String name) {
        if (library == 0L) faults.misuse("開けていないライブラリの " + name);
        return faults.fails("探す " + name) ? 0L : function(name);
    }

    /** 名前 {@code name} の関数の番地（呼び出しは数えない）。 */
    final long function(String name) {
        nextFunction += 16;
        functions.put(nextFunction, name);
        return nextFunction;
    }

    @Override
    public long call(long function, String signature, long... args) {
        String name = functions.get(function);
        if (name == null) {
            faults.misuse("関数でない番地を呼んだ: " + function);
            throw new IllegalStateException("関数でない番地 " + function);
        }
        return invoke(name, args);
    }

    /** 数えない塊（OS の側の物の中身）。 */
    final long block(int bytes) {
        return block(bytes, 0);
    }

    private long block(int bytes, int id) {
        long at = nextAddress;
        nextAddress += (bytes + 63L & ~15L) + 64;
        memory.put(at, new Block(new byte[bytes], id));
        return at;
    }

    /** 数えない塊を捨てる（後で触ったら使い方の誤りになる）。 */
    final void drop(long block) {
        memory.remove(block);
    }

    @Override
    public long malloc(long bytes) {
        return faults.fails("malloc") ? 0L : block((int) bytes, faults.made("メモリ"));
    }

    @Override
    public void free(long address) {
        if (address == 0L) return;
        faults.step("free", false, () -> {
            Block b = memory.remove(address);
            if (b == null || b.id == 0) faults.misuse("確保していない番地を返した: " + address);
            else faults.gone("メモリ", b.id);
        });
    }

    private Map.Entry<Long, Block> at(long address, int len) {
        Map.Entry<Long, Block> e = memory.floorEntry(address);
        if (e == null || address + len > e.getKey() + e.getValue().bytes.length) {
            faults.misuse("塊の外の番地に触った: " + address + " + " + len);
            throw new IllegalStateException("塊の外 " + address);
        }
        return e;
    }

    @Override
    public void read(long address, byte[] dst, int off, int len) {
        Map.Entry<Long, Block> b = at(address, len);
        System.arraycopy(b.getValue().bytes, (int) (address - b.getKey()), dst, off, len);
    }

    @Override
    public void write(long address, byte[] src, int off, int len) {
        Map.Entry<Long, Block> b = at(address, len);
        System.arraycopy(src, off, b.getValue().bytes, (int) (address - b.getKey()), len);
    }

    @Override
    public int getInt(long address) {
        return (int) little(address, 4);
    }

    @Override
    public long getLong(long address) {
        return little(address, 8);
    }

    private long little(long address, int bytes) {
        byte[] b = new byte[bytes];
        read(address, b, 0, bytes);
        long v = 0;
        for (int i = bytes - 1; i >= 0; i--) v = v << 8 | b[i] & 0xFF;
        return v;
    }

    @Override
    public void putInt(long address, int value) {
        put(address, value, 4);
    }

    @Override
    public void putLong(long address, long value) {
        put(address, value, 8);
    }

    private void put(long address, long value, int bytes) {
        byte[] b = new byte[bytes];
        for (int i = 0; i < bytes; i++) b[i] = (byte) (value >> 8 * i);
        write(address, b, 0, bytes);
    }
}
