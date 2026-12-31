package io.github.bulixengine.core.l1_base.media.container_demux.mp3_and_ogg;

import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;

/**
 * Vorbis の包みの長さ（標本の数）を、識別の見出しの 2 つの窓の大きさと、設定の見出しの末尾にあるモードの表（各モードが長い窓か）から求める
 * （計画書 §3.8 BX-216 ②）。設定の見出しは符号帳から読むと長いので、ffmpeg の {@code vorbis_parser} と同じく末尾から後ろ向きにモードの表を探す。
 * 長さは「前の窓の 1/4 ＋ 今の窓の 1/4」。
 */
final class VorbisDurations {
    final int shortBlock, longBlock;
    private final boolean[] modeLong;
    private final int modeMask, prevMask;
    private int previous;

    VorbisDurations(byte[] id, byte[] setup) throws MediaFormatException {
        if (id.length < 30 || id[0] != 1 || !vorbis(id)) throw new MediaFormatException("Vorbis の識別の見出しが壊れている");
        int b0 = id[28] & 0xF, b1 = id[28] >> 4 & 0xF;
        if (b0 < 6 || b1 > 13 || b0 > b1) throw new MediaFormatException("Vorbis の窓の大きさ " + b0 + " / " + b1);
        shortBlock = 1 << b0;
        longBlock = 1 << b1;
        if (setup.length < 7 || setup[0] != 5 || !vorbis(setup)) throw new MediaFormatException("Vorbis の設定の見出しが壊れている");
        Bits g = new Bits(setup);
        int framing = 0;
        while (g.left() > 97) {
            if (g.bit() != 0) {
                framing = g.count;
                break;
            }
        }
        if (framing == 0) throw new MediaFormatException("Vorbis の設定の見出しに framing のビットが無い");
        int modes = 0, lastModes = 0;
        while (g.left() >= 97) {
            if (g.bits(8) > 63 || g.bits(16) != 0 || g.bits(16) != 0) break;
            g.bits(1);
            if (++modes > 64) break;
            int save = g.count;
            if (g.bits(6) + 1 == modes) lastModes = modes;
            g.count = save;
        }
        if (lastModes == 0 || lastModes > 63) throw new MediaFormatException("Vorbis のモードの表が見つからない");
        modeLong = new boolean[lastModes];
        int log2 = lastModes - 1 <= 0 ? 0 : 31 - Integer.numberOfLeadingZeros(lastModes - 1); // ffmpeg の av_log2（0 は 0）
        modeMask = ((1 << (log2 + 1)) - 1) << 1;
        prevMask = (modeMask | 1) + 1;
        g.count = framing;
        for (int i = lastModes - 1; i >= 0; i--) {
            g.count += 40;
            modeLong[i] = g.bit() != 0;
        }
        previous = shortBlock;
    }

    private static boolean vorbis(byte[] b) {
        return b[1] == 'v' && b[2] == 'o' && b[3] == 'r' && b[4] == 'b' && b[5] == 'i' && b[6] == 's';
    }

    /** 流れの始めとシークの後に呼ぶ（前の窓を短い窓とみなす）。 */
    void reset() {
        previous = shortBlock;
    }

    /** 包みの長さ。見出しの包み・壊れた包みは 0。 */
    int duration(byte[] b, int off, int len) {
        if (len < 1 || (b[off] & 1) != 0) return 0;
        int mode = modeLong.length == 1 ? 0 : (b[off] & modeMask) >> 1;
        if (mode >= modeLong.length) return 0;
        int prev = previous;
        if (modeLong[mode]) prev = (b[off] & prevMask) != 0 ? longBlock : shortBlock;
        int cur = modeLong[mode] ? longBlock : shortBlock;
        previous = cur;
        return (prev + cur) >> 2;
    }

    /** 末尾から前へ、元のビットの順（下位から）を逆に読む。 */
    private static final class Bits {
        private final byte[] b;
        int count;

        Bits(byte[] b) {
            this.b = b;
        }

        int left() {
            return b.length * 8 - count;
        }

        int bit() {
            if (count >= b.length * 8) return 0;
            int v = b[b.length - 1 - (count >> 3)] >> (7 - (count & 7)) & 1;
            count++;
            return v;
        }

        int bits(int n) {
            int v = 0;
            for (int i = 0; i < n; i++) v = v << 1 | bit();
            return v;
        }
    }
}
