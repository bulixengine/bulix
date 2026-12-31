package io.github.bulixengine.core.l1_base.media.container_demux.byte_source;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 位置を指して読める口（ローカルのファイル・ホストが渡す {@code SeekableByteChannel}）を読む入力（計画書 §3.8 BX-216。単体アプリのローカルの
 * {@code <video>} と、ホストの資源。BX-404）。読んでよいファイルか（基準のディレクトリの下か）は渡す側（{@code ImageProvider} の
 * {@code LocalFiles}）が決め、ここは読み方だけを持つ。塊の大きさは {@link MediaReader} が決める。
 */
public final class ChannelByteSource implements ByteSource {
    private final SeekableByteChannel channel;
    private final long length;

    /**
     * {@code channel} を読む（この呼び出しから入力のもの。失敗しても閉じる）。
     *
     * @param maxBytes 読む位置の上限（越えた先は終わりとして扱う）
     */
    public ChannelByteSource(SeekableByteChannel channel, long maxBytes) throws IOException {
        this.channel = channel;
        long size = UNKNOWN;
        try {
            size = channel.size();
        } finally {
            if (size == UNKNOWN) channel.close();
        }
        length = Math.min(size, maxBytes);
    }

    /** ローカルのファイル {@code file}。 */
    public static ChannelByteSource file(Path file) throws IOException {
        return new ChannelByteSource(Files.newByteChannel(file), Long.MAX_VALUE);
    }

    @Override
    public long length() {
        return length;
    }

    @Override
    public int read(long pos, byte[] dst, int off, int len) throws IOException {
        if (pos < 0 || len <= 0) throw new IllegalArgumentException("pos " + pos + " len " + len);
        if (pos >= length) return -1;
        ByteBuffer to = ByteBuffer.wrap(dst, off, (int) Math.min(len, length - pos));
        channel.position(pos);
        while (to.hasRemaining()) {
            int n = channel.read(to);
            if (n < 0) break;
            if (n == 0) throw new IOException("入力が 0 バイトを返した（pos " + (pos + to.position() - off) + "）");
        }
        int total = to.position() - off;
        return total == 0 ? -1 : total;
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }
}
