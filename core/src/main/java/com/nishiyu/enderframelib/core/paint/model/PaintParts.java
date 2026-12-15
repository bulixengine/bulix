package com.nishiyu.enderframelib.core.paint.model;

import com.nishiyu.enderframelib.core.kernel.memory.AtomTable;

/**
 * 描画 ID を持ち主の節と部品の番号から組む（M3b-4.30e。計画書 §3.4）。命令は ID の綴りを持たず、項目の鍵（{@link PaintKeys}）だけを持つ:
 * <ul>
 *   <li>文書の中の節の部品: 鍵は {@code 節の番号 << 16 | 部品の番号}。ID は「持ち主の節の鍵（{@code HtmlNode#key()}）＋ 部品の番号の綴り」
 *       （{@link #suffix}）。持ち主の節は命令を読む側（層・組んでいる箱）が渡す。</li>
 *   <li>文書の外の木の節（{@code paintHandle} が 0）・シーンの外の重ね描き: 鍵は ID 全体の文字列の鍵（{@link PaintKeys#keyOf(String)}）で、
 *       ID は鍵の原子の名前（{@link AtomTable#nameOf}。原子を足さない）。生成器が ID を綴るのはこのときだけ（{@link #keyOf(int, String, int)}）。</li>
 * </ul>
 *
 * <p>部品の番号は綴りの族ごとの領域に分け、番号から綴りが 1 つに決まる（以前は断片・枠線の片・背景のタイルの鍵が折り返して重なり、綴りは
 * 命令ごとの文字列で持っていた）。領域に収まらない通し番号は領域の中で折り返し、綴りも折り返した番号になる（同じ ID が 2 つ出るだけで、
 * 描く結果は変わらない）。</p>
 * <pre>
 *   0x0000–0x3FFF  _txt_N                文字の断片（文字の影の写しを含む。マスクの文字は 0x3000 から）
 *   0x4000–0x5FFF  _bglI_T               背景の層 I（8 まで）のタイル T（1,024 まで）。層の数 I の _bglI_0 は色だけを切った矩形
 *   0x6000–0x63FF  _maskI_T              マスクの層 I（4 まで）のタイル T（256 まで）
 *   0x6400–0x6BFF  _fK_bglI_T            インラインの断片 K（32 まで）の背景の層 I（4 まで）のタイル T（16 まで）
 *   0x7000         （空）                節自身（錨）
 *   0x7001–0x701F  固定の名前             背景・枠線・フォーム・メディア・スクロールバーほか（{@link #FIXED}）
 *   0x7100–0x710F  _b_round_N            legend を空けた fieldset の角丸の枠線
 *   0x7200–0x723F  _biN                  border-image の区画
 *   0x7300–0x73FF  _tshN                 ぼかした文字の影の層の錨
 *   0x8000–0x87FF  _frag_N               インラインの断片の背景
 *   0x8800–0x8FFF  _b_round_N            インラインの断片の角丸の枠線
 *   0x9000–0x97FF  _flbg_N               ::first-line の背景
 *   0x9800–0x9FFF  _b_DIR_N              インラインの断片の枠線の辺 DIR の片（512 まで）
 *   0xA000–0xAFFF  _b_DIR / _b_DIR_K     枠線の辺 DIR の片 K（1,024 まで。点線の点は片）
 *   0xB000–0xBFFF  _o_DIR / _o_DIR_K     輪郭線の辺の片
 *   0xC000–0xDFFF  _shadow_N             外側の影
 *   0xE000–0xFFFF  _shadow_inN           内側の影
 * </pre>
 */
public final class PaintParts {
    private PaintParts() {
    }

    /** キャンバスの背景（body / html から譲られた背景）。ID は持ち主に依らず {@link #CANVAS_BG_ID}。 */
    public static final int CANVAS_BG = 0x701B;
    /** {@code ::backdrop}。 */
    public static final int BACKDROP = 0x701C;
    /** {@code <svg>} の画像。 */
    public static final int SVG = 0x701D;
    /** キャンバスの背景の ID。 */
    public static final String CANVAS_BG_ID = "bg_root";
    /** マスクの文字の断片の通し番号の始まり（箱の文字の断片と分ける）。 */
    public static final int MASK_TEXT_BASE = 0x3000;

