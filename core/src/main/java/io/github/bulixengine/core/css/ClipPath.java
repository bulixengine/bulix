package io.github.bulixengine.core.css;

import io.github.bulixengine.core.css.CssSyntax.ComponentValue;
import io.github.bulixengine.core.css.CssSyntax.Token;
import io.github.bulixengine.core.css.CssSyntax.Type;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code clip-path} の算出値（CSS Masking 1・Shapes 1）を 1 回だけ読んだ値（M9-3A）: 基本図形の種類・基準の箱・塗りの規則と、長さを式と基準の
 * まま持つ引数。描画が基準の箱の寸法で {@link #inset}・{@link #circle}・{@link #ellipse}・{@link #polygon} を解き、{@code ClipShape} にする。
 *
 * <p>対応: {@code inset()}・{@code rect()}・{@code xywh()}（{@code round} の楕円の半径を含む。どれも {@link Shape#INSET}）・{@code circle()}・{@code ellipse()}・{@code polygon()}・{@code path()}・
 * {@code shape()}（CSS Shapes 2。{@link ShapeCommands}。M9-3B ②）。
 * 基準の箱は {@code border-box}（既定）・{@code margin-box}・{@code padding-box}・{@code content-box}・SVG の {@code fill-box}・{@code stroke-box}・
 * {@code view-box}。箱だけの値は、その箱の辺（{@code border-radius} の角を含む）で切る（{@link Shape#BOX}。M9-3B の 5）。
 * 文書の中の {@code <clipPath>} を指す {@code url(#id)} は {@link #reference} に id を持ち、箱の組み立てが参照先を写す（M9-3B ②。
 * {@code SvgReference}）。文書の外の {@code url()} は切らない（{@link #shape} が null）が、
 * {@code none} ではない（重ねの文脈を作る）。古い {@code clip: rect()} も同じ型で読む（{@link #parseClip}）。長さでない引数（{@code banana}・単位の無い 0 以外の数）は図形全体を無効にする。以前は算出値を文字列のまま持ち、
 * 描画が層を組むたびに読み直していた。</p>
 */
public final class ClipPath {

    public enum Shape { BOX, INSET, CIRCLE, ELLIPSE, POLYGON, PATH, SHAPE }

    /**
     * {@link Shape#INSET} の 4 つの長さ（上・右・下・左の順の枠）の読み方: {@code OFFSETS} は基準の箱の各辺から内側へ（{@code inset()}）、
     * {@code EDGES} は基準の箱の左上から各辺まで（{@code rect()}・{@code clip}）、{@code SIZED} は左上のずれ（上・左）と大きさ（高さは下、幅は右の欄。
     * {@code xywh()}）。
     */
    private enum Frame { OFFSETS, EDGES, SIZED }

    /**
     * 参照の箱。{@code fill-box}・{@code stroke-box}・{@code view-box} は SVG の要素の箱（CSS Masking 1 §5.1）: CSS の箱を持つ要素では
     * {@code fill-box} は {@code content-box}、ほかは {@code border-box} として使う（{@code ClipShape}）。SVG の要素の対応は {@code SvgEffects}。
     */
    public enum Box { BORDER, MARGIN, PADDING, CONTENT, FILL, STROKE, VIEW }

    private static final LengthResolver.CompiledLength START = new LengthResolver.CompiledLength(LengthResolver.Unit.PIXELS, 0f, "0");
    private static final LengthResolver.CompiledLength END = new LengthResolver.CompiledLength(LengthResolver.Unit.PERCENT, 100f, "100%");
    private static final LengthResolver.CompiledLength HALF = new LengthResolver.CompiledLength(LengthResolver.Unit.PERCENT, 50f, "50%");
    /** 円・楕円の半径の語（長さは {@link #lengths} の側）。 */
    private static final int LENGTH = 0, CLOSEST = 1, FARTHEST = 2;

    private final String text;
    private final boolean none;
    private final Shape shape;
    private final Box box;
    private final boolean evenOdd;
    /**
     * 図形の長さ。INSET: 上・右・下・左。CIRCLE: 半径・中心の x・y。ELLIPSE: 横と縦の半径・中心の x・y。POLYGON: 点の x・y の並び。
     * 中心は {@link #fromEnd} の印の軸を右・下の辺から測る。
     */
    private final LengthResolver.CompiledLength[] lengths;
    /** 半径の語（{@link #CLOSEST}・{@link #FARTHEST}。長さなら 0）。CIRCLE は 1 つ、ELLIPSE は横・縦。 */
    private final int[] extents;
    /** 中心の x・y を右・下の辺から測るか（{@code right 10px}）。 */
    private final boolean[] fromEnd;
    private final LengthResolver.Radii round;
    /** {@code path()} の辺の列（基準の箱の左上が原点。{@link PathEdges#ofPathData} が 1 度だけ平らにした値。読めなければ null。共有するので書き換えない）。 */
    private final float[] pathEdges;
    /** {@code url(#id)} の id（文書の中の参照。{@code #} を除く）。参照でなければ null。 */
    private final String reference;
    /** {@code shape()} の命令の列（他の図形は null）。 */
    private final ShapeCommands commands;
    /** INSET の長さの読み方（他の図形は {@code OFFSETS}）。 */
    private final Frame frame;

    private ClipPath(String text, boolean none, Shape shape, Box box, boolean evenOdd, LengthResolver.CompiledLength[] lengths,
                     int[] extents, boolean[] fromEnd, LengthResolver.Radii round, float[] pathEdges) {
        this(text, none, shape, box, evenOdd, lengths, extents, fromEnd, round, pathEdges, null);
    }

    private ClipPath(String text, boolean none, Shape shape, Box box, boolean evenOdd, LengthResolver.CompiledLength[] lengths,
                     int[] extents, boolean[] fromEnd, LengthResolver.Radii round, float[] pathEdges, String reference) {
        this(text, none, shape, box, evenOdd, lengths, extents, fromEnd, round, pathEdges, reference, null, Frame.OFFSETS);
    }

    private ClipPath(String text, boolean none, Shape shape, Box box, boolean evenOdd, LengthResolver.CompiledLength[] lengths,
                     int[] extents, boolean[] fromEnd, LengthResolver.Radii round, float[] pathEdges, String reference,
                     ShapeCommands commands, Frame frame) {
        this.commands = commands;
        this.frame = frame;
        this.reference = reference;
        this.text = text;
        this.none = none;
        this.shape = shape;
        this.box = box;
        this.evenOdd = evenOdd;
        this.lengths = lengths;
        this.extents = extents;
        this.fromEnd = fromEnd;
        this.round = round;
        this.pathEdges = pathEdges;
    }

    private static ClipPath noShape(String text, boolean none) {
        return new ClipPath(text, none, null, Box.BORDER, false, null, null, null, null, null);
    }

    /** 字句がちょうど {@code none} の値（初期値。要素ごとに解いて作らない）。 */
    private static final ClipPath NONE = noShape("none", true), AUTO = noShape("auto", true);

    /** 値を読む。null は null。 */
    public static ClipPath parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    static ClipPath parse(String value, List<ComponentValue> values) {
        if (value == null) return null;
        if ("none".equals(value)) return NONE;
        String v = value.trim();
        if (v.isEmpty() || v.equalsIgnoreCase("none")) return noShape(value, true);
        CssSyntax.Function fn = null;
        Box box = null;
        List<ComponentValue> parts = CssSyntax.trim(CssSyntax.valuesOf(v, values));
        String url = parts.size() == 1 ? urlOf(parts.getFirst()) : null;
        if (url != null) { // url(#id)（文書の外の URL は切らない）
            String id = url.startsWith("#") && url.length() > 1 ? url.substring(1) : null;
            return new ClipPath(value, false, null, Box.BORDER, false, null, null, null, null, null, id);
        }
        for (ComponentValue cv : parts) {
            if (CssSyntax.isWhitespace(cv)) continue;
            if (cv instanceof CssSyntax.Function f) {
                if (fn != null) return noShape(value, false);
                fn = f;
                continue;
            }
            Token t = CssSyntax.tokenOf(cv);
            if (t == null || t.type() != Type.IDENT) return noShape(value, false);
            switch (t.value().toLowerCase(Locale.ROOT)) {
                case "padding-box" -> box = Box.PADDING;
                case "content-box" -> box = Box.CONTENT;
                case "border-box" -> box = Box.BORDER;
                case "margin-box" -> box = Box.MARGIN;
                case "fill-box" -> box = Box.FILL;
                case "stroke-box" -> box = Box.STROKE;
                case "view-box" -> box = Box.VIEW;
                default -> {
                    return noShape(value, false);
                }
            }
        }
        if (fn == null) return new ClipPath(value, false, Shape.BOX, box, false, null, null, null, null, null);
        ClipPath shape = function(value, box != null ? box : Box.BORDER, fn);
        return shape != null ? shape : noShape(value, false);
    }

    /** {@code clip}（CSS Masking 1 付録 A）を読む: {@code rect(上, 右, 下, 左)}（枠の箱の左上から。区切りはカンマか空白）。{@code auto} は切らない。 */
    public static ClipPath parseClip(String value) {
        return parseClip(value, null);
    }

    /** {@link #parseClip(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    static ClipPath parseClip(String value, List<ComponentValue> values) {
        if (value == null) return null;
        if ("auto".equals(value)) return AUTO;
        List<ComponentValue> v = CssSyntax.trim(CssSyntax.valuesOf(value, values));
        ClipPath rect = null;
        if (v.size() == 1 && v.getFirst() instanceof CssSyntax.Function f && f.name().equalsIgnoreCase("rect")) {
            List<ComponentValue> edges = new ArrayList<>(4);
            for (ComponentValue a : f.args()) {
                Token t = CssSyntax.tokenOf(a);
                if (!CssSyntax.isWhitespace(a) && (t == null || t.type() != Type.COMMA)) edges.add(a);
            }
            rect = framed(value, Box.BORDER, edges, Frame.EDGES);
        }
        return rect != null ? rect : noShape(value, true);
    }

    /** {@code none}（か空）か。図形の無い値・読めない値は {@code none} ではない。 */
    public boolean isNone() {
        return none;
    }

    /** 値が null か {@code none} か。 */
    public static boolean isNone(ClipPath c) {
        return c == null || c.none;
    }

    /** 切る図形の種類。切らない値（読めない・{@code url()}）は null。 */
    public Shape shape() {
        return shape;
    }

    /** {@code url(a)}・{@code url("a")}・{@code src("a")} の URL。URL でなければ null。 */
    private static String urlOf(ComponentValue v) {
        if (v instanceof CssSyntax.Function f) {
            if (!f.name().equalsIgnoreCase("url") && !f.name().equalsIgnoreCase("src")) return null;
            for (ComponentValue a : f.args()) {
                Token t = CssSyntax.tokenOf(a);
                if (t != null && t.type() == Type.STRING) return t.value();
            }
            return null;
        }
        Token t = CssSyntax.tokenOf(v);
        return t != null && t.type() == Type.URL ? t.value() : null;
    }

    /** {@code url(#id)} の id（文書の中の {@code <clipPath>} の参照）。参照でなければ null。 */
    public String reference() {
        return reference;
    }

    /** 図形の座標の基準の箱。 */
    public Box box() {
        return box;
    }

    /** 塗りの規則が {@code evenodd} か（{@code polygon()}・{@code path()}）。 */
    public boolean evenOdd() {
        return evenOdd;
    }

    /** {@code path()} の辺の列（基準の箱の左上が原点。読めないパスデータは null。共有の配列なので書き換えない）。 */
    public float[] pathEdges() {
        return pathEdges;
    }

    /**
     * 基準の箱 {@code (x, y, w, h)} の {@code shape()} の辺の列（{@code [ax, ay, bx, by, ...]}。箱の座標）。{@code shape()} でなければ null。
     */
    public float[] shapeEdges(float x, float y, float w, float h, float rootW, float rootH, float fontSize, float rootFontSize) {
        if (commands == null) return null;
        float[] e = commands.edges(w, h, rootW, rootH, fontSize, rootFontSize);
        for (int i = 0; i < e.length; i += 2) {
            e[i] += x;
            e[i + 1] += y;
        }
        return e;
    }

    /**
     * 基準の箱 {@code (x, y, w, h)} の {@code inset()}・{@code rect()}・{@code xywh()}: {@code {x0, y0, x1, y1, rx0..rx3, ry0..ry3}}
     * （{@code ClipShape} の INSET の並び）。{@code inset()} の上下・左右が交差したら中央で潰し、{@code rect()} の右・下の辺は左・上の辺より手前に来ない。
     */
    public float[] inset(float x, float y, float w, float h, float rootW, float rootH, float fontSize, float rootFontSize) {
        float t = px(lengths[0], h, rootW, rootH, fontSize, rootFontSize), r = px(lengths[1], w, rootW, rootH, fontSize, rootFontSize);
        float b = px(lengths[2], h, rootW, rootH, fontSize, rootFontSize), l = px(lengths[3], w, rootW, rootH, fontSize, rootFontSize);
        float x0 = x + l, y0 = y + t;
        float x1 = switch (frame) {
            case OFFSETS -> x + w - r;
            case EDGES -> x + Math.max(l, r);
            case SIZED -> x0 + Math.max(0f, r);
        };
        float y1 = switch (frame) {
            case OFFSETS -> y + h - b;
            case EDGES -> y + Math.max(t, b);
            case SIZED -> y0 + Math.max(0f, b);
        };
        if (x1 < x0) x0 = x1 = (x0 + x1) / 2f;
        if (y1 < y0) y0 = y1 = (y0 + y1) / 2f;
        float[] d = new float[12];
        d[0] = x0;
        d[1] = y0;
        d[2] = x1;
        d[3] = y1;
        // 半径の % は図形の辺ではなく基準の箱の辺に対して解き、図形の辺に収める（CSS Shapes 1 §3.1。M9-3B の 5）
        if (round != null) System.arraycopy(round.resolve(x1 - x0, y1 - y0, w, h, rootW, rootH, fontSize, rootFontSize), 0, d, 4, 8);
        return d;
    }

    /** {@code circle()}: {@code {cx, cy, r}}。負の半径は null（切らない）。半径の {@code %} は箱の対角の √((w²+h²)/2) に対して。 */
    public float[] circle(float x, float y, float w, float h, float rootW, float rootH, float fontSize, float rootFontSize) {
        float cx = axis(1, 0, w, rootW, rootH, fontSize, rootFontSize), cy = axis(2, 1, h, rootW, rootH, fontSize, rootFontSize);
        float r = switch (extents[0]) {
            case CLOSEST -> Math.min(Math.min(cx, w - cx), Math.min(cy, h - cy));
            case FARTHEST -> Math.max(Math.max(cx, w - cx), Math.max(cy, h - cy));
            default -> px(lengths[0], (float) Math.sqrt((w * w + h * h) / 2.0), rootW, rootH, fontSize, rootFontSize);
        };
        if (r < 0) return null;
        return new float[]{x + cx, y + cy, Math.max(0f, r)};
    }

    /** {@code ellipse()}: {@code {cx, cy, rx, ry}}。負の半径は null。 */
    public float[] ellipse(float x, float y, float w, float h, float rootW, float rootH, float fontSize, float rootFontSize) {
        float cx = axis(2, 0, w, rootW, rootH, fontSize, rootFontSize), cy = axis(3, 1, h, rootW, rootH, fontSize, rootFontSize);
        float rx = radius(0, cx, w, rootW, rootH, fontSize, rootFontSize), ry = radius(1, cy, h, rootW, rootH, fontSize, rootFontSize);
        if (rx < 0 || ry < 0) return null;
        return new float[]{x + cx, y + cy, Math.max(0f, rx), Math.max(0f, ry)};
    }

    /** {@code polygon()} の点 {@code {x0, y0, x1, y1, ...}}（箱の座標）。 */
    public float[] polygon(float x, float y, float w, float h, float rootW, float rootH, float fontSize, float rootFontSize) {
        float[] out = new float[lengths.length];
        for (int i = 0; i + 1 < lengths.length; i += 2) {
            out[i] = x + px(lengths[i], w, rootW, rootH, fontSize, rootFontSize);
            out[i + 1] = y + px(lengths[i + 1], h, rootW, rootH, fontSize, rootFontSize);
        }
        return out;
    }

    private float radius(int i, float center, float extent, float rootW, float rootH, float fontSize, float rootFontSize) {
        return switch (extents[i]) {
            case CLOSEST -> Math.min(center, extent - center);
            case FARTHEST -> Math.max(center, extent - center);
            default -> px(lengths[i], extent, rootW, rootH, fontSize, rootFontSize);
        };
    }

    /** 中心の軸 {@code a}（0 = 横・1 = 縦）の位置（基準の箱の左上から）。 */
    private float axis(int at, int a, float extent, float rootW, float rootH, float fontSize, float rootFontSize) {
        float off = px(lengths[at], extent, rootW, rootH, fontSize, rootFontSize);
        return fromEnd[a] ? extent - off : off;
    }

    private static float px(LengthResolver.CompiledLength c, float base, float rootW, float rootH, float fontSize, float rootFontSize) {
        return c.paintPx(base, rootW, rootH, fontSize, rootFontSize);
    }

    /** 算出値の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof ClipPath c && text.equals(c.text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    @Override
    public String toString() {
        return text;
    }

    // ---- 解析 ----

    private static ClipPath function(String text, Box box, CssSyntax.Function fn) {
        List<ComponentValue> args = new ArrayList<>();
        for (ComponentValue a : fn.args()) if (!CssSyntax.isWhitespace(a)) args.add(a);
        return switch (fn.name().toLowerCase(Locale.ROOT)) {
            case "inset" -> inset(text, box, args);
            case "rect" -> framed(text, box, args, Frame.EDGES);
            case "xywh" -> framed(text, box, args, Frame.SIZED);
            case "circle" -> circle(text, box, args);
            case "ellipse" -> ellipse(text, box, args);
            case "polygon" -> polygon(text, box, fn.args());
            case "path" -> path(text, box, fn.args());
            case "shape" -> shape(text, box, fn.args());
            default -> null;
        };
    }

    /** {@code inset(<top> [<right> [<bottom> [<left>]]] [round <border-radius>])}。 */
    private static ClipPath inset(String text, Box box, List<ComponentValue> args) {
        int round = indexOf(args, "round");
        List<ComponentValue> offsets = round < 0 ? args : args.subList(0, round);
        if (offsets.isEmpty() || offsets.size() > 4) return null;
        int[] pick = switch (offsets.size()) {
            case 1 -> new int[]{0, 0, 0, 0};
            case 2 -> new int[]{0, 1, 0, 1};
            case 3 -> new int[]{0, 1, 2, 1};
            default -> new int[]{0, 1, 2, 3};
        };
        LengthResolver.CompiledLength[] o = new LengthResolver.CompiledLength[4];
        for (int i = 0; i < 4; i++) {
            o[i] = length(offsets.get(pick[i]));
            if (o[i] == null) return null;
        }
        LengthResolver.Radii radii = round < 0 ? null : new LengthResolver.Radii(args.subList(round + 1, args.size()));
        return new ClipPath(text, false, Shape.INSET, box, false, o, null, null, radii, null);
    }

    /**
     * {@code rect(<上> <右> <下> <左> [round …])}（{@code EDGES}。{@code auto} は基準の箱のその辺）と {@code xywh(<x> <y> <幅> <高さ> [round …])}
     * （{@code SIZED}）。読めなければ null。
     */
    private static ClipPath framed(String text, Box box, List<ComponentValue> args, Frame frame) {
        int round = indexOf(args, "round");
        List<ComponentValue> v = round < 0 ? args : args.subList(0, round);
        if (v.size() != 4) return null;
        LengthResolver.CompiledLength[] o = new LengthResolver.CompiledLength[4];
        for (int i = 0; i < 4; i++) {
            int at = frame == Frame.EDGES ? i : i == 0 ? 3 : i == 1 ? 0 : i == 2 ? 1 : 2; // x・y・幅・高さ → 左・上・右・下の欄
            o[at] = frame == Frame.EDGES && isIdent(v.get(i), "auto") ? (i == 1 || i == 2 ? END : START) : length(v.get(i));
            if (o[at] == null) return null;
        }
        LengthResolver.Radii radii = round < 0 ? null : new LengthResolver.Radii(args.subList(round + 1, args.size()));
        return new ClipPath(text, false, Shape.INSET, box, false, o, null, null, radii, null, null, null, frame);
    }

    /** {@code circle([<radius>] [at <position>])}。 */
    private static ClipPath circle(String text, Box box, List<ComponentValue> args) {
        int at = indexOf(args, "at");
        List<ComponentValue> head = at < 0 ? args : args.subList(0, at);
        if (head.size() > 1) return null;
        LengthResolver.CompiledLength[] l = new LengthResolver.CompiledLength[3];
        boolean[] end = new boolean[2];
        if (!position(at < 0 ? List.of() : args.subList(at + 1, args.size()), l, 1, end)) return null;
        int[] ext = new int[1];
        if (head.isEmpty()) {
            ext[0] = CLOSEST;
        } else if (!radius(head.get(0), l, ext, 0)) {
            return null;
        }
        return new ClipPath(text, false, Shape.CIRCLE, box, false, l, ext, end, null, null);
    }

    /** {@code ellipse([<rx> <ry>] [at <position>])}。 */
    private static ClipPath ellipse(String text, Box box, List<ComponentValue> args) {
        int at = indexOf(args, "at");
        List<ComponentValue> head = at < 0 ? args : args.subList(0, at);
        if (head.size() != 0 && head.size() != 2) return null;
        LengthResolver.CompiledLength[] l = new LengthResolver.CompiledLength[4];
        boolean[] end = new boolean[2];
        if (!position(at < 0 ? List.of() : args.subList(at + 1, args.size()), l, 2, end)) return null;
        int[] ext = {CLOSEST, CLOSEST};
        if (!head.isEmpty() && (!radius(head.get(0), l, ext, 0) || !radius(head.get(1), l, ext, 1))) return null;
        return new ClipPath(text, false, Shape.ELLIPSE, box, false, l, ext, end, null, null);
    }

    /** 半径 1 つ（{@code closest-side}・{@code farthest-side}・長さ）を {@code l[i]}・{@code ext[i]} へ。読めなければ偽。 */
    private static boolean radius(ComponentValue v, LengthResolver.CompiledLength[] l, int[] ext, int i) {
        if (isIdent(v, "closest-side")) ext[i] = CLOSEST;
        else if (isIdent(v, "farthest-side")) ext[i] = FARTHEST;
        else if ((l[i] = length(v)) == null) return false;
        else ext[i] = LENGTH; // 既定（省略時の closest-side）を上書きする
        return true;
    }

    /**
     * {@code <position>}（1〜4 値）を中心の x・y（{@code l[at]}・{@code l[at + 1]}）にする。省略は中央。値が 1 つなら横（縦は中央）、
     * 2 つなら横・縦（キーワードは順不同）、4 つは {@code <キーワード> <オフセット>} の対。読めなければ偽。
     */
    static boolean position(List<ComponentValue> tokens, LengthResolver.CompiledLength[] l, int at, boolean[] end) {
        l[at] = HALF;
        l[at + 1] = HALF;
        if (tokens.isEmpty()) return true;
        if (tokens.size() > 4) return false;
        if (tokens.size() == 4) {
            boolean[] set = new boolean[2];
            for (int i = 0; i < 4; i += 2) {
                Token k = CssSyntax.tokenOf(tokens.get(i));
                if (k == null || k.type() != Type.IDENT) return false;
                int a;
                switch (k.value().toLowerCase(Locale.ROOT)) {
                    case "left" -> a = 0;
                    case "right" -> { a = 0; end[0] = true; }
                    case "top" -> a = 1;
                    case "bottom" -> { a = 1; end[1] = true; }
                    default -> {
                        return false;
                    }
                }
                if ((l[at + a] = length(tokens.get(i + 1))) == null) return false;
                set[a] = true;
            }
            return set[0] && set[1];
        }
        boolean[] set = new boolean[2];
        List<ComponentValue> unplaced = new ArrayList<>();
        for (ComponentValue t : tokens) {
            Token tok = CssSyntax.tokenOf(t);
            if (tok != null && tok.type() == Type.IDENT) {
                switch (tok.value().toLowerCase(Locale.ROOT)) {
                    case "left" -> place(l, at, end, set, 0, false);
                    case "right" -> place(l, at, end, set, 0, true);
                    case "top" -> place(l, at, end, set, 1, false);
                    case "bottom" -> place(l, at, end, set, 1, true);
                    case "center" -> unplaced.add(t);
                    default -> {
                        return false;
                    }
                }
            } else {
                unplaced.add(t);
            }
        }
        // 長さと center は、まだ決まっていない軸へ順に入れる（1 つなら横）
        for (ComponentValue t : unplaced) {
            int a = !set[0] ? 0 : !set[1] ? 1 : -1;
            if (a < 0) return false;
            if (isIdent(t, "center")) l[at + a] = HALF;
            else if ((l[at + a] = length(t)) == null) return false;
            set[a] = true;
        }
        return true;
    }

    /** キーワードの辺（左・上は 0、右・下は辺から 0）。 */
    private static void place(LengthResolver.CompiledLength[] l, int at, boolean[] end, boolean[] set, int a, boolean fromEnd) {
        l[at + a] = START;
        end[a] = fromEnd;
        set[a] = true;
    }

    /** {@code polygon([nonzero | evenodd,] <x> <y>, ...)}。 */
    private static ClipPath polygon(String text, Box box, List<ComponentValue> raw) {
        List<List<ComponentValue>> parts = CssSyntax.split(raw, Type.COMMA);
        int from = fillRule(parts) ? 1 : 0;
        boolean evenOdd = from == 1 && isIdent(CssSyntax.trim(parts.get(0)).get(0), "evenodd");
        List<LengthResolver.CompiledLength> points = new ArrayList<>();
        for (int i = from; i < parts.size(); i++) {
            List<ComponentValue> pair = new ArrayList<>();
            for (ComponentValue v : parts.get(i)) if (!CssSyntax.isWhitespace(v)) pair.add(v);
            if (pair.size() != 2) return null;
            LengthResolver.CompiledLength px = length(pair.get(0)), py = length(pair.get(1));
            if (px == null || py == null) return null;
            points.add(px);
            points.add(py);
        }
        if (points.size() < 6) return null;
        return new ClipPath(text, false, Shape.POLYGON, box, evenOdd, points.toArray(LengthResolver.CompiledLength[]::new),
                null, null, null, null);
    }

    /** {@code path([nonzero | evenodd,] "<SVG path data>")}。パスの座標は基準の箱の左上が原点。 */
    private static ClipPath path(String text, Box box, List<ComponentValue> raw) {
        List<List<ComponentValue>> parts = CssSyntax.split(raw, Type.COMMA);
        if (parts.size() == 2 && !fillRule(parts) || parts.size() != 1 && parts.size() != 2) return null;
        int from = parts.size() - 1;
        boolean evenOdd = from == 1 && isIdent(CssSyntax.trim(parts.get(0)).get(0), "evenodd");
        List<ComponentValue> d = CssSyntax.trim(parts.get(from));
        if (d.size() != 1) return null;
        Token t = CssSyntax.tokenOf(d.get(0));
        if (t == null || t.type() != Type.STRING) return null;
        return new ClipPath(text, false, Shape.PATH, box, evenOdd, null, null, null, null, PathEdges.ofPathData(t.value()));
    }

    /** {@code shape([<fill-rule>]? from <position>, <shape-command>#)}（CSS Shapes 2 §3.2.1）。 */
    private static ClipPath shape(String text, Box box, List<ComponentValue> raw) {
        List<List<ComponentValue>> parts = CssSyntax.split(raw, Type.COMMA);
        if (parts.isEmpty()) return null;
        List<ComponentValue> head = new ArrayList<>();
        for (ComponentValue v : parts.get(0)) if (!CssSyntax.isWhitespace(v)) head.add(v);
        int rule = !head.isEmpty() && (isIdent(head.get(0), "nonzero") || isIdent(head.get(0), "evenodd")) ? 1 : 0;
        ShapeCommands commands = ShapeCommands.parse(parts, rule);
        if (commands == null) return null;
        return new ClipPath(text, false, Shape.SHAPE, box, rule == 1 && isIdent(head.get(0), "evenodd"), null, null, null, null, null,
                null, commands, Frame.OFFSETS);
    }

    /** 先頭の部分が塗りの規則（{@code nonzero}・{@code evenodd}）か。 */
    private static boolean fillRule(List<List<ComponentValue>> parts) {
        if (parts.isEmpty()) return false;
        List<ComponentValue> first = CssSyntax.trim(parts.get(0));
        return first.size() == 1 && (isIdent(first.get(0), "nonzero") || isIdent(first.get(0), "evenodd"));
    }

    private static int indexOf(List<ComponentValue> args, String word) {
        for (int i = 0; i < args.size(); i++) if (isIdent(args.get(i), word)) return i;
        return -1;
    }

    static boolean isIdent(ComponentValue v, String word) {
        Token t = CssSyntax.tokenOf(v);
        return t != null && t.type() == Type.IDENT && t.value().equalsIgnoreCase(word);
    }

    /** 長さ・割合・数式。長さでない値（{@code banana}・単位の無い 0 以外の数・長さでない単位）は null。 */
    static LengthResolver.CompiledLength length(ComponentValue v) {
        boolean ok;
        if (v instanceof CssSyntax.Function f) {
            ok = CssMath.isMathFunction(f.name());
        } else {
            Token t = CssSyntax.tokenOf(v);
            ok = t != null && switch (t.type()) {
                case PERCENTAGE -> true;
                case NUMBER -> t.number() == 0;
                case DIMENSION -> LengthResolver.isLengthUnit(t.unit());
                default -> false;
            };
        }
        return ok ? LengthResolver.compile(CssSyntax.serialize(v), List.of(v)) : null;
    }
}
