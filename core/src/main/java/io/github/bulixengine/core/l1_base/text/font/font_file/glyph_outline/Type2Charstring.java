package io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline;

import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FontData;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;

/**
 * Type 2 の字形の命令（CFF）を解いて輪郭にする。ヒントは数えて飛ばすだけで使わない。送り幅は {@code hmtx} を使うので読まない。
 * 下請けの入れ子は {@value #MAX_DEPTH} 段まで、命令の数は {@value #MAX_OPS} までで打ち切る（壊れた書体で回り続けない）。
 */
public final class Type2Charstring {

    static final int MAX_DEPTH = 10;
    static final int MAX_OPS = 200_000;
    private static final int MAX_STACK = 513;

    private final CffFont font;
    private final CffFont.Index localSubrs;
    private final GlyphOutline out = new GlyphOutline();
    private final double[] stack = new double[MAX_STACK];
    private final double[] scratch = new double[32];
    private int sp;
    private int stems;
    private boolean widthDone;
    private boolean open;
    private double x, y;
    private int ops;
    private boolean ended;
    private long seed = 0x2545F4914F6CDD1DL;

    private Type2Charstring(CffFont font, CffFont.Index localSubrs) {
        this.font = font;
        this.localSubrs = localSubrs;
    }

    /** {@code gid} の輪郭（設計単位）。 */
    public static GlyphOutline outline(CffFont font, int gid) {
        GlyphOutline o = outlineAt(font, gid, 0, 0, 0);
        double[] m = font.matrix;
        return m == null ? o : o.transformed(m[0], m[1], m[2], m[3], m[4], m[5]);
    }

    private static GlyphOutline outlineAt(CffFont font, int gid, double ox, double oy, int seacDepth) {
        FontData cs = font.charStrings.item(gid);
        Type2Charstring t = new Type2Charstring(font, font.localSubrs(gid));
        t.x = ox;
        t.y = oy;
        if (cs != null) t.run(cs, 0, seacDepth);
        t.closeContour();
        return t.out;
    }

    private static int bias(int count) {
        return count < 1240 ? 107 : count < 33900 ? 1131 : 32768;
    }

