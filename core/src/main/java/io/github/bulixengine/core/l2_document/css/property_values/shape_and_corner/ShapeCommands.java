package io.github.bulixengine.core.l2_document.css.property_values.shape_and_corner;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Type;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver.CompiledLength;
import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;

import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.NumericValues;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * CSS Shapes 2 §3.2.1 の {@code shape()} の命令の列（{@code clip-path} の基本図形。BX-323B ②）。算出値を作るときに 1 度だけ字句から読み、長さは式と
 * 基準のまま持つ（% は基準の箱の幅・高さで決まる）。描画が基準の箱の寸法で {@link #edges} を解き、{@link PathEdges} と同じ辺の列にする。
 *
 * <p>対応する命令: {@code move}・{@code line}（{@code to <position>}・{@code by <coordinate-pair>}）、{@code hline}・{@code vline}（{@code to} は
 * 長さと {@code left}・{@code center}・{@code right}・{@code x-start}・{@code x-end}（縦は {@code top}…{@code y-end}）、{@code by} は長さ）、
 * {@code curve}（制御点 1 つで 2 次、2 つで 3 次）、{@code smooth}（{@code with} が無ければ 2 次、あれば 3 次で、1 つめの制御点は前の曲線の
 * 制御点を折り返す。SVG の T・S と同じ）、{@code arc}（{@code of} の半径 1〜2 つ・{@code cw}/{@code ccw}・{@code large}/{@code small}・
 * {@code rotate <angle>}）、{@code close}。制御点は {@code <position>}（{@code to} の命令。基準の箱の左上から）か、{@code from start}・
 * {@code end}・{@code origin} を付けた座標の組（無ければ {@code by} は {@code start}）。半径が 1 つの {@code %} は箱の √((w²+h²)/2) に対して。
 * 書字方向の {@code x-start}・{@code x-end} は横書きの左・右として読む。</p>
 *
 * <p>何が壊れていたか: 以前は {@code shape()} を読まず切らなかった（WPT の clip-path-shape-* は参照の {@code url(#clip)} も切らない偶然の
 * 一致で合い、参照を直して外れた）。</p>
 */
final class ShapeCommands {

    private enum Op { MOVE, LINE, HLINE, VLINE, CURVE, SMOOTH, ARC, CLOSE }

    /** 座標の基準: 基準の箱の左上（右・下の辺から測る軸は {@link Point#endX}）・命令の始点・命令の終点。 */
    private enum Anchor { ORIGIN, START, END }

    /** 1 つの点。片方の軸が null の点は、その軸を今の点のまま（{@code hline}・{@code vline}）。 */
    private record Point(CompiledLength x, CompiledLength y, boolean endX, boolean endY, Anchor anchor) {}

    private record Command(Op op, Point end, Point c1, Point c2, CompiledLength rx, CompiledLength ry, boolean cw, boolean large,
                           float rotate) {}

    private static final CompiledLength ZERO = new CompiledLength(LengthResolver.Unit.PIXELS, 0f, "0");
    private static final CompiledLength HALF = new CompiledLength(LengthResolver.Unit.PERCENT, 50f, "50%");
    private static final float TOLERANCE = 0.25f;

    private final Point from;
    private final List<Command> commands;

    private ShapeCommands(Point from, List<Command> commands) {
        this.from = from;
        this.commands = commands;
    }

    /**
     * {@code shape()} の引数をコンマで分けた部分 {@code parts}（最初は {@code [<fill-rule>]? from <position>}）を読む。先頭の塗りの規則は
     * 呼び手（{@link ClipPath}）が読む。読めなければ null（図形全体が無効）。
     */
    static ShapeCommands parse(List<List<ComponentValue>> parts, int fillRuleTokens) {
        if (parts.size() < 2) return null;
        List<ComponentValue> head = words(parts.get(0));
        if (head.size() < fillRuleTokens + 2 || !ClipPath.isIdent(head.get(fillRuleTokens), "from")) return null;
        Point start = position(head.subList(fillRuleTokens + 1, head.size()));
        if (start == null) return null;
        List<Command> out = new ArrayList<>(parts.size() - 1);
        for (int i = 1; i < parts.size(); i++) {
            Command c = command(words(parts.get(i)));
            if (c == null) return null;
            out.add(c);
        }
        return new ShapeCommands(start, List.copyOf(out));
    }

    /**
     * 基準の箱 {@code w × h}（左上が原点）で辺の列（{@code [ax, ay, bx, by, ...]}。輪は最後の点から最初の点へ閉じる）に解く。辺の無い図形は
     * 空の配列。
     */
    float[] edges(float w, float h) {
        Resolver r = new Resolver(w, h);
        List<List<float[]>> loops = new ArrayList<>();
        float[] p0 = r.point(from, 0, 0, 0, 0);
        float cx = p0[0], cy = p0[1], sx = cx, sy = cy;
        List<float[]> loop = null;
        // 前の曲線の折り返す制御点（3 次の 2 つめ・2 次の 1 つ）。前の命令が曲線でなければ NaN
        float qx = Float.NaN, qy = Float.NaN, kx = Float.NaN, ky = Float.NaN;
        for (Command c : commands) {
            float nqx = Float.NaN, nqy = Float.NaN, nkx = Float.NaN, nky = Float.NaN;
            if (c.op() == Op.CLOSE) {
                cx = sx;
                cy = sy;
                loop = null;
                qx = qy = kx = ky = Float.NaN;
                continue;
            }
            float[] e = r.point(c.end(), cx, cy, cx, cy);
            float ex = e[0], ey = e[1];
            if (c.op() == Op.MOVE) {
                cx = sx = ex;
                cy = sy = ey;
                loop = null;
                qx = qy = kx = ky = Float.NaN;
                continue;
            }
            if (loop == null) {
                loop = new ArrayList<>();
                loop.add(new float[]{cx, cy});
                loops.add(loop);
                sx = cx;
                sy = cy;
            }
            switch (c.op()) {
                case LINE, HLINE, VLINE -> loop.add(new float[]{ex, ey});
                case CURVE, SMOOTH -> {
                    float c1x, c1y, c2x, c2y;
                    boolean cubic;
                    if (c.op() == Op.CURVE) {
                        float[] a = r.point(c.c1(), cx, cy, ex, ey);
                        c1x = a[0];
                        c1y = a[1];
                        cubic = c.c2() != null;
                        float[] b = cubic ? r.point(c.c2(), cx, cy, ex, ey) : a;
                        c2x = b[0];
                        c2y = b[1];
                    } else {
                        cubic = c.c1() != null;
                        float rx = cubic ? kx : qx, ry = cubic ? ky : qy;
                        c1x = Float.isNaN(rx) ? cx : 2 * cx - rx;
                        c1y = Float.isNaN(ry) ? cy : 2 * cy - ry;
                        float[] b = cubic ? r.point(c.c1(), cx, cy, ex, ey) : new float[]{c1x, c1y};
                        c2x = b[0];
                        c2y = b[1];
                    }
                    if (cubic) {
                        PathEdges.cubicTo(loop, cx, cy, c1x, c1y, c2x, c2y, ex, ey, TOLERANCE);
                        nkx = c2x;
                        nky = c2y;
                    } else { // 2 次は 3 次に上げる
                        PathEdges.cubicTo(loop, cx, cy, cx + 2f / 3f * (c1x - cx), cy + 2f / 3f * (c1y - cy),
                                ex + 2f / 3f * (c1x - ex), ey + 2f / 3f * (c1y - ey), ex, ey, TOLERANCE);
                        nqx = c1x;
                        nqy = c1y;
                    }
                }
                case ARC -> {
                    float radiusX, radiusY;
                    if (c.ry() == null) {
                        float base = (float) Math.sqrt((w * w + h * h) / 2.0);
                        radiusX = radiusY = r.len(c.rx(), base);
                    } else {
                        radiusX = r.len(c.rx(), w);
                        radiusY = r.len(c.ry(), h);
                    }
                    PathEdges.arcTo(loop, cx, cy, radiusX, radiusY, c.rotate(), c.large(), c.cw(), ex, ey, TOLERANCE);
                }
                default -> throw new IllegalStateException(c.op().name());
            }
            qx = nqx;
            qy = nqy;
            kx = nkx;
            ky = nky;
            cx = ex;
            cy = ey;
        }
        loops.removeIf(l -> l.size() < 2);
        return PathEdges.edges(loops);
    }

    /** 長さを解く道具（基準の箱とビューポート・字の大きさ）。 */
    private record Resolver(float w, float h) {
        float len(CompiledLength c, float base) {
            return c.resolve(base);
        }

        /** 点 {@code p} を、今の点 {@code (cx, cy)}（{@code START}）と命令の終点 {@code (ex, ey)}（{@code END}）で解く。 */
        float[] point(Point p, float cx, float cy, float ex, float ey) {
            float ox = switch (p.anchor()) { case ORIGIN -> 0; case START -> cx; case END -> ex; };
            float oy = switch (p.anchor()) { case ORIGIN -> 0; case START -> cy; case END -> ey; };
            float x = p.x() == null ? cx : p.endX() ? w - len(p.x(), w) : ox + len(p.x(), w);
            float y = p.y() == null ? cy : p.endY() ? h - len(p.y(), h) : oy + len(p.y(), h);
            return new float[]{x, y};
        }
    }

    // ---- 解析 ----

    private static List<ComponentValue> words(List<ComponentValue> part) {
        List<ComponentValue> out = new ArrayList<>(part.size());
        for (ComponentValue v : part) if (!CssSyntax.isWhitespace(v)) out.add(v);
        return out;
    }

    private static String ident(ComponentValue v) {
        Token t = CssSyntax.tokenOf(v);
        return t != null && t.type() == Type.IDENT ? t.value().toLowerCase(Locale.ROOT) : null;
    }

    private static Command command(List<ComponentValue> w) {
        if (w.isEmpty()) return null;
        String name = ident(w.get(0));
        if (name == null) return null;
        if (name.equals("close")) return w.size() == 1 ? new Command(Op.CLOSE, null, null, null, null, null, false, false, 0) : null;
        if (w.size() < 3) return null;
        String mode = ident(w.get(1));
        boolean to = "to".equals(mode);
        if (!to && !"by".equals(mode)) return null;
        List<ComponentValue> rest = w.subList(2, w.size());
        return switch (name) {
            case "move", "line" -> {
                Point end = endPoint(rest, to);
                yield end == null ? null : new Command(name.equals("move") ? Op.MOVE : Op.LINE, end, null, null, null, null, false, false, 0);
            }
            case "hline", "vline" -> axisLine(rest, to, name.equals("hline"));
            case "curve", "smooth" -> curve(rest, to, name.equals("smooth"));
            case "arc" -> arc(rest, to);
            default -> null;
        };
    }

    /** {@code to <position>}（基準の箱から）か {@code by <coordinate-pair>}（今の点から）。 */
    private static Point endPoint(List<ComponentValue> w, boolean to) {
        return to ? position(w) : pair(w, Anchor.START);
    }

    private static Point position(List<ComponentValue> w) {
        CompiledLength[] l = new CompiledLength[2];
        boolean[] end = new boolean[2];
        if (w.isEmpty() || !ClipPath.position(w, l, 0, end)) return null;
        return new Point(l[0], l[1], end[0], end[1], Anchor.ORIGIN);
    }

    private static Point pair(List<ComponentValue> w, Anchor anchor) {
        if (w.size() != 2) return null;
        CompiledLength x = ClipPath.length(w.get(0)), y = ClipPath.length(w.get(1));
        return x == null || y == null ? null : new Point(x, y, false, false, anchor);
    }

    private static Command axisLine(List<ComponentValue> w, boolean to, boolean horizontal) {
        if (w.size() != 1) return null;
        CompiledLength v;
        boolean fromEnd = false;
        String k = ident(w.get(0));
        if (k != null) {
            if (!to) return null;
            switch (k) {
                case "left", "x-start", "top", "y-start" -> v = ZERO;
                case "center" -> v = HALF;
                case "right", "x-end", "bottom", "y-end" -> {
                    v = ZERO;
                    fromEnd = true;
                }
                default -> {
                    return null;
                }
            }
            boolean xWord = k.startsWith("x") || k.equals("left") || k.equals("right");
            if (!k.equals("center") && horizontal != xWord) return null;
        } else if ((v = ClipPath.length(w.get(0))) == null) {
            return null;
        }
        Anchor a = to ? Anchor.ORIGIN : Anchor.START;
        Point end = horizontal ? new Point(v, null, fromEnd, false, a) : new Point(null, v, false, fromEnd, a);
        return new Command(horizontal ? Op.HLINE : Op.VLINE, end, null, null, null, null, false, false, 0);
    }

    /** {@code curve <end> with <control> [/ <control>]?}・{@code smooth <end> [with <control>]?}。 */
    private static Command curve(List<ComponentValue> w, boolean to, boolean smooth) {
        int with = indexOf(w, "with");
        Point end = endPoint(with < 0 ? w : w.subList(0, with), to);
        if (end == null) return null;
        if (with < 0) return smooth ? new Command(Op.SMOOTH, end, null, null, null, null, false, false, 0) : null;
        List<ComponentValue> controls = w.subList(with + 1, w.size());
        int slash = -1;
        for (int i = 0; i < controls.size(); i++) {
            Token t = CssSyntax.tokenOf(controls.get(i));
            if (t != null && t.isDelim('/')) {
                if (slash >= 0) return null;
                slash = i;
            }
        }
        if (smooth && slash >= 0) return null;
        Point c1 = control(slash < 0 ? controls : controls.subList(0, slash), to);
        Point c2 = slash < 0 ? null : control(controls.subList(slash + 1, controls.size()), to);
        if (c1 == null || (slash >= 0 && c2 == null)) return null;
        return new Command(smooth ? Op.SMOOTH : Op.CURVE, end, c1, c2, null, null, false, false, 0);
    }

    /** 制御点: {@code <coordinate-pair> from start|end|origin}、無ければ {@code to} の命令は {@code <position>}、{@code by} は始点から。 */
    private static Point control(List<ComponentValue> w, boolean to) {
        int f = indexOf(w, "from");
        if (f >= 0) {
            if (f != w.size() - 2) return null;
            Anchor a = switch (String.valueOf(ident(w.get(f + 1)))) {
                case "start" -> Anchor.START;
                case "end" -> Anchor.END;
                case "origin" -> Anchor.ORIGIN;
                default -> null;
            };
            return a == null ? null : pair(w.subList(0, f), a);
        }
        return to ? position(w) : pair(w, Anchor.START);
    }

    /** {@code arc <end> of <r>{1,2} [cw | ccw] [large | small] [rotate <angle>]}（後ろの 3 つは順不同）。 */
    private static Command arc(List<ComponentValue> w, boolean to) {
        int of = indexOf(w, "of");
        if (of < 0) return null;
        Point end = endPoint(w.subList(0, of), to);
        if (end == null) return null;
        int i = of + 1;
        CompiledLength rx = i < w.size() ? ClipPath.length(w.get(i)) : null;
        if (rx == null) return null;
        i++;
        CompiledLength ry = i < w.size() ? ClipPath.length(w.get(i)) : null;
        if (ry != null) i++;
        boolean cw = false, large = false, sawSweep = false, sawSize = false, sawRotate = false;
        float rotate = 0;
        for (; i < w.size(); i++) {
            String k = ident(w.get(i));
            if (k == null) return null;
            switch (k) {
                case "cw", "ccw" -> {
                    if (sawSweep) return null;
                    sawSweep = true;
                    cw = k.equals("cw");
                }
                case "large", "small" -> {
                    if (sawSize) return null;
                    sawSize = true;
                    large = k.equals("large");
                }
                case "rotate" -> {
                    if (sawRotate || i + 1 >= w.size()) return null;
                    sawRotate = true;
                    Token t = CssSyntax.tokenOf(w.get(++i));
                    Double deg = t == null ? null : t.type() == Type.DIMENSION ? CssUnits.degrees(t.number(), t.unit())
                            : t.type() == Type.NUMBER && t.number() == 0 ? Double.valueOf(0) : null;
                    double math = t == null ? NumericValues.radians(w.get(i)) : Double.NaN;
                    if (!Double.isNaN(math)) deg = Math.toDegrees(math);
                    if (deg == null) return null;
                    rotate = deg.floatValue();
                }
                default -> {
                    return null;
                }
            }
        }
        return new Command(Op.ARC, end, null, null, rx, ry, cw, large, rotate);
    }

    private static int indexOf(List<ComponentValue> w, String word) {
        for (int i = 0; i < w.size(); i++) if (ClipPath.isIdent(w.get(i), word)) return i;
        return -1;
    }
}