    private static final int TEXT_END = 0x4000;
    private static final int BGL = 0x4000, MASK = 0x6000, FRAG_IMAGE = 0x6400, FRAG_IMAGE_END = 0x6C00;
    private static final int FIXED_BASE = 0x7000, LEGEND_RING = 0x7100, BORDER_IMAGE = 0x7200, TSH = 0x7300, TSH_END = 0x7400;
    private static final int FRAG = 0x8000, FRAG_RING = 0x8800, FIRST_LINE_BG = 0x9000, FRAG_LINE = 0x9800;
    private static final int SIDE = 0xA000, OUTLINE = 0xB000, SHADOW = 0xC000, INSET_SHADOW = 0xE000;

    private static final String[] DIRS = {"top", "right", "bottom", "left"};

    /** 固定の名前の部品（{@code 0x7000 + 添字}）の綴り。null は使わない番号。 */
    private static final String[] FIXED = new String[0x20];

    static {
        FIXED[PaintKeys.PART_NODE - FIXED_BASE] = "";
        FIXED[PaintKeys.PART_BG - FIXED_BASE] = "_bg";
        FIXED[PaintKeys.PART_BORDER - FIXED_BASE] = "_b_round";
        FIXED[PaintKeys.PART_INPUT - FIXED_BASE] = "_input";
        FIXED[PaintKeys.PART_CHECKBOX - FIXED_BASE] = "_input";
        FIXED[PaintKeys.PART_RADIO - FIXED_BASE] = "_input";
        FIXED[PaintKeys.PART_SELECT - FIXED_BASE] = "_select";
        FIXED[PaintKeys.PART_TEXTAREA - FIXED_BASE] = "_textarea";
        FIXED[PaintKeys.PART_CANVAS - FIXED_BASE] = "_canvas";
        FIXED[PaintKeys.PART_SCENE - FIXED_BASE] = "_scene";
        FIXED[PaintKeys.PART_MEDIA - FIXED_BASE] = "_img";
        FIXED[PaintKeys.PART_PLACEHOLDER - FIXED_BASE] = "_ph";
        FIXED[PaintKeys.PART_SCROLLBAR_V - FIXED_BASE] = "_sb_v";
        FIXED[PaintKeys.PART_SCROLLBAR_H - FIXED_BASE] = "_sb_h";
        FIXED[PaintKeys.PART_SCROLLBAR_TRACK_V - FIXED_BASE] = "_sb_vt";
        FIXED[PaintKeys.PART_SCROLLBAR_TRACK_H - FIXED_BASE] = "_sb_ht";
        FIXED[PaintKeys.PART_PROGRESS - FIXED_BASE] = "_progress";
        FIXED[PaintKeys.PART_CIRCLE_BORDER - FIXED_BASE] = "_cb";
        FIXED[PaintKeys.PART_GHOST_IMAGE - FIXED_BASE] = "_ghost_img";
        FIXED[PaintKeys.PART_SCROLLBAR_NODE_V - FIXED_BASE] = "_scrollv";
        FIXED[PaintKeys.PART_SCROLLBAR_NODE_H - FIXED_BASE] = "_scrollh";
        FIXED[PaintKeys.PART_SCROLL_CONTENT - FIXED_BASE] = "_scrollc";
        FIXED[BACKDROP - FIXED_BASE] = "_backdrop";
        FIXED[SVG - FIXED_BASE] = "_svg";
    }

    // ---- 部品の番号（生成器が使う。領域を超える通し番号は折り返す） ----