    private void run(FontData cs, int depth, int seacDepth) {
        if (depth > MAX_DEPTH) throw new MalformedFontException("subroutines too deep");
        int p = 0, n = cs.length();
        while (p < n && !ended) {
            if (++ops > MAX_OPS) throw new MalformedFontException("charstring too long");
            int b0 = cs.u8(p++);
            if (b0 >= 32 || b0 == 28) {
                double v;
                if (b0 == 28) {
                    v = cs.s16(p);
                    p += 2;
                } else if (b0 <= 246) {
                    v = b0 - 139;
                } else if (b0 <= 250) {
                    v = (b0 - 247) * 256 + cs.u8(p++) + 108;
                } else if (b0 <= 254) {
                    v = -(b0 - 251) * 256 - cs.u8(p++) - 108;
                } else {
                    v = cs.s32(p) / 65536.0;
                    p += 4;
                }
                push(v);
                continue;
            }
            switch (b0) {
                case 1, 3, 18, 23 -> { // hstem vstem hstemhm vstemhm
                    width(sp % 2 != 0);
                    stems += sp / 2;
                    sp = 0;
                }
                case 19, 20 -> { // hintmask cntrmask
                    width(sp % 2 != 0);
                    stems += sp / 2;
                    sp = 0;
                    p += (stems + 7) / 8;
                }
                case 21 -> { // rmoveto
                    width(sp > 2);
                    moveTo(arg(sp - 2), arg(sp - 1));
                    sp = 0;
                }
                case 22 -> { // hmoveto
                    width(sp > 1);
                    moveTo(arg(sp - 1), 0);
                    sp = 0;
                }
                case 4 -> { // vmoveto
                    width(sp > 1);
                    moveTo(0, arg(sp - 1));
                    sp = 0;
                }
                case 5 -> { // rlineto
                    for (int i = 0; i + 1 < sp; i += 2) lineTo(stack[i], stack[i + 1]);
                    sp = 0;
                }
                case 6, 7 -> { // hlineto vlineto
                    boolean horizontal = b0 == 6;
                    for (int i = 0; i < sp; i++) {
                        if (horizontal) lineTo(stack[i], 0);
                        else lineTo(0, stack[i]);
                        horizontal = !horizontal;
                    }
                    sp = 0;
                }
                case 8 -> { // rrcurveto
                    for (int i = 0; i + 5 < sp; i += 6) curve(stack[i], stack[i + 1], stack[i + 2], stack[i + 3], stack[i + 4], stack[i + 5]);
                    sp = 0;
                }
                case 24 -> { // rcurveline
                    int i = 0;
                    for (; i + 5 < sp - 2; i += 6) curve(stack[i], stack[i + 1], stack[i + 2], stack[i + 3], stack[i + 4], stack[i + 5]);
                    if (i + 1 < sp) lineTo(stack[i], stack[i + 1]);
                    sp = 0;
                }
                case 25 -> { // rlinecurve
                    int i = 0;
                    for (; i + 1 < sp - 6; i += 2) lineTo(stack[i], stack[i + 1]);
                    if (i + 5 < sp) curve(stack[i], stack[i + 1], stack[i + 2], stack[i + 3], stack[i + 4], stack[i + 5]);
                    sp = 0;
                }
                case 26 -> { // vvcurveto
                    int i = 0;
                    double dx1 = 0;
                    if (sp % 4 == 1) dx1 = stack[i++];
                    for (; i + 3 < sp; i += 4) {
                        curve(dx1, stack[i], stack[i + 1], stack[i + 2], 0, stack[i + 3]);
                        dx1 = 0;
                    }
                    sp = 0;
                }
                case 27 -> { // hhcurveto
                    int i = 0;
                    double dy1 = 0;
                    if (sp % 4 == 1) dy1 = stack[i++];
                    for (; i + 3 < sp; i += 4) {
                        curve(stack[i], dy1, stack[i + 1], stack[i + 2], stack[i + 3], 0);
                        dy1 = 0;
                    }
                    sp = 0;
                }
                case 30, 31 -> { // vhcurveto hvcurveto
                    boolean horizontal = b0 == 31;
                    int i = 0;
                    while (i + 3 < sp) {
                        boolean lastOne = sp - i == 5;
                        double extra = lastOne ? stack[i + 4] : 0;
                        if (horizontal) curve(stack[i], 0, stack[i + 1], stack[i + 2], extra, stack[i + 3]);
                        else curve(0, stack[i], stack[i + 1], stack[i + 2], stack[i + 3], extra);
                        i += lastOne ? 5 : 4;
                        horizontal = !horizontal;
                    }
                    sp = 0;
                }
                case 10, 29 -> { // callsubr callgsubr
                    if (sp < 1) throw new MalformedFontException("empty stack for call");
                    CffFont.Index subrs = b0 == 10 ? localSubrs : font.globalSubrs;
                    int idx = (int) stack[--sp] + bias(subrs.count());
                    FontData sub = subrs.item(idx);
                    if (sub == null) throw new MalformedFontException("bad subr " + idx);
                    run(sub, depth + 1, seacDepth);
                }
                case 11 -> { // return
                    return;
                }
                case 14 -> { // endchar
                    width(sp == 1 || sp == 5);
                    if (sp >= 4) seac(stack[sp - 4], stack[sp - 3], (int) stack[sp - 2], (int) stack[sp - 1], seacDepth);
                    closeContour();
                    ended = true;
                    sp = 0;
                }
                case 12 -> p = escape(cs, p);
                default -> sp = 0; // 予約の演算子: 引数を捨てる
            }
        }
    }

