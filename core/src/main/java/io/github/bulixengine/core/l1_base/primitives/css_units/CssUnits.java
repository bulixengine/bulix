package io.github.bulixengine.core.l1_base.primitives.css_units;


import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * CSS の単位の唯一の表（CSS Values 4 §6・§7。BX-325 ①。計画書 §1.3 決定 DB）。単位ごとに、基本型（長さ・角度・時間・周波数・解像度・
 * {@code fr}）、何を基準にするか（絶対・字・根の字・ビューポート・問い合わせコンテナ）、正準の単位（px・deg・s・Hz・dppx）への倍率、
 * ビューポートとコンテナの単位の軸（幅・高さ・行・ブロック・小さい方・大きい方）を持つ。
 *
 * <p>何が壊れていたか: 単位の知識が 7 か所に写されていた（数式の型・数式の評価・算出値の簡約・算出の置き換え・登録したカスタム
 * プロパティ・メディア特性の解像度・描画の角度）。写しごとに知っている単位が違い（{@code rex}・{@code rch}・{@code ric}・{@code rcap} は
 * どこにも無く、{@code x} を解像度と読むのは半分だけ）、{@code vi}・{@code vb}・{@code cqi}・{@code cqb} は書字方向を見ずに幅・高さへ
 * 決め打ちしていた。</p>
 */
public final class CssUnits {
    private CssUnits() {}

    /** 単位の基本型（CSS Typed OM の基本型と同じ並び。{@code CssMath} の型の指数の添字）。 */
    public enum Category { LENGTH, ANGLE, TIME, FREQUENCY, RESOLUTION, FLEX }

    /** 長さの単位が何を基準にするか。長さ以外は {@link #ABSOLUTE}。 */
    public enum Basis {
        /** 正準の単位への倍率が決まっている（px・in・deg・ms…）。 */
        ABSOLUTE,
        /** 要素の字（em・ex・ch・cap・ic・lh）。 */
        FONT,
        /** 根の要素の字（rem・rex・rch・rcap・ric・rlh）。 */
        ROOT_FONT,
        /** ビューポート（vw・svh・dvi…）。 */
        VIEWPORT,
        /** 問い合わせコンテナ（cqw・cqi…）。コンテナが無ければ小ビューポート。 */
        CONTAINER
    }

    /** ビューポートとコンテナの単位の軸。{@link #INLINE}・{@link #BLOCK} は要素の書字方向で幅・高さに決まる。 */
    public enum Axis { NONE, WIDTH, HEIGHT, INLINE, BLOCK, MIN, MAX }

    /** 字の大きさに対する比で決まる字の単位の目安（書体を引けないとき）。 */
    public enum FontMetric { EM, EX, CH, CAP, IC, LH }


    /** 単位 1 つ。 */
    public enum Unit {
        PX(Category.LENGTH, Basis.ABSOLUTE, 1),
        CM(Category.LENGTH, Basis.ABSOLUTE, 96.0 / 2.54),
        MM(Category.LENGTH, Basis.ABSOLUTE, 96.0 / 25.4),
        Q(Category.LENGTH, Basis.ABSOLUTE, 96.0 / 101.6),
        IN(Category.LENGTH, Basis.ABSOLUTE, 96),
        PT(Category.LENGTH, Basis.ABSOLUTE, 96.0 / 72.0),
        PC(Category.LENGTH, Basis.ABSOLUTE, 16),

        EM(FontMetric.EM, false), EX(FontMetric.EX, false), CH(FontMetric.CH, false), CAP(FontMetric.CAP, false),
        IC(FontMetric.IC, false), LH(FontMetric.LH, false),
        REM(FontMetric.EM, true), REX(FontMetric.EX, true), RCH(FontMetric.CH, true), RCAP(FontMetric.CAP, true),
        RIC(FontMetric.IC, true), RLH(FontMetric.LH, true),

        VW(Basis.VIEWPORT, Axis.WIDTH), VH(Basis.VIEWPORT, Axis.HEIGHT), VI(Basis.VIEWPORT, Axis.INLINE),
        VB(Basis.VIEWPORT, Axis.BLOCK), VMIN(Basis.VIEWPORT, Axis.MIN), VMAX(Basis.VIEWPORT, Axis.MAX),
        SVW(Basis.VIEWPORT, Axis.WIDTH), SVH(Basis.VIEWPORT, Axis.HEIGHT), SVI(Basis.VIEWPORT, Axis.INLINE),
        SVB(Basis.VIEWPORT, Axis.BLOCK), SVMIN(Basis.VIEWPORT, Axis.MIN), SVMAX(Basis.VIEWPORT, Axis.MAX),
        LVW(Basis.VIEWPORT, Axis.WIDTH), LVH(Basis.VIEWPORT, Axis.HEIGHT), LVI(Basis.VIEWPORT, Axis.INLINE),
        LVB(Basis.VIEWPORT, Axis.BLOCK), LVMIN(Basis.VIEWPORT, Axis.MIN), LVMAX(Basis.VIEWPORT, Axis.MAX),
        DVW(Basis.VIEWPORT, Axis.WIDTH), DVH(Basis.VIEWPORT, Axis.HEIGHT), DVI(Basis.VIEWPORT, Axis.INLINE),
        DVB(Basis.VIEWPORT, Axis.BLOCK), DVMIN(Basis.VIEWPORT, Axis.MIN), DVMAX(Basis.VIEWPORT, Axis.MAX),
        CQW(Basis.CONTAINER, Axis.WIDTH), CQH(Basis.CONTAINER, Axis.HEIGHT), CQI(Basis.CONTAINER, Axis.INLINE),
        CQB(Basis.CONTAINER, Axis.BLOCK), CQMIN(Basis.CONTAINER, Axis.MIN), CQMAX(Basis.CONTAINER, Axis.MAX),

