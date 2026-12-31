package io.github.bulixengine.core.l1_base.media.container_demux.mp4;

import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.ByteSource;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import java.io.IOException;

/** MP4（ISO BMFF）の 1 つの箱の見出しを読む使い回しの入れ物（計画書 §3.8 BX-216 ②）。 */
public final class Mp4Box {
    public static final int FTYP = fourcc("ftyp"), MOOV = fourcc("moov"), MOOF = fourcc("moof"), SIDX = fourcc("sidx"), MDAT = fourcc("mdat"),
            MVHD = fourcc("mvhd"), MVEX = fourcc("mvex"), TREX = fourcc("trex"), TRAK = fourcc("trak"), TKHD = fourcc("tkhd"),
            EDTS = fourcc("edts"), ELST = fourcc("elst"), MDIA = fourcc("mdia"), MDHD = fourcc("mdhd"), HDLR = fourcc("hdlr"),
            MINF = fourcc("minf"), STBL = fourcc("stbl"), STSD = fourcc("stsd"), STTS = fourcc("stts"), CTTS = fourcc("ctts"),
            STSS = fourcc("stss"), STSC = fourcc("stsc"), STSZ = fourcc("stsz"), STZ2 = fourcc("stz2"), STCO = fourcc("stco"),
            CO64 = fourcc("co64"), TRAF = fourcc("traf"), TFHD = fourcc("tfhd"), TFDT = fourcc("tfdt"), TRUN = fourcc("trun"),
            VIDE = fourcc("vide"), SOUN = fourcc("soun");

    /** 箱の始まり・中身の始まり・終わり（終わりは含まない）。 */
    long start, body, end;
    int type;

    /**
     * {@code pos} から箱を 1 つ読む。{@code parentEnd} までに見出しが収まらなければ false。トップの箱（{@code top}）は
     * ファイルが途中で切れていても読み（終わりがファイルの外でよい）、子の箱が親を越えたら {@link MediaFormatException}。
     */
    boolean read(MediaReader r, long pos, long parentEnd, boolean top) throws IOException {
        if (pos > parentEnd - 8 || !r.has(pos + 7)) return false;
        long size = r.u32(pos);
        int header = 8;
        if (size == 1) {
            if (pos > parentEnd - 16 || !r.has(pos + 15)) return false;
            size = r.u64(pos + 8);
            header = 16;
            if (size < 0) throw new MediaFormatException("箱の大きさが大きすぎる");
        } else if (size == 0) {
            long len = r.length();
            size = top ? (len == ByteSource.UNKNOWN ? Long.MAX_VALUE - pos : len - pos) : parentEnd - pos;
        }
        if (size < header) throw new MediaFormatException("箱の大きさ " + size + " が見出しより小さい（pos " + pos + "）");
        if (size > Long.MAX_VALUE - pos) throw new MediaFormatException("箱の大きさが大きすぎる（pos " + pos + "）");
        long e = pos + size;
        if (!top && e > parentEnd) throw new MediaFormatException("子の箱が親を越える（pos " + pos + "）");
        start = pos;
        body = pos + header;
        end = e;
        type = (int) r.u32(pos + 4);
        return true;
    }

    /** 中身の大きさ。 */
    long bodySize() {
        return end - body;
    }

    public static int fourcc(String s) {
        return s.charAt(0) << 24 | s.charAt(1) << 16 | s.charAt(2) << 8 | s.charAt(3);
    }

    static String name(int fourcc) {
        char[] c = {(char) (fourcc >>> 24 & 0xFF), (char) (fourcc >>> 16 & 0xFF), (char) (fourcc >>> 8 & 0xFF), (char) (fourcc & 0xFF)};
        for (int i = 0; i < 4; i++) if (c[i] < 0x20 || c[i] > 0x7E) c[i] = '?';
        return new String(c);
    }
}