    /** 文字の断片 {@code _txt_N}。 */
    public static int text(int n) { return n & (TEXT_END - 1); }
    /** 背景の層 {@code i} のタイル {@code t}（{@code _bglI_T}）。 */
    public static int backgroundTile(int i, int t) { return BGL + ((i & 7) << 10) + (t & 0x3FF); }
    /** legend を空けた fieldset の角丸の枠線 {@code _b_round_N}。 */
    public static int legendRing(int n) { return LEGEND_RING + (n & 15); }
    /** マスクの層 {@code i} のタイル {@code t}（{@code _maskI_T}）。 */
    public static int maskTile(int i, int t) { return MASK + ((i & 3) << 8) + (t & 0xFF); }
    /**
     * 鍵 {@code key} の項目がマスクの層のタイル（{@link #maskTile}）なら層の番号（4 で折り返す）、でなければ -1。
     *
     * <p>LIMITATION(制約): 文字列の鍵（文書の外の節・疑似要素）は部品の番号を持たないので -1（{@code mask-composite} は {@code add} で重ねる）。</p>
     */
    public static int maskLayerOf(long key) {
        if (isStringKey(key)) return -1;
        int p = PaintKeys.partOrdinalOf(key);
        return p >= MASK && p < FRAG_IMAGE ? (p - MASK) >> 8 : -1;
    }

    /** border-image の区画 {@code _biN}。 */
    public static int borderImage(int n) { return BORDER_IMAGE + (n & 63); }
    /** 枠線の辺 {@code dir}（0 上・1 右・2 下・3 左）の片 {@code k}（{@code _b_DIR}・{@code _b_DIR_K}）。 */
    public static int borderSide(int dir, int k) { return SIDE + ((dir & 3) << 10) + (k & 0x3FF); }
    /** 輪郭線の辺 {@code dir} の片 {@code k}（{@code _o_DIR}・{@code _o_DIR_K}）。 */
    public static int outlineSide(int dir, int k) { return OUTLINE + ((dir & 3) << 10) + (k & 0x3FF); }
    /** ぼかした文字の影の層の錨 {@code _tshN}。 */
    public static int textShadowAnchor(int n) { return TSH + (n & 0xFF); }
    /** インラインの断片 {@code k} の背景の層 {@code i} のタイル {@code t}（{@code _fK_bglI_T}）。 */
    public static int fragmentTile(int k, int i, int t) { return FRAG_IMAGE + ((k & 31) << 6) + ((i & 3) << 4) + (t & 15); }
    /** インラインの断片の背景 {@code _frag_N}。 */
    public static int fragment(int n) { return FRAG + (n & 0x7FF); }
    /** インラインの断片の角丸の枠線 {@code _b_round_N}。 */
    public static int fragmentRing(int n) { return FRAG_RING + (n & 0x7FF); }
    /** {@code ::first-line} の背景 {@code _flbg_N}。 */
    public static int firstLineBackground(int n) { return FIRST_LINE_BG + (n & 0x7FF); }
    /** インラインの断片の枠線の辺 {@code dir} の片 {@code n}（{@code _b_DIR_N}）。 */
    public static int fragmentSide(int dir, int n) { return FRAG_LINE + ((dir & 3) << 9) + (n & 0x1FF); }
    /** 外側の影 {@code _shadow_N}。 */
    public static int shadow(int n) { return SHADOW + (n & 0x1FFF); }
    /** 内側の影 {@code _shadow_inN}。 */
    public static int insetShadow(int n) { return INSET_SHADOW + (n & 0x1FFF); }

    // ---- 鍵 ----

    /**
     * 持ち主の節（番号 {@code handle}・鍵 {@code ownerKey}）の部品 {@code part} の項目の鍵。文書の中の節は番号の鍵、文書の外の木の節
     * （番号が 0 以下）は ID を綴った文字列の鍵（生成器の側でだけ呼ぶ。原子を足す）。
     */
    public static long keyOf(int handle, String ownerKey, int part) {
        if (handle > 0) return PaintKeys.keyOf(handle, part);
        return ownerKey != null ? PaintKeys.keyOf(idOf(ownerKey, part)) : 0L;
    }

    /** 文字列の鍵か（ID は鍵の原子の名前）。 */
    public static boolean isStringKey(long key) {
        return (key & PaintKeys.STRING_KEY_BIT) != 0;
    }

    /** 文字列の鍵の ID（原子の名前。原子を足さない）。 */
    public static String nameOf(long key) {
        String s = AtomTable.shared().nameOf((int) key);
        return s.isEmpty() ? null : s;
    }

    // ---- ID ----

