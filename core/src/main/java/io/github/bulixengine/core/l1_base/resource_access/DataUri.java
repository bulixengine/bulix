package io.github.bulixengine.core.l1_base.resource_access;

/**
 * {@code data:} の URI の本文を復号する唯一の口（画像・SVG・書体・3D のモデル）。復号の前に本文を 1 回走査して復号した後の
 * バイト数を数え、上限を越えるものは確保せずに断る（BX-263 ⑤・決定 BO。巨大な {@code data:} でメモリを尽きさせない）。
 *
 * <p>復号は WHATWG Fetch の {@code data:} URL の処理に合わせる: {@code ;base64} は「寛容な base64」（ASCII の空白を除き、
 * 末尾の {@code =} を 2 つまで許し、それ以外の文字があれば失敗）、それ以外は本文の UTF-8 を百分率の符号だけ戻す
 * （{@code +} は空白にしない）。
 */
public final class DataUri {

    /** 復号した後の既定の上限（HTTP の画像・書体の応答の上限と同じ）。 */
    public static final int MAX_BYTES = 20 * 1024 * 1024;

    private DataUri() {}

    /** {@code data:} で始まるか（大文字小文字を問わない）。 */
    public static boolean is(String src) {
        return src != null && src.regionMatches(true, 0, "data:", 0, 5);
    }

    /** 本文が {@code ;base64} か。{@code data:} でない・{@code ,} が無ければ false。 */
    public static boolean isBase64(String uri) {
        int comma = is(uri) ? uri.indexOf(',', 5) : -1;
        return comma >= 0 && base64Header(uri, comma);
    }

    /** {@link #decode(String, int)} を既定の上限 {@link #MAX_BYTES} で。 */
    public static byte[] decode(String uri) {
        return decode(uri, MAX_BYTES);
    }

    /**
     * 本文を復号する。{@code data:} でない・{@code ,} が無い・base64 が壊れている・復号した後が {@code maxBytes} を越えるときは null
     * （越えるかは復号の前に数えて判定し、本文の写しも作らない）。
     */
    public static byte[] decode(String uri, int maxBytes) {
        if (!is(uri)) return null;
        int comma = uri.indexOf(',', 5);
        if (comma < 0) return null;
        int from = comma + 1;
        if (base64Header(uri, comma)) {
            long n = base64Length(uri, from);
            return n < 0 || n > maxBytes ? null : decodeBase64(uri, from, (int) n);
        }
        long n = percentLength(uri, from);
        return n > maxBytes ? null : decodePercent(uri, from, (int) n);
    }

    /** 見出し（{@code data:} と {@code ,} の間）が空白を除いて {@code ;base64} で終わるか。 */
    private static boolean base64Header(String uri, int comma) {
        int end = comma;
        while (end > 5 && isAsciiSpace(uri.charAt(end - 1))) end--;
        if (end - 7 < 5) return false;
        return uri.regionMatches(true, end - 6, "base64", 0, 6) && headerSemicolon(uri, end - 7);
    }

    /** {@code at} から前へ空白を飛ばして {@code ;} があるか（「; base64」の空白は仕様が許す）。 */
    private static boolean headerSemicolon(String uri, int at) {
        for (int i = at; i >= 5; i--) {
            char c = uri.charAt(i);
            if (c == ';') return true;
            if (c != ' ') return false;
        }
        return false;
    }

    private static boolean isAsciiSpace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\f' || c == '\r';
    }

    /** 寛容な base64 の復号した後のバイト数。壊れていれば -1。 */
    private static long base64Length(String s, int from) {
        long count = 0;
        int pad = 0;
        for (int i = from, n = s.length(); i < n; i++) {
            char c = s.charAt(i);
            if (isAsciiSpace(c)) continue;
            if (c == '=') {
                pad++;
                continue;
            }
            if (pad > 0 || b64(c) < 0) return -1; // = の後ろの文字・字母の外の文字
            count++;
        }
        if (pad > 2 || (pad > 0 && (count + pad) % 4 != 0)) return -1;
        if (count % 4 == 1) return -1;
        return count / 4 * 3 + (count % 4 == 0 ? 0 : count % 4 - 1);
    }

    private static byte[] decodeBase64(String s, int from, int n) {
        byte[] out = new byte[n];
        int acc = 0, bits = 0, o = 0;
        for (int i = from, len = s.length(); i < len && o < n; i++) {
            char c = s.charAt(i);
            if (isAsciiSpace(c) || c == '=') continue;
            acc = (acc << 6 | b64(c)) & 0xFFFFFF;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out[o++] = (byte) (acc >> bits);
            }
        }
        return out;
    }

    /** 百分率の符号を戻した後のバイト数（本文の文字は UTF-8 で数える）。 */
    private static long percentLength(String s, int from) {
        long n = 0;
        for (int i = from, len = s.length(); i < len; i++) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < len && hex(s.charAt(i + 1)) >= 0 && hex(s.charAt(i + 2)) >= 0) {
                n++;
                i += 2;
            } else if (c < 0x80) {
                n++;
            } else if (c < 0x800) {
                n += 2;
            } else if (Character.isHighSurrogate(c) && i + 1 < len && Character.isLowSurrogate(s.charAt(i + 1))) {
                n += 4;
                i++;
            } else {
                n += Character.isSurrogate(c) ? 1 : 3; // 対の無いサロゲートは String#getBytes と同じく '?' 1 バイト
            }
        }
        return n;
    }

    private static byte[] decodePercent(String s, int from, int n) {
        byte[] out = new byte[n];
        int o = 0;
        for (int i = from, len = s.length(); i < len; i++) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < len && hex(s.charAt(i + 1)) >= 0 && hex(s.charAt(i + 2)) >= 0) {
                out[o++] = (byte) (hex(s.charAt(i + 1)) << 4 | hex(s.charAt(i + 2)));
                i += 2;
            } else if (c < 0x80) {
                out[o++] = (byte) c;
            } else if (c < 0x800) {
                out[o++] = (byte) (0xC0 | c >> 6);
                out[o++] = (byte) (0x80 | c & 0x3F);
            } else if (Character.isHighSurrogate(c) && i + 1 < len && Character.isLowSurrogate(s.charAt(i + 1))) {
                int cp = Character.toCodePoint(c, s.charAt(++i));
                out[o++] = (byte) (0xF0 | cp >> 18);
                out[o++] = (byte) (0x80 | cp >> 12 & 0x3F);
                out[o++] = (byte) (0x80 | cp >> 6 & 0x3F);
                out[o++] = (byte) (0x80 | cp & 0x3F);
            } else if (Character.isSurrogate(c)) {
                out[o++] = '?';
            } else {
                out[o++] = (byte) (0xE0 | c >> 12);
                out[o++] = (byte) (0x80 | c >> 6 & 0x3F);
                out[o++] = (byte) (0x80 | c & 0x3F);
            }
        }
        return out;
    }

    /** base64 の字母の値（字母の外は -1）。 */
    private static int b64(char c) {
        if (c >= 'A' && c <= 'Z') return c - 'A';
        if (c >= 'a' && c <= 'z') return c - 'a' + 26;
        if (c >= '0' && c <= '9') return c - '0' + 52;
        return c == '+' ? 62 : c == '/' ? 63 : -1;
    }

    private static int hex(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        char l = Character.toLowerCase(c);
        return l >= 'a' && l <= 'f' ? l - 'a' + 10 : -1;
    }
}