        DEG(Category.ANGLE, Basis.ABSOLUTE, 1),
        GRAD(Category.ANGLE, Basis.ABSOLUTE, 0.9),
        RAD(Category.ANGLE, Basis.ABSOLUTE, 180.0 / Math.PI),
        TURN(Category.ANGLE, Basis.ABSOLUTE, 360),

        S(Category.TIME, Basis.ABSOLUTE, 1),
        MS(Category.TIME, Basis.ABSOLUTE, 0.001),

        HZ(Category.FREQUENCY, Basis.ABSOLUTE, 1),
        KHZ(Category.FREQUENCY, Basis.ABSOLUTE, 1000),

        DPPX(Category.RESOLUTION, Basis.ABSOLUTE, 1),
        X(Category.RESOLUTION, Basis.ABSOLUTE, 1),
        DPI(Category.RESOLUTION, Basis.ABSOLUTE, 1.0 / 96.0),
        DPCM(Category.RESOLUTION, Basis.ABSOLUTE, 2.54 / 96.0),

        FR(Category.FLEX, Basis.ABSOLUTE, 1);

        public final Category category;
        public final Basis basis;
        /** 正準の単位（px・deg・s・Hz・dppx・fr）への倍率。{@link Basis#ABSOLUTE} の単位だけ。 */
        public final double factor;
        public final Axis axis;
        /** 字の単位の目安（{@link Basis#FONT}・{@link Basis#ROOT_FONT} だけ）。 */
        public final FontMetric metric;
        /** CSS に書く名前（小文字）。 */
        public final String text;

        Unit(Category category, Basis basis, double factor) {
            this(category, basis, factor, Axis.NONE, null);
        }

        Unit(FontMetric metric, boolean root) {
            this(Category.LENGTH, root ? Basis.ROOT_FONT : Basis.FONT, Double.NaN, Axis.NONE, metric);
        }

        Unit(Basis basis, Axis axis) {
            this(Category.LENGTH, basis, Double.NaN, axis, null);
        }

        Unit(Category category, Basis basis, double factor, Axis axis, FontMetric metric) {
            this.category = category;
            this.basis = basis;
            this.factor = factor;
            this.axis = axis;
            this.metric = metric;
            this.text = name().toLowerCase(Locale.ROOT);
        }

        /** 正準の単位への倍率が決まっている（算出の前に正準の単位へ直せる）か。 */
        public boolean isAbsolute() {
            return basis == Basis.ABSOLUTE;
        }

        /** 正準の単位での値（{@link #isAbsolute} でなければ NaN）。 */
        public double toCanonical(double n) {
            return n * factor;
        }
    }

    private static final Map<String, Unit> BY_NAME = new HashMap<>();
    /** 全ての単位（{@link #of(String, int, int)} が写しを作らずに辿る）。 */
    private static final Unit[] ALL = Unit.values();

    static {
        for (Unit u : ALL) BY_NAME.put(u.text, u);
    }

    /** 字句 {@code text} の {@code from}〜{@code to}（含まない）を単位の名前（大文字小文字を問わない）として引く。部分の文字列を作らない。 */
    public static Unit of(String text, int from, int to) {
        int n = to - from;
        for (Unit u : ALL) {
            if (u.text.length() == n && text.regionMatches(true, from, u.text, 0, n)) return u;
        }
        return null;
    }

    /**
     * 寸法の字句 {@code text}（{@code 12.5px}・{@code -3e2ms} など。前後の空白は除いてあること）の単位の始まり: 数の後ろの単位の名前の
     * 先頭の位置。単位を持たない（数だけ・{@code %}）なら長さ。部分の文字列を作らない（BX-330 ④。読み手が {@code endsWith("px")} の写しの
     * 表を持たないように、数と単位の境はこの 1 か所で決める）。
     */
    public static int unitStart(String text) {
        int i = text.length();
        while (i > 0) {
            char c = text.charAt(i - 1);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z')) break;
            i--;
        }
        return i; // 指数の e（1e3）は後ろに数字が続くので、末尾の英字の並びに入らない
    }