    /** 鍵 {@code key} の項目の描画 ID（持ち主の節の鍵 {@code owner}。鍵が無ければ null）。部品の綴りのある ID は呼ぶたびに文字列を作る。 */
    public static String idOf(String owner, long key) {
        if (key == 0L) return null;
        if (isStringKey(key)) return nameOf(key);
        return idOf(owner, PaintKeys.partOrdinalOf(key));
    }

    /** 持ち主の節の鍵 {@code owner} と部品 {@code part} の ID。 */
    public static String idOf(String owner, int part) {
        if (part == CANVAS_BG) return CANVAS_BG_ID;
        String o = owner != null ? owner : "";
        if (part == PaintKeys.PART_NODE) return o;
        StringBuilder sb = new StringBuilder(o.length() + 12).append(o);
        appendSuffix(sb, part);
        return sb.toString();
    }

    /** 部品 {@code part} の綴り（持ち主の鍵の後ろに付く部分）。 */
    public static String suffix(int part) {
        StringBuilder sb = new StringBuilder(12);
        appendSuffix(sb, part);
        return sb.toString();
    }

    /** 鍵 {@code key}（持ち主 {@code owner}）の ID が {@code s} か（文字列を作らずに比べる）。 */
    public static boolean idIs(String owner, long key, String s) {
        if (s == null || key == 0L) return false;
        if (isStringKey(key)) return s.equals(nameOf(key));
        int part = PaintKeys.partOrdinalOf(key);
        if (part == CANVAS_BG) return CANVAS_BG_ID.equals(s);
        String o = owner != null ? owner : "";
        return s.startsWith(o) && suffixAt(part, s, o.length()) == s.length();
    }

    /** 鍵 {@code key}（持ち主 {@code owner}）の ID が「持ち主の鍵 ＋ {@code suffix}」か。 */
    public static boolean isPart(String owner, long key, String suffix) {
        if (key == 0L) return false;
        if (isStringKey(key)) {
            String name = nameOf(key);
            String o = owner != null ? owner : "";
            return name != null && name.length() == o.length() + suffix.length() && name.startsWith(o) && name.endsWith(suffix);
        }
        int part = PaintKeys.partOrdinalOf(key);
        return part != CANVAS_BG && suffixAt(part, suffix, 0) == suffix.length();
    }

    private static void appendSuffix(StringBuilder sb, int p) {
        int q;
        if (p < TEXT_END) { sb.append("_txt_").append(p); return; }
        if (p < MASK) { q = p - BGL; sb.append("_bgl").append(q >> 10).append('_').append(q & 0x3FF); return; }
        if (p < FRAG_IMAGE) { q = p - MASK; sb.append("_mask").append(q >> 8).append('_').append(q & 0xFF); return; }
        if (p < FRAG_IMAGE_END) {
            q = p - FRAG_IMAGE;
            sb.append("_f").append(q >> 6).append("_bgl").append((q >> 4) & 3).append('_').append(q & 15);
            return;
        }
        String f = fixed(p);
        if (f != null) { sb.append(f); return; }
        if (p >= LEGEND_RING && p < LEGEND_RING + 16) { sb.append("_b_round_").append(p - LEGEND_RING); return; }
        if (p >= BORDER_IMAGE && p < BORDER_IMAGE + 64) { sb.append("_bi").append(p - BORDER_IMAGE); return; }
        if (p >= TSH && p < TSH_END) { sb.append("_tsh").append(p - TSH); return; }
        if (p >= FRAG && p < FRAG_RING) { sb.append("_frag_").append(p - FRAG); return; }
        if (p >= FRAG_RING && p < FIRST_LINE_BG) { sb.append("_b_round_").append(p - FRAG_RING); return; }
        if (p >= FIRST_LINE_BG && p < FRAG_LINE) { sb.append("_flbg_").append(p - FIRST_LINE_BG); return; }
        if (p >= FRAG_LINE && p < SIDE) { q = p - FRAG_LINE; sb.append("_b_").append(DIRS[q >> 9]).append('_').append(q & 0x1FF); return; }
        if (p >= SIDE && p < SHADOW) {
            q = p - (p < OUTLINE ? SIDE : OUTLINE);
            sb.append(p < OUTLINE ? "_b_" : "_o_").append(DIRS[q >> 10]);
            if ((q & 0x3FF) != 0) sb.append('_').append(q & 0x3FF);
            return;
        }
        if (p >= SHADOW && p < INSET_SHADOW) { sb.append("_shadow_").append(p - SHADOW); return; }
        if (p >= INSET_SHADOW) { sb.append("_shadow_in").append(p - INSET_SHADOW); return; }
        sb.append("_part").append(p);
    }

