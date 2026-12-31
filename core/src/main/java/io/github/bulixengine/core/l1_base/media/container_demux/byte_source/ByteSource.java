package io.github.bulixengine.core.l1_base.media.container_demux.byte_source;

import java.io.Closeable;
import java.io.IOException;

/**
 * 分離器が読む、位置を指して読める入力（計画書 §3.8 BX-216 ②）。メモリ・HTTP の範囲取得（{@link HttpByteSource}）・ファイルとホストの
 * 口（{@link ChannelByteSource}）・開き直せる流れ（{@link StreamByteSource}）がある。
 * 呼び出しは {@link MediaReader} が 1 本のスレッドから行う（{@link ReadAheadSource} で包む入力だけは、裏のスレッドからも同時に読まれる）。
 */
public interface ByteSource extends Closeable {

    /** 長さが分からない。 */
    long UNKNOWN = -1;

    /** 全体の長さ。分からなければ {@link #UNKNOWN}。 */
    long length() throws IOException;

    /**
     * 全体の長さを、分からなければ終わりまで読んで数える（長さが無いと開けない・時間の分からない形式のため）。読み切るのが高い入力（HTTP）は
     * 数えず、{@link #UNKNOWN} のまま返す。
     */
    default long measure() throws IOException {
        return length();
    }

    /** {@code pos} から最大 {@code len} バイトを読む。読んだ数（1 以上）を返し、終わりなら -1。 */
    int read(long pos, byte[] dst, int off, int len) throws IOException;

    @Override
    default void close() throws IOException {}

    /** メモリの上のバイト列（写さずに読む）。 */
    static ByteSource of(byte[] data) {
        return new ByteSource() {
            @Override
            public long length() {
                return data.length;
            }

            @Override
            public int read(long pos, byte[] dst, int off, int len) {
                if (pos < 0) throw new IllegalArgumentException("pos " + pos);
                if (pos >= data.length) return -1;
                int n = (int) Math.min(len, data.length - pos);
                System.arraycopy(data, (int) pos, dst, off, n);
                return n;
            }
        };
    }
}