    /**
     * 割合の字句 {@code text}（{@code 50%}・{@code -12.5%}。前後の空白を除いた）の {@code %} の前の数（{@code 50%} は 50）。割合でない・数が
     * 読めない・有限でなければ NaN。
     */
    public static double percent(String text) {
        int n = text.length();
        if (n < 2 || text.charAt(n - 1) != '%') return Double.NaN;
        char last = text.charAt(n - 2);
        if (!(last >= '0' && last <= '9' || last == '.')) return Double.NaN; // 1d%・Infinity% のような Java だけの字句は読まない
        try {
            double v = Double.parseDouble(text.substring(0, n - 1));
            return Double.isFinite(v) ? v : Double.NaN;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** 割合の字句か（前後の空白を除いた末尾が {@code %}。数が読めるかは見ない）。 */
    public static boolean isPercentage(String text) {
        int n = text.length();
        while (n > 0 && text.charAt(n - 1) <= ' ') n--;
        return n > 0 && text.charAt(n - 1) == '%';
    }

    /**
     * 数か割合の字句 {@code text}（{@code 0.4}・{@code 40%}。前後の空白は問わない）の数。割合は 100 分の 1（{@code opacity}・{@code scale}・
     * グラデーションの {@code offset} ほか）。読めない・有限でなければ NaN。
     */
    public static double ratio(String text) {
        String t = text.trim();
        int n = t.length();
        if (n == 0) return Double.NaN;
        char last = t.charAt(n - 1);
        if (last == '%') return percent(t) / 100;
        if (!(last >= '0' && last <= '9' || last == '.') || t.indexOf('x') >= 0 || t.indexOf('X') >= 0) return Double.NaN; // Java だけの数の字句（1d・0x1p3）
        try {
            double v = Double.parseDouble(t);
            return Double.isFinite(v) ? v : Double.NaN;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** 単位の名前（大文字小文字を問わない）の単位。知らない単位は null。 */
    public static Unit of(String unit) {
        if (unit == null) return null;
        Unit u = BY_NAME.get(unit);
        if (u != null) return u;
        for (int i = 0, n = unit.length(); i < n; i++) {
            char c = unit.charAt(i);
            if (c >= 'A' && c <= 'Z' || c > 127) return BY_NAME.get(unit.toLowerCase(Locale.ROOT));
        }
        return null;
    }

    /** 単位の基本型（知らない単位は null）。 */
    public static Category categoryOf(String unit) {
        Unit u = of(unit);
        return u == null ? null : u.category;
    }

    /** 長さの単位か（{@code px}・{@code em}・{@code vw}・{@code cqw}・{@code mm} など）。 */
    public static boolean isLength(String unit) {
        Unit u = of(unit);
        return u != null && u.category == Category.LENGTH;
    }

    /** 基本型の正準の単位（{@link Unit#toCanonical} の答えの単位。px・deg・s・Hz・dppx・fr）。 */
    public static Unit canonical(Category category) {
        return switch (category) {
            case LENGTH -> Unit.PX;
            case ANGLE -> Unit.DEG;
            case TIME -> Unit.S;
            case FREQUENCY -> Unit.HZ;
            case RESOLUTION -> Unit.DPPX;
            case FLEX -> Unit.FR;
        };
    }

    /** 角度の値を度にする。角度の単位でなければ null。 */
    public static Double degrees(double n, String unit) {
        Unit u = of(unit);
        return u != null && u.category == Category.ANGLE ? n * u.factor : null;
    }

    /** 角度の値をラジアンにする。角度の単位でなければ NaN。 */
    public static double radians(double n, String unit) {
        Double d = degrees(n, unit);
        return d == null ? Double.NaN : Math.toRadians(d);
    }

    /** 時間の値を秒にする。時間の単位でなければ NaN。 */
    public static double seconds(double n, String unit) {
        Unit u = of(unit);
        return u != null && u.category == Category.TIME ? n * u.factor : Double.NaN;
    }

    /** 解像度の値を dppx にする。解像度の単位でなければ NaN。 */
    public static double dppx(double n, String unit) {
        Unit u = of(unit);
        return u != null && u.category == Category.RESOLUTION ? n * u.factor : Double.NaN;
    }


    /** 算出の値で px へ置き換える長さの単位か（px のほかの全ての長さの単位。BX-399A: ビューポートの単位も後の段へ渡さない）。 */
    public static boolean replacedAtComputedTime(Unit u) {
        return u != null && u.category == Category.LENGTH && u != Unit.PX;
    }

    /**
     * 行（{@link Axis#INLINE}）とブロック（{@link Axis#BLOCK}）の軸を、書字方向 {@code vertical}（縦書きなら真）で幅・高さへ写す
     * （CSS Values 4 §6.1.2: {@code vi}・{@code vb} は要素の書字方向。CSS Contain 3 §7: {@code cqi}・{@code cqb} はコンテナの行と
     * ブロックの寸法）。ほかの軸はそのまま。
     */
    public static Axis physical(Axis axis, boolean vertical) {
        return switch (axis) {
            case INLINE -> vertical ? Axis.HEIGHT : Axis.WIDTH;
            case BLOCK -> vertical ? Axis.WIDTH : Axis.HEIGHT;
            default -> axis;
        };
    }
}
