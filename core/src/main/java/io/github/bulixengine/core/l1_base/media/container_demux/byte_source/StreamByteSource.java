package io.github.bulixengine.core.l1_base.media.container_demux.byte_source;

import io.github.bulixengine.spi.lifetime.OwnedResources;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 先頭からしか読めない流れ（圧縮された JAR の項目など）を、位置を指して読む入力（BX-404）: 先の位置へは読み捨てて進み、後ろへは流れを開き直す。
 * 中身をメモリにもディスクにも写さない（覚えるのは {@link MediaReader} の塊だけ）。
 *
 * <p>流れは {@link #OPEN} 本まで開いておき、読む位置より手前で一番近いものを使う。映像と音が離れて置かれた MP4 は 2 か所を交互に読むので、1 本では、
 * 覚えた塊が替わるたびに先頭から読み直す（覚える量を中身の 1/5 にした試料で、終わりまでに開き直しが 14 回・読み捨てが中身の 21 倍。2 本なら 2 回・1.3 倍）。</p>
 *
 * <p>読み飛ばしに {@code InputStream#skip} は使わない: 終わりを越えて進む実装があり（{@link java.io.FileInputStream}）、終わりの位置が分からなくなる。
 * 1 本のスレッドから使う。</p>
 */
public final class StreamByteSource implements ByteSource {
    /** 開いたままにする流れの数。 */
    public static final int OPEN = 2;
    private static final int DISCARD_BYTES = 1 << 16;

    /** 流れを先頭から開く口。 */
    @FunctionalInterface
    public interface Opener {
        InputStream open() throws IOException;
    }

    /** 開いている流れと、次に読む位置。 */
    private static final class Cursor {
        final InputStream in;
        long pos;

        Cursor(InputStream in) {
            this.in = in;
        }
    }

    private final Opener opener;
    private final long maxBytes;
    /** 使った順（最後に使ったものが後ろ）。 */
    private final List<Cursor> cursors = new ArrayList<>(OPEN);
    private final byte[] discard = new byte[DISCARD_BYTES];
    private final OwnedResources mine = new OwnedResources();
    private long length = UNKNOWN;

    /** @param maxBytes 読む位置の上限（先頭からのバイト数。越えた先は終わりとして扱う） */
    public StreamByteSource(Opener opener, long maxBytes) {
        this.opener = opener;
        this.maxBytes = maxBytes;
    }

    /** 終わりまで読むと分かる。 */
    @Override
    public long length() {
        return length;
    }

    @Override
    public long measure() throws IOException {
        if (length == UNKNOWN && at(maxBytes) != null) length = maxBytes;
        return length;
    }

    @Override
    public int read(long pos, byte[] dst, int off, int len) throws IOException {
        if (pos < 0 || len <= 0) throw new IllegalArgumentException("pos " + pos + " len " + len);
        if (length != UNKNOWN && pos >= length || pos >= maxBytes) return -1;
        Cursor c = at(pos);
        if (c == null) return -1;
        int want = (int) Math.min(len, maxBytes - pos), got = 0;
        while (got < want) {
            int n = next(c, dst, off + got, want - got);
            if (n < 0) break;
            got += n;
        }
        return got == 0 ? -1 : got;
    }

    /** 位置 {@code pos} まで進めた流れ。その手前で終わったら null（全体の長さが分かる）。 */
    private Cursor at(long pos) throws IOException {
        if (mine.isClosed()) throw new IOException("閉じた入力");
        Cursor c = null;
        for (Cursor x : cursors) if (x.pos <= pos && (c == null || x.pos > c.pos)) c = x;
        if (c == null) {
            if (cursors.size() == OPEN) drop(cursors.get(0));
            InputStream in = opener.open();
            if (in == null) throw new IOException("流れを開けない");
            c = new Cursor(mine.own(in));
        } else {
            cursors.remove(c);
        }
        cursors.add(c);
        while (c.pos < pos) if (next(c, discard, 0, (int) Math.min(discard.length, pos - c.pos)) < 0) return null;
        return c;
    }

    /** {@code c} から読む。終わりなら長さを覚えて -1。終わったか失敗した流れは閉じる。 */
    private int next(Cursor c, byte[] dst, int off, int len) throws IOException {
        int n;
        try {
            n = c.in.read(dst, off, len);
            if (n == 0) throw new IOException("流れが 0 バイトを返した（pos " + c.pos + "）");
        } catch (IOException | RuntimeException e) {
            cursors.remove(c);
            try {
                mine.release(c.in);
            } catch (RuntimeException closing) {
                e.addSuppressed(closing);
            }
            throw e;
        }
        if (n < 0) {
            length = c.pos;
            drop(c);
        } else {
            c.pos += n;
        }
        return n;
    }

    private void drop(Cursor c) {
        cursors.remove(c);
        mine.release(c.in);
    }

    /** 開いている流れを全て閉じる。 */
    @Override
    public void close() {
        cursors.clear();
        mine.close();
    }
}