    /** {@code s} の {@code at} から部品 {@code p} の綴りが続くなら、その終わりの位置（続かなければ -1）。 */
    private static int suffixAt(int p, String s, int at) {
        int q;
        if (p < TEXT_END) return num(s, lit(s, at, "_txt_"), p);
        if (p < MASK) { q = p - BGL; return num(s, lit(s, num(s, lit(s, at, "_bgl"), q >> 10), "_"), q & 0x3FF); }
        if (p < FRAG_IMAGE) { q = p - MASK; return num(s, lit(s, num(s, lit(s, at, "_mask"), q >> 8), "_"), q & 0xFF); }
        if (p < FRAG_IMAGE_END) {
            q = p - FRAG_IMAGE;
            int e = num(s, lit(s, at, "_f"), q >> 6);
            return num(s, lit(s, num(s, lit(s, e, "_bgl"), (q >> 4) & 3), "_"), q & 15);
        }
        String f = fixed(p);
        if (f != null) return lit(s, at, f);
        if (p >= LEGEND_RING && p < LEGEND_RING + 16) return num(s, lit(s, at, "_b_round_"), p - LEGEND_RING);
        if (p >= BORDER_IMAGE && p < BORDER_IMAGE + 64) return num(s, lit(s, at, "_bi"), p - BORDER_IMAGE);
        if (p >= TSH && p < TSH_END) return num(s, lit(s, at, "_tsh"), p - TSH);
        if (p >= FRAG && p < FRAG_RING) return num(s, lit(s, at, "_frag_"), p - FRAG);
        if (p >= FRAG_RING && p < FIRST_LINE_BG) return num(s, lit(s, at, "_b_round_"), p - FRAG_RING);
        if (p >= FIRST_LINE_BG && p < FRAG_LINE) return num(s, lit(s, at, "_flbg_"), p - FIRST_LINE_BG);
        if (p >= FRAG_LINE && p < SIDE) {
            q = p - FRAG_LINE;
            return num(s, lit(s, lit(s, lit(s, at, "_b_"), DIRS[q >> 9]), "_"), q & 0x1FF);
        }
        if (p >= SIDE && p < SHADOW) {
            q = p - (p < OUTLINE ? SIDE : OUTLINE);
            int e = lit(s, lit(s, at, p < OUTLINE ? "_b_" : "_o_"), DIRS[q >> 10]);
            return (q & 0x3FF) != 0 ? num(s, lit(s, e, "_"), q & 0x3FF) : e;
        }
        if (p >= SHADOW && p < INSET_SHADOW) return num(s, lit(s, at, "_shadow_"), p - SHADOW);
        if (p >= INSET_SHADOW) return num(s, lit(s, at, "_shadow_in"), p - INSET_SHADOW);
        return -1;
    }

    private static String fixed(int p) {
        return p >= FIXED_BASE && p < FIXED_BASE + FIXED.length ? FIXED[p - FIXED_BASE] : null;
    }

    /** {@code s} の {@code at} から {@code lit} が続くなら、その終わりの位置（続かない・{@code at} が -1 なら -1）。 */
    private static int lit(String s, int at, String lit) {
        if (at < 0 || !s.startsWith(lit, at)) return -1;
        return at + lit.length();
    }

    /** {@code s} の {@code at} から非負の整数 {@code n} の 10 進の綴りが続くなら、その終わりの位置。 */
    private static int num(String s, int at, int n) {
        if (at < 0) return -1;
        int digits = 1;
        for (int t = n; t >= 10; t /= 10) digits++;
        if (at + digits > s.length()) return -1;
        for (int k = at + digits - 1, v = n; k >= at; k--, v /= 10) {
            if (s.charAt(k) != (char) ('0' + v % 10)) return -1;
        }
        return at + digits;
    }
}