    private int escape(FontData cs, int p) {
        int op = cs.u8(p++);
        switch (op) {
            case 35 -> { // flex
                if (sp >= 12) {
                    curve(stack[0], stack[1], stack[2], stack[3], stack[4], stack[5]);
                    curve(stack[6], stack[7], stack[8], stack[9], stack[10], stack[11]);
                }
                sp = 0;
            }
            case 34 -> { // hflex
                if (sp >= 7) {
                    curve(stack[0], 0, stack[1], stack[2], stack[3], 0);
                    curve(stack[4], 0, stack[5], -stack[2], stack[6], 0);
                }
                sp = 0;
            }
            case 36 -> { // hflex1
                if (sp >= 9) {
                    curve(stack[0], stack[1], stack[2], stack[3], stack[4], 0);
                    curve(stack[5], 0, stack[6], stack[7], stack[8], -(stack[1] + stack[3] + stack[7]));
                }
                sp = 0;
            }
            case 37 -> { // flex1
                if (sp >= 11) {
                    double dx = 0, dy = 0;
                    for (int i = 0; i < 10; i += 2) {
                        dx += stack[i];
                        dy += stack[i + 1];
                    }
                    double lx, ly;
                    if (Math.abs(dx) > Math.abs(dy)) {
                        lx = stack[10];
                        ly = -dy;
                    } else {
                        lx = -dx;
                        ly = stack[10];
                    }
                    curve(stack[0], stack[1], stack[2], stack[3], stack[4], stack[5]);
                    curve(stack[6], stack[7], stack[8], stack[9], lx, ly);
                }
                sp = 0;
            }
            case 3 -> binary((a, b) -> (a != 0 && b != 0) ? 1 : 0); // and
            case 4 -> binary((a, b) -> (a != 0 || b != 0) ? 1 : 0); // or
            case 5 -> unary(a -> a == 0 ? 1 : 0); // not
            case 9 -> unary(Math::abs);
            case 10 -> binary(Double::sum);
            case 11 -> binary((a, b) -> a - b);
            case 12 -> binary((a, b) -> b == 0 ? 0 : a / b);
            case 14 -> unary(a -> -a);
            case 15 -> binary((a, b) -> a == b ? 1 : 0); // eq
            case 18 -> sp = Math.max(0, sp - 1); // drop
            case 20 -> { // put
                if (sp >= 2) {
                    int i = (int) stack[sp - 1];
                    if (i >= 0 && i < scratch.length) scratch[i] = stack[sp - 2];
                    sp -= 2;
                }
            }
            case 21 -> { // get
                if (sp >= 1) {
                    int i = (int) stack[sp - 1];
                    stack[sp - 1] = i >= 0 && i < scratch.length ? scratch[i] : 0;
                }
            }
            case 22 -> { // ifelse
                if (sp >= 4) {
                    double s1 = stack[sp - 4], s2 = stack[sp - 3], v1 = stack[sp - 2], v2 = stack[sp - 1];
                    sp -= 4;
                    push(v1 <= v2 ? s1 : s2);
                }
            }
            case 23 -> { // random（決まった種の擬似乱数。同じ字形は同じ形になる）
                seed ^= seed << 13;
                seed ^= seed >>> 7;
                seed ^= seed << 17;
                push(((seed >>> 11) & 0xFFFF) / 65536.0 + 1e-6);
            }
            case 24 -> binary((a, b) -> a * b);
            case 26 -> unary(a -> a < 0 ? 0 : Math.sqrt(a));
            case 27 -> { // dup
                if (sp >= 1) push(stack[sp - 1]);
            }
            case 28 -> { // exch
                if (sp >= 2) {
                    double t = stack[sp - 1];
                    stack[sp - 1] = stack[sp - 2];
                    stack[sp - 2] = t;
                }
            }
            case 29 -> { // index
                if (sp >= 1) {
                    int i = (int) stack[sp - 1];
                    if (i < 0) i = 0;
                    stack[sp - 1] = sp - 2 - i >= 0 ? stack[sp - 2 - i] : 0;
                }
            }
            case 30 -> { // roll
                if (sp >= 2) {
                    int j = (int) stack[--sp];
                    int count = (int) stack[--sp];
                    if (count > 0 && count <= sp) {
                        double[] tmp = new double[count];
                        int base = sp - count;
                        for (int i = 0; i < count; i++) tmp[Math.floorMod(i + j, count)] = stack[base + i];
                        System.arraycopy(tmp, 0, stack, base, count);
                    }
                }
            }
            default -> sp = 0;
        }
        return p;
    }

