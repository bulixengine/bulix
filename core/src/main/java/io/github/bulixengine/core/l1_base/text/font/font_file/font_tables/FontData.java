package io.github.bulixengine.core.l1_base.text.font.font_file.font_tables;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * 書体のバイト列の読み口（big-endian・読むだけ）。範囲の外を読むと {@link MalformedFontException}。
 *
 * <p>ファイルは {@code FileChannel#map} で写し、表は写しの slice として読む（ヒープへ写さない）。メモリの書体
 * （{@code @font-face}）は受け取った配列をそのまま包む。どちらも位置を動かさない絶対の読みだけを使うので、
 * 同じ書体を複数のスレッドから読んでよい。</p>
 */
public final class FontData {

    /** 書体 1 つの上限（これより大きいファイルは開かない）。 */
    public static final long MAX_FILE_BYTES = 1L << 30;

    private final ByteBuffer buf;
    private final int length;

    private FontData(ByteBuffer buf) {
        this.buf = buf.slice().order(ByteOrder.BIG_ENDIAN);
        this.length = this.buf.capacity();
    }

    /** ファイルを読むだけで写す。大きすぎる・読めないときは {@code IOException}。 */
    public static FontData map(Path file) throws IOException {
        try (FileChannel ch = FileChannel.open(file, StandardOpenOption.READ)) {
            long size = ch.size();
            if (size <= 0 || size > MAX_FILE_BYTES) throw new IOException("font file size out of range: " + size);
            return new FontData(ch.map(FileChannel.MapMode.READ_ONLY, 0, size));
        }
    }

    /** 配列を写さずに包む。 */
    public static FontData wrap(byte[] bytes) {
        return new FontData(ByteBuffer.wrap(bytes));
    }

    public int length() {
        return length;
    }

    /** {@code [offset, offset + size)} の部分。範囲の外なら {@link MalformedFontException}。 */
    public FontData slice(int offset, int size) {
        check(offset, size);
        return new FontData(buf.slice(offset, size));
    }

    /** {@code offset} から終わりまでの部分。 */
    public FontData sliceFrom(int offset) {
        check(offset, 0);
        return slice(offset, length - offset);
    }

    /** 読むだけの {@code ByteBuffer}（位置 0・big-endian）。{@code KerningTable} のような外の読み手に渡す。 */
    public ByteBuffer buffer() {
        return buf.asReadOnlyBuffer().order(ByteOrder.BIG_ENDIAN);
    }

    /** {@code [offset, offset + size)} の写し（PNG の埋め込みのような小さな塊だけに使う）。 */
    public byte[] copy(int offset, int size) {
        check(offset, size);
        byte[] out = new byte[size];
        buf.get(offset, out);
        return out;
    }

    public boolean inRange(int offset, int size) {
        return offset >= 0 && size >= 0 && offset <= length - size;
    }

    private void check(int offset, int size) {
        if (!inRange(offset, size)) throw new MalformedFontException("read out of range: " + offset + "+" + size + " > " + length);
    }

    public int u8(int offset) {
        check(offset, 1);
        return buf.get(offset) & 0xFF;
    }

    public int s8(int offset) {
        check(offset, 1);
        return buf.get(offset);
    }

    public int u16(int offset) {
        check(offset, 2);
        return buf.getShort(offset) & 0xFFFF;
    }

    public int s16(int offset) {
        check(offset, 2);
        return buf.getShort(offset);
    }

    public int u24(int offset) {
        check(offset, 3);
        return ((buf.get(offset) & 0xFF) << 16) | ((buf.get(offset + 1) & 0xFF) << 8) | (buf.get(offset + 2) & 0xFF);
    }

    public int s32(int offset) {
        check(offset, 4);
        return buf.getInt(offset);
    }

    /** 符号なし 32 ビット。int に収まらない値（2^31 以上）は {@link MalformedFontException}（位置・数としては使えない）。 */
    public int u32(int offset) {
        int v = s32(offset);
        if (v < 0) throw new MalformedFontException("u32 too large at " + offset);
        return v;
    }

    /** 4 文字の札（{@link #tag(String)} と同じ並び）。 */
    public int tagAt(int offset) {
        return s32(offset);
    }

    /** F2DOT14（2.14 の固定小数点）。 */
    public float f2dot14(int offset) {
        return s16(offset) / 16384f;
    }

    /** Fixed（16.16 の固定小数点）。 */
    public double fixed(int offset) {
        return s32(offset) / 65536.0;
    }

    /** 4 文字の札を int にする（{@code "glyf"} → {@code 0x676C7966}）。 */
    public static int tag(String s) {
        return (s.charAt(0) << 24) | (s.charAt(1) << 16) | (s.charAt(2) << 8) | s.charAt(3);
    }
}
