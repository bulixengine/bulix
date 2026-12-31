package io.github.bulixengine.core.l2_document.dom.node_tree;

/**
 * セレクタ照合の足切りに使う、節ごとの索引（BX-198。計画書 §3.7）。
 *
 * <ul>
 *   <li><b>class のハッシュ</b>（{@link HtmlNode#classHashes}）: class 属性の語の {@code String#hashCode}。照合は整数の比較で
 *       候補を絞り、ハッシュが一致したときだけ class 属性の語と文字列で確かめる（{@link #hasClass(HtmlNode, String, int)}）。</li>
 *   <li><b>自分の Bloom</b>（{@link HtmlNode#selfBloom}）: タグ・id・class の名前の 64-bit Bloom（{@link #nameBits}）。複合セレクタが
 *       要るビットを含まなければ、その節には確実に一致しない。</li>
 *   <li><b>子孫の Bloom</b>（{@link HtmlNode#subtreeBloom}）: 自分と子の並びに載った子孫の自分の Bloom の和の<b>上位集合</b>
 *       （子孫が外れても落とさない。偽陽性だけを許す）。{@code :has()} の足切りに使う。</li>
 * </ul>
 *
 * <p>どれも属性の変化（{@link AttributeMap} が id / class の変化を知らせる）と子の並びへの追加のたびにその場で保つので、
 * 節の番号（{@link NodeIds}）の有無に依らず、切り離された木・仮想の節でも正しい。</p>
 *
 * <p>名前は辞書に振らない（BX-238）。以前はプロセス共有で解放の無い辞書 {@code AtomTable} の番号を使ったので、連番の id・class を
 * 付け替え続けるアプリで辞書が上限（約 419 万）に当たった。Bloom は名前のハッシュだけで決まるので、セレクタの側も名前の登録の順に
 * 依らず要るビットを求められる。</p>
 */
public final class SelectorIndex {
    private static final int[] NO_HASHES = new int[0];

    private SelectorIndex() {}

    /** 作りたての節（属性はまだ無い）。タグだけの Bloom を持つ。 */
    static void init(HtmlNode n) {
        long self = nameBits(n.tag);
        n.classHashes = NO_HASHES;
        n.selfBloom = self;
        n.subtreeBloom = self;
    }

    /** id / class 属性が変わった。class のハッシュと自分の Bloom を作り直し、子孫の Bloom の上位集合を祖先へ広げる。 */
    static void identityChanged(HtmlNode n) {
        String cls = n.attrs.get("class");
        int[] hashes = classHashesOf(cls);
        long self = nameBits(n.tag) | nameBits(n.attrs.get("id"));
        for (int h : hashes) self |= hashBits(h);
        n.classHashes = hashes;
        n.selfBloom = self;
        orUp(n, self);
    }

    /** {@code child} の部分木が {@code parent} の子の並びに加わった。子孫の Bloom を祖先へ広げる。 */
    static void attached(HtmlNode parent, HtmlNode child) {
        orUp(parent, child.subtreeBloom);
    }

    /**
     * {@code start} から子の並びを根へ向かって、子孫の Bloom に {@code bits} を足す。親の子孫の Bloom は子のものを
     * 常に含む（足すのは追加と属性の変化のときだけ）ので、既に含んでいる祖先で止めてよい。
     */
    private static void orUp(HtmlNode start, long bits) {
        for (HtmlNode cur = start; cur != null; cur = cur.listed ? cur.parent : null) {
            long before = cur.subtreeBloom;
            if ((before | bits) == before) return;
            cur.subtreeBloom = before | bits;
        }
    }

    // ------------------------------------------------------------------
    // 名前のハッシュと Bloom
    // ------------------------------------------------------------------

    /** 名前の 64-bit Bloom マスク（2 ビット）。名前のハッシュだけで決まる。{@code null} と空文字列は 0。 */
    public static long nameBits(String name) {
        return name == null || name.isEmpty() ? 0L : hashBits(name.hashCode());
    }