    private interface Op2 {
        double apply(double a, double b);
    }

    private interface Op1 {
        double apply(double a);
    }

    private void binary(Op2 f) {
        if (sp < 2) {
            sp = 0;
            return;
        }
        double b = stack[--sp], a = stack[--sp];
        push(f.apply(a, b));
    }

    private void unary(Op1 f) {
        if (sp < 1) return;
        stack[sp - 1] = f.apply(stack[sp - 1]);
    }

    private void push(double v) {
        if (sp >= MAX_STACK) throw new MalformedFontException("charstring stack overflow");
        stack[sp++] = v;
    }

    private double arg(int i) {
        return i >= 0 && i < sp ? stack[i] : 0;
    }

    /** 最初の幅の引数（{@code hasWidth} なら先頭の 1 つ）を捨てる。送り幅は {@code hmtx} を使う。 */
    private void width(boolean hasWidth) {
        if (widthDone) return;
        widthDone = true;
        if (hasWidth && sp > 0) {
            System.arraycopy(stack, 1, stack, 0, sp - 1);
            sp--;
        }
    }

    private void moveTo(double dx, double dy) {
        closeContour();
        x += dx;
        y += dy;
        out.addPoint((float) x, (float) y, GlyphOutline.ON);
        open = true;
    }

    private void lineTo(double dx, double dy) {
        ensureOpen();
        x += dx;
        y += dy;
        out.addPoint((float) x, (float) y, GlyphOutline.ON);
    }

    private void curve(double dx1, double dy1, double dx2, double dy2, double dx3, double dy3) {
        ensureOpen();
        double x1 = x + dx1, y1 = y + dy1;
        double x2 = x1 + dx2, y2 = y1 + dy2;
        x = x2 + dx3;
        y = y2 + dy3;
        out.addPoint((float) x1, (float) y1, GlyphOutline.CUBIC);
        out.addPoint((float) x2, (float) y2, GlyphOutline.CUBIC);
        out.addPoint((float) x, (float) y, GlyphOutline.ON);
    }

    private void ensureOpen() {
        if (!open) {
            out.addPoint((float) x, (float) y, GlyphOutline.ON);
            open = true;
        }
    }

    /** 輪郭を閉じる。最後の点が最初の点と同じ曲線の上の点なら除く（FreeType と同じ）。 */
    private void closeContour() {
        if (!open) return;
        open = false;
        int first = out.openContourStart();
        int last = out.points - 1;
        if (last > first && out.tags[last] == GlyphOutline.ON && out.x[last] == out.x[first] && out.y[last] == out.y[first]) {
            out.points--;
        }
        out.endContour();
    }

    /** {@code seac}: 標準符号化の字を 2 つ重ねる（アクセント付きの字）。 */
    private void seac(double adx, double ady, int base, int accent, int seacDepth) {
        if (seacDepth > 0) return;
        int bg = font.standardGlyph(base), ag = font.standardGlyph(accent);
        if (bg < 0 || ag < 0) return;
        closeContour();
        out.append(outlineAt(font, bg, 0, 0, seacDepth + 1));
        out.append(outlineAt(font, ag, adx, ady, seacDepth + 1));
    }
}
