package io.github.bulixengine.core.l1_base.text.font.font_file.woff_decoding;

import java.io.IOException;
import java.io.InputStream;

/**
 * Brotli の静的な辞書と単語の変換（RFC 7932 §8・付録 A・付録 B）。辞書の本体（122,784 B。CRC-32 {@code 0x5136cb04}）は資源
 * {@code brotli-dictionary.bin} に置き、最初に辞書を引く展開のときに読む（読んだら変えない。Java のクラスの初期化が 1 度だけ読ませる）。
 * 変換の表は付録 B を写した 121 組（前に付ける字・基の語への操作・後ろに付ける字。直列にした 648 B の CRC-32 が {@code 0x3d965f81}）。
 */
final class BrotliDictionary {

    /** 語の長さごとの語の数の桁（付録 A の NDBITS）。 */
    static final int[] NDBITS = {0, 0, 0, 0, 10, 10, 11, 11, 10, 10, 10, 10, 10, 9, 9, 8, 7, 7, 8, 7, 7, 6, 6, 5, 5};
    /** 語の長さごとの辞書の中の先頭（§8 の DOFFSET）。 */
    static final int[] DOFFSET = new int[25];
    static final int SIZE;
    /** 変換の数。 */
    static final int TRANSFORMS = 121;
    /** 変換した語の長さの上限（基の語 24 B ＋ 足す字 13 B）。 */
    static final int MAX_WORD = 38;

    static {
        int off = 0;
        for (int len = 0; len < 25; len++) {
            DOFFSET[len] = off;
            if (len >= 4) off += len << NDBITS[len];
        }
        SIZE = off;
    }

    private BrotliDictionary() {}

    /** 辞書の本体（クラスの初期化で 1 度だけ読む）。 */
    private static final class Data {
        static final byte[] BYTES = load();

        private static byte[] load() {
            try (InputStream in = BrotliDictionary.class.getResourceAsStream("brotli-dictionary.bin")) {
                if (in == null) throw new IllegalStateException("brotli-dictionary.bin が無い");
                byte[] b = in.readAllBytes();
                if (b.length != SIZE) throw new IllegalStateException("brotli-dictionary.bin の大きさが違う: " + b.length);
                return b;
            } catch (IOException e) {
                throw new IllegalStateException("brotli-dictionary.bin を読めない", e);
            }
        }
    }

    /**
     * 長さ {@code len} の語の番号 {@code wordId}（§8 の word_id）を変換して {@code dst[at..]} へ書く。書いた長さ（辞書の外・変換の番号の外は -1）。
     * {@code dst} は {@code at + MAX_WORD} まで書けること。
     */
    static int write(byte[] dst, int at, int len, int wordId) {
        if (len < 4 || len > 24) return -1;
        int bits = NDBITS[len];
        int index = wordId & ((1 << bits) - 1);
        int transform = wordId >>> bits;
        if (transform >= TRANSFORMS) return -1;
        int word = DOFFSET[len] + index * len;
        byte[] dict = Data.BYTES;
        int p = at;
        String prefix = PREFIX[transform];
        for (int i = 0; i < prefix.length(); i++) dst[p++] = (byte) prefix.charAt(i);
        int type = TYPE[transform];
        int skip = type >= 3 && type <= 11 ? type - 2 : 0;
        int cut = type >= 12 ? type - 11 : 0;
        int n = Math.max(0, len - skip - cut);
        System.arraycopy(dict, word + Math.min(skip, len), dst, p, n);
        if (type == 1 && n > 0) ferment(dst, p, n);
        else if (type == 2) {
            for (int i = 0; i < n; ) i += ferment(dst, p + i, n - i);
        }
        p += n;
        String suffix = SUFFIX[transform];
        for (int i = 0; i < suffix.length(); i++) dst[p++] = (byte) suffix.charAt(i);
        return p - at;
    }