    /** ハッシュ {@code h}（{@code String#hashCode}）の Bloom マスク（2 ビット）。 */
    static long hashBits(int h) {
        long z = ((h & 0xFFFFFFFFL) + 1) * 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z ^= z >>> 31;
        return (1L << (z & 63)) | (1L << ((z >>> 17) & 63));
    }

    /** {@code haystack} が {@code needle} の全ビットを含むか。含まなければ、その集合に名前は確実に無い。 */
    public static boolean mayContain(long haystack, long needle) {
        return (haystack & needle) == needle;
    }

    /** class 属性の語（ASCII の空白で区切る）のハッシュ。語の文字列は作らない。 */
    private static int[] classHashesOf(String cls) {
        if (cls == null) return NO_HASHES;
        int count = 0;
        for (int i = 0, n = cls.length(); i < n; ) {
            while (i < n && isSpace(cls.charAt(i))) i++;
            if (i == n) break;
            count++;
            while (i < n && !isSpace(cls.charAt(i))) i++;
        }
        if (count == 0) return NO_HASHES;
        int[] out = new int[count];
        int k = 0;
        for (int i = 0, n = cls.length(); i < n; ) {
            while (i < n && isSpace(cls.charAt(i))) i++;
            if (i == n) break;
            int h = 0;
            while (i < n && !isSpace(cls.charAt(i))) h = 31 * h + cls.charAt(i++); // String#hashCode と同じ
            out[k++] = h;
        }
        return out;
    }

    /** class 属性に語 {@code name} があるか（文字列で確かめる）。 */
    private static boolean containsToken(String cls, String name) {
        if (cls == null) return false;
        int len = name.length();
        for (int i = 0, n = cls.length(); i < n; ) {
            while (i < n && isSpace(cls.charAt(i))) i++;
            int start = i;
            while (i < n && !isSpace(cls.charAt(i))) i++;
            if (i - start == len && cls.regionMatches(start, name, 0, len)) return true;
        }
        return false;
    }

    /** 語の区切り（以前の {@code \s+} の分割と同じ文字）。 */
    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\u000B' || c == '\f' || c == '\r';
    }

    // ------------------------------------------------------------------
    // 照合からの問い合わせ
    // ------------------------------------------------------------------

    /** 複合セレクタが要るビット {@code need} を自分の Bloom が含まない（確実に一致しない）か。 */
    public static boolean rejectsSelf(HtmlNode n, long need) {
        return need != 0L && !mayContain(n.selfBloom, need);
    }

    /** 子孫に {@code need} を含む節が確実に無いか（{@code :has()} の足切り）。 */
    public static boolean rejectsDescendants(HtmlNode n, long need) {
        return need != 0L && !mayContain(n.subtreeBloom, need);
    }

    /** class 属性の語に {@code name}（ハッシュ {@code hash} = {@code name.hashCode()}）があるか。ハッシュが一致したら文字列で確かめる。 */
    public static boolean hasClass(HtmlNode n, String name, int hash) {
        int[] hashes = n.classHashes;
        for (int i = 0; i < hashes.length; i++) {
            if (hashes[i] == hash) return containsToken(n.attrs.get("class"), name);
        }
        return false;
    }

    /** class 属性の語に {@code className} があるか（前後の空白は除く）。 */
    public static boolean hasClass(HtmlNode n, String className) {
        if (className == null) return false;
        String name = className.trim();
        return !name.isEmpty() && hasClass(n, name, name.hashCode());
    }

    /** 自分の Bloom（検査用）。 */
    public static long selfBloom(HtmlNode n) { return n.selfBloom; }

    /** 子孫の Bloom（検査用）。 */
    public static long subtreeBloom(HtmlNode n) { return n.subtreeBloom; }

    /** class のハッシュの写し（検査用）。 */
    public static int[] classHashes(HtmlNode n) { return n.classHashes.clone(); }
}
