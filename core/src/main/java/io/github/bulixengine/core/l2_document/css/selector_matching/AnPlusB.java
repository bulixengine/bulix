package io.github.bulixengine.core.l2_document.css.selector_matching;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Type;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code :nth-*()} の {@code An+B}（CSS Syntax 3 §6）をトークンから読み、正準の形（CSSOM の直列化）に書く。
 *
 * <p>何が壊れていたか: 以前は引数を文字列にして正規表現で照合していたので、トークンの境（{@code +n} の {@code +} と {@code n} の間に空白を
 * 置けない・符号の無い整数の前にだけ {@code +}/{@code -} を離して書ける）を見られず、{@code + n + 7}・{@code n- 1 2} を受け、
 * {@code -n\n- 1} を拒んでいた。</p>
 */
final class AnPlusB {

    private AnPlusB() {}

    /** 引数（{@code of S} より前）を {@code {a, b}} にする。文法に合わなければ null。 */
    static int[] parse(List<ComponentValue> values) {
        List<Token> toks = new ArrayList<>(4);
        List<Boolean> spaced = new ArrayList<>(4);
        boolean ws = false;
        for (ComponentValue v : values) {
            Token t = CssSyntax.tokenOf(v);
            if (t == null) return null;
            if (t.type() == Type.WHITESPACE) {
                ws = true;
                continue;
            }
            toks.add(t);
            spaced.add(ws);
            ws = false;
        }
        if (toks.isEmpty()) return null;
        // `+n…` は + と識別子の間に空白を置けない
        boolean plus = false;
        if (toks.getFirst().isDelim('+')) {
            if (toks.size() < 2 || spaced.get(1) || toks.get(1).type() != Type.IDENT) return null;
            String id = toks.get(1).value();
            if (id.startsWith("-")) return null;
            toks.removeFirst();
            plus = true;
        }
        Token first = toks.getFirst();
        long a;
        String rest; // n の後ろ（"" / "-" / "-<数字>"）。n の形でなければ null
        switch (first.type()) {
            case IDENT -> {
                String id = first.value().toLowerCase(Locale.ROOT);
                if (toks.size() == 1 && !plus && id.equals("odd")) return new int[]{2, 1};
                if (toks.size() == 1 && !plus && id.equals("even")) return new int[]{2, 0};
                boolean neg = id.startsWith("-");
                if (neg && plus) return null;
                String body = neg ? id.substring(1) : id;
                if (!body.startsWith("n")) return null;
                a = neg ? -1 : 1;
                rest = body.substring(1);
            }
            case DIMENSION -> {
                if (plus || !first.flag()) return null;
                String unit = first.unit().toLowerCase(Locale.ROOT);
                if (!unit.startsWith("n")) return null;
                a = (long) first.number();
                rest = unit.substring(1);
            }
            case NUMBER -> {
                if (plus || !first.flag() || toks.size() != 1) return null;
                return new int[]{0, clamp((long) first.number())};
            }
            default -> {
                return null;
            }
        }
        long b;
        if (rest.isEmpty()) {
            if (toks.size() == 1) {
                b = 0;
            } else if (toks.size() == 2) {
                Token t = toks.get(1);
                if (!isInteger(t) || !signed(t)) return null;
                b = (long) t.number();
            } else if (toks.size() == 3) {
                Token sign = toks.get(1), t = toks.get(2);
                if (!(sign.isDelim('+') || sign.isDelim('-')) || !isInteger(t) || signed(t)) return null;
                b = sign.isDelim('-') ? -(long) t.number() : (long) t.number();
            } else {
                return null;
            }
        } else if (rest.equals("-")) {
            if (toks.size() != 2) return null;
            Token t = toks.get(1);
            if (!isInteger(t) || signed(t)) return null;
            b = -(long) t.number();
        } else {
            if (toks.size() != 1 || rest.length() < 2 || rest.charAt(0) != '-') return null;
            for (int i = 1; i < rest.length(); i++) if (rest.charAt(i) < '0' || rest.charAt(i) > '9') return null;
            try {
                b = -Long.parseLong(rest.substring(1));
            } catch (NumberFormatException e) {
                b = Long.MIN_VALUE;
            }
        }
        return new int[]{clamp(a), clamp(b)};
    }

    private static boolean isInteger(Token t) {
        return t.type() == Type.NUMBER && t.flag();
    }

    private static boolean signed(Token t) {
        return !t.raw().isEmpty() && (t.raw().charAt(0) == '+' || t.raw().charAt(0) == '-');
    }

    private static int clamp(long v) {
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, v));
    }

    /** CSSOM の {@code <an+b>} の直列化（{@code 2n+1}・{@code -n}・{@code n-3}・{@code 5}）。 */
    static void append(StringBuilder sb, int a, int b) {
        if (a == 0) {
            sb.append(b);
            return;
        }
        if (a == 1) sb.append('n');
        else if (a == -1) sb.append("-n");
        else sb.append(a).append('n');
        if (b > 0) sb.append('+').append(b);
        else if (b < 0) sb.append(b);
    }
}
