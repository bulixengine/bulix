package io.github.bulixengine.core.l1_base.media.container_demux.byte_source;

import java.io.EOFException;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@link ByteSource} を決まった大きさの塊で読み、最近の塊だけを覚える読み手（計画書 §3.8 BX-216 ②）。分離器は位置を指して
 * 数値とバイト列を読む。覚える量は {@code chunkBytes × maxChunks} を越えない（HTTP は 1 MiB × 8、メモリは写さない）。
 * 数値はビッグエンディアン（MP4・EBML・MP3 の見出し）。1 本のスレッドから使う。
 */
public final class MediaReader {
    private final ByteSource source;
    private final int chunkBytes;
    private final Map<Long, byte[]> chunks;
    private long length;
    private long lastIndex = -1;
    private byte[] last;

    public MediaReader(ByteSource source, int chunkBytes, int maxChunks) throws IOException {
        if (chunkBytes < 16 || maxChunks < 1) throw new IllegalArgumentException("chunk " + chunkBytes + " x " + maxChunks);
        this.source = source;
        this.chunkBytes = chunkBytes;
        this.length = source.length();
        this.chunks = new LinkedHashMap<>(maxChunks * 2, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, byte[]> eldest) {
                return size() > maxChunks;
            }
        };
    }

    /** メモリの上のバイト列を読む（塊に分けず、写さない）。 */
    public static MediaReader of(byte[] data) throws IOException {
        return new MediaReader(ByteSource.of(data), Math.max(16, data.length), 1);
    }

    /** 入力を閉じる（分離器の {@code close} が呼ぶ）。 */
    public void close() throws IOException {
        chunks.clear();
        last = null;
        lastIndex = -1;
        source.close();
    }

    /** 全体の長さ。分からなければ {@link ByteSource#UNKNOWN}（終わりまで読むと分かる）。 */
    public long length() {
        return length;
    }

    /** 全体の長さを、入力が数えられるなら数えて返す（{@link ByteSource#measure}）。 */
    public long measure() throws IOException {
        if (length == ByteSource.UNKNOWN) length = source.measure();
        return length;
    }

    /** {@code pos} に 1 バイト以上あるか。 */
    public boolean has(long pos) throws IOException {
        if (pos < 0) return false;
        if (length != ByteSource.UNKNOWN) return pos < length;
        byte[] c = chunk(pos / chunkBytes);
        return (int) (pos % chunkBytes) < c.length;
    }

    public int u8(long pos) throws IOException {
        if (pos < 0) throw new EOFException("pos " + pos);
        long index = pos / chunkBytes;
        byte[] c = chunk(index);
        int i = (int) (pos - index * chunkBytes);
        if (i >= c.length) throw new EOFException("pos " + pos);
        return c[i] & 0xFF;
    }

    public int u16(long pos) throws IOException {
        return u8(pos) << 8 | u8(pos + 1);
    }

    public int u24(long pos) throws IOException {
        return u8(pos) << 16 | u8(pos + 1) << 8 | u8(pos + 2);
    }

    public long u32(long pos) throws IOException {
        return (long) u16(pos) << 16 | u16(pos + 2);
    }

    public long u64(long pos) throws IOException {
        return u32(pos) << 32 | u32(pos + 4);
    }

    /** {@code pos} から {@code len} バイトを {@code dst} へ。足りなければ {@code EOFException}。 */
    public void readFully(long pos, byte[] dst, int off, int len) throws IOException {
        if (pos < 0 || len < 0) throw new EOFException("pos " + pos + " len " + len);
        while (len > 0) {
            long index = pos / chunkBytes;
            byte[] c = chunk(index);
            int i = (int) (pos - index * chunkBytes);
            int n = Math.min(len, c.length - i);
            if (n <= 0) throw new EOFException("pos " + pos);
            System.arraycopy(c, i, dst, off, n);
            pos += n;
            off += n;
            len -= n;
        }
    }

    /** {@code pos} から {@code len} バイト（{@code max} を越えたら {@link MediaFormatException}）。 */
    public byte[] bytes(long pos, long len, int max, String what) throws IOException {
        if (len < 0 || len > max) throw new MediaFormatException(what + " の大きさ " + len + " が上限 " + max + " を越える");
        byte[] out = new byte[(int) len];
        readFully(pos, out, 0, out.length);
        return out;
    }

    private byte[] chunk(long index) throws IOException {
        if (index == lastIndex) return last;
        byte[] c = chunks.get(index);
        if (c == null) {
            c = load(index);
            chunks.put(index, c);
        }
        lastIndex = index;
        last = c;
        return c;
    }

    private byte[] load(long index) throws IOException {
        long start = index * chunkBytes;
        int want = chunkBytes;
        if (length != ByteSource.UNKNOWN) want = (int) Math.max(0, Math.min(chunkBytes, length - start));
        byte[] buf = new byte[want];
        int got = 0;
        while (got < want) {
            int n = source.read(start + got, buf, got, want - got);
            if (n < 0) break;
            if (n == 0) throw new IOException("入力が 0 バイトを返した（pos " + (start + got) + "）");
            got += n;
        }
        // 入力は読んで初めて長さが分かることがある（HTTP の Content-Range）。塊の配列は終わりの塊だけ短い
        if (length == ByteSource.UNKNOWN) length = source.length();
        if (got < want) {
            if (length == ByteSource.UNKNOWN) length = start + got;
            byte[] shorter = new byte[got];
            System.arraycopy(buf, 0, shorter, 0, got);
            return shorter;
        }
        return buf;
    }
}
