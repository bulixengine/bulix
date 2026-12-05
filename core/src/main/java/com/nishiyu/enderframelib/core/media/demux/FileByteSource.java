package com.nishiyu.enderframelib.core.media.demux;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * ローカルのファイルを位置を指して読む入力（計画書 §3.8 M6i。単体アプリのローカルの {@code <video>}）。読んでよいファイルか
 * （基準のディレクトリの下か）は渡す側（{@code ImageProvider} の {@code LocalFiles}）が決め、ここは読み方だけを持つ。
 * 塊の大きさは {@link MediaReader} が決める（1 回の読みが 1 回の {@link FileChannel#read(ByteBuffer, long)}）。
 */
public final class FileByteSource implements ByteSource {
    private final FileChannel channel;
    private final long length;

    public FileByteSource(Path file) throws IOException {
        channel = FileChannel.open(file, StandardOpenOption.READ);
        long size;
        try {
            size = channel.size();
        } catch (IOException e) {
            channel.close();
            throw e;
        }
        length = size;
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
        int total = 0;
        while (to.hasRemaining()) {
            int n = channel.read(to, pos + total);
            if (n < 0) break;
            total += n;
        }
        return total == 0 ? -1 : total;
    }

    @Override
    public void close() throws IOException {
        channel.close();
    }
}