    /** §8 の Ferment（小文字の ASCII と UTF-8 の 2・3 バイトの字の大文字化）。進めたバイト数。 */
    private static int ferment(byte[] w, int at, int len) {
        int c = w[at] & 0xFF;
        if (c < 192) {
            if (c >= 97 && c <= 122) w[at] ^= 32;
            return 1;
        }
        if (c < 224) {
            if (1 < len) w[at + 1] ^= 32;
            return 2;
        }
        if (2 < len) w[at + 2] ^= 5;
        return 3;
    }

    /** 変換を付録 B の直列（前の字・0・操作・後ろの字・0）にした列（表の写しを CRC で確かめるテスト用）。 */
    static byte[] serializedTransforms() {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(648);
        for (int t = 0; t < TRANSFORMS; t++) {
            for (int i = 0; i < PREFIX[t].length(); i++) out.write(PREFIX[t].charAt(i));
            out.write(0);
            out.write(TYPE[t]);
            for (int i = 0; i < SUFFIX[t].length(); i++) out.write(SUFFIX[t].charAt(i));
            out.write(0);
        }
        return out.toByteArray();
    }

    // ---- 付録 B（操作: 0 そのまま・1 頭を大文字・2 全部を大文字・3〜11 頭の 1〜9 字を落とす・12〜20 末の 1〜9 字を落とす）
    private static final String[] PREFIX = {
            "", "", " ", "", "", "", " ", "s ", "", "", "", "", "", ", ", "", " ", "", "", "e ", "", "", "", "", "", "", "", "",
            "", "", "", " ", "", ".", " ", "", "", "", "", "", "", "", " the ", "", "", "", "", "", "", "", "", "", "", " ", "",
            "", "", "", "", "", "", "", "", " the ", "", "", " ", "", ".", "", "", "", " ", ".com/", " the ", "", "", "", ".",
            "", "", "", " ", "", " ", "", " ", "", "", "", " ", "", " ", "", "", "", "", " ", "", " ", "", "", "",
            "\u00c2\u00a0", " ", "", "", "", "", "", " ", " ", " ", "", "", "", " ", "", " ", " ", " ", " "
    };
    private static final byte[] TYPE = {
            0, 0, 0, 3, 1, 0, 0, 0, 0, 1, 0, 4, 12, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 14, 0, 0, 5, 13, 0, 0, 1, 0, 0, 0, 6, 0, 0, 0,
            0, 7, 8, 0, 15, 0, 2, 0, 0, 0, 18, 12, 0, 0, 0, 0, 11, 9, 17, 0, 1, 19, 0, 0, 0, 16, 20, 1, 1, 0, 2, 1, 0, 0, 0, 0,
            1, 0, 0, 0, 1, 1, 0, 0, 0, 2, 0, 2, 0, 2, 1, 0, 0, 1, 0, 0, 2, 0, 1, 2, 0, 1, 0, 2, 0, 0, 1, 2, 0, 2, 1, 1, 2, 2, 2,
            2, 2, 2, 2, 2, 1, 2, 1
    };
    private static final String[] SUFFIX = {
            "", " ", " ", "", " ", " the ", "", " ", " of ", "", " and ", "", "", " ", ", ", " ", " in ", " to ", " ", "\"", ".",
            "\">", "\n", "", "]", " for ", "", "", " a ", " that ", "", ". ", "", ", ", "", " with ", "'", " from ", " by ", "",
            "", "", "", ". The ", "", " on ", " as ", " is ", "", "ing ", "\n\t", ":", ". ", "ed ", "", "", "", "(", ", ", "",
            " at ", "ly ", " of ", "", "", ", ", "\"", "(", " ", "\">", "=\"", ".", "", " of the ", "'", ". This ", ",", " ",
            "(", ".", " not ", "=\"", "er ", " ", "al ", "", "='", "\"", ". ", "(", "ful ", ". ", "ive ", "less ", "'", "est ",
            ".", "\">", "='", ",", "ize ", ".", "", ",", "=\"", "=\"", "ous ", ", ", "='", ",", "=\"", ", ", ",", "(", ". ", ".",
            "='", ". ", "=\"", "='", "='"
    };
}
