package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.CssSyntax.Block;
import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Function;
import com.nishiyu.enderframelib.core.css.CssSyntax.Token;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;
import com.nishiyu.enderframelib.core.css.Selector.AttrMatcher;
import com.nishiyu.enderframelib.core.css.Selector.Condition;
import com.nishiyu.enderframelib.core.css.Selector.Nth;
import com.nishiyu.enderframelib.core.css.Selector.RelativeSelector;
import com.nishiyu.enderframelib.core.css.Selector.SelectorToken;
import com.nishiyu.enderframelib.core.css.SelectorParser.Nesting;
import com.nishiyu.enderframelib.core.css.StyleResolver.PseudoType;
import com.nishiyu.enderframelib.core.css.StyleSheet.Specificity;
import com.nishiyu.enderframelib.core.css.model.ElementState;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 複合セレクタ 1 つ（結合子を含まない）をコンポーネント値から読み、{@link SelectorToken} と正準の直列化を作る（M7-4a）。
 * 詳細度は呼び手の {@code spec}（{id, class, type}）に足す。解析できない所があれば {@link Condition#INVALID} を立てる。
 */
final class CompoundParser {

    /** 入れ子の引数で受け継ぐ文脈: {@code :has()} の中・結合子を書けない（{@code :host()}・{@code ::slotted()}）・擬似要素を書けない。 */
    static final int IN_HAS = 1, COMPOUND_ONLY = 2, NO_PSEUDO_ELEMENT = 4;
    /** 擬似要素の後ろの {@code :is()} などの中: 利用者の操作の擬似クラスだけ（{@code ::part()} の後ろは {@code :state()} も）。 */
    static final int AFTER_ELEMENT = 8, AFTER_PART = 16;

    /** 直前の擬似要素の種類（後ろに書けるものが違う）: 無し・一般・{@code ::part()}・{@code ::slotted()}・{@code ::before}/{@code ::after}。 */
    private static final int NO_PSEUDO = 0, ELEMENT = 1, PART = 2, SLOTTED = 3, BEFORE_AFTER = 4;

    private final Nesting nesting;
    private final int flags;
    private final int[] spec;

    private String tag = "*";
    /** 型の部分の直列化（{@code div}・{@code *}・{@code |div}）。null は書いていない。 */
    private String typeText;
    private String id;
    // 単純セレクタの種類ごとの並び。書いた種類だけ作る（null は空。規則を読むたびに複合セレクタごとに作るので確保を抑える）
    private List<String> classes;
    private List<AttrMatcher> attrs;
    private List<Selector> not;
    private List<List<Selector>> anyOf;
    private List<Nth> nths;
    private List<List<RelativeSelector>> has;
    private List<List<String>> langs;
    private List<String> dirs;
    private int state, absent, conditions;
    /** 型より後ろの単純セレクタの直列化（書いた順）。 */
    private final StringBuilder rest = new StringBuilder();
    private boolean anySeen;
    private int pseudoKind = NO_PSEUDO;
    private PseudoType rendered;

    CompoundParser(Nesting nesting, int flags, int[] spec) {
        this.nesting = nesting;
        this.flags = flags;
        this.spec = spec;
    }

    // ==========================================
    // 出力
    // ==========================================

    SelectorToken build() {
        return new SelectorToken(tag, id, orEmpty(classes), orEmpty(attrs), orEmpty(not), orEmpty(anyOf), orEmpty(nths), orEmpty(has),
                orEmpty(langs), orEmpty(dirs), state, absent, conditions);
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static <T> List<T> plus(List<T> list, T value) {
        List<T> out = list == null ? new ArrayList<>(2) : list;
        out.add(value);
        return out;
    }

    /** CSSOM の直列化を {@code out} に書く。既定の名前空間が無いので、他の単純セレクタがあれば {@code *} は書かない。 */
    void appendText(StringBuilder out) {
        if (typeText == null) out.append(rest.isEmpty() ? "*" : rest);
        else if (typeText.equals("*") && !rest.isEmpty()) out.append(rest);
        else out.append(typeText).append(rest);
    }

    boolean hasPseudoElement() {
        return pseudoKind != NO_PSEUDO;
    }

    /** 描く擬似要素なら、その種類（描かない擬似要素・無しは null）。 */
    PseudoType renderedPseudo() {
        return rendered;
    }

    void invalidate() {
        conditions |= Condition.INVALID.bit;
    }

    /** {@code &}: 入れ子の中では親のセレクタリスト（擬似要素を含むものは外す）を {@code :is()} として、最上位では {@code :scope}。 */
    void nesting() {
        anySeen = true;
        rest.append('&');
        if (nesting == null || nesting.parents() == null) {
            conditions |= Condition.ROOT.bit;
            spec[1]++;
            return;
        }
        List<Selector> usable = new ArrayList<>();
        for (Selector parent : nesting.parents()) {
            if (parent.pseudoElement() == null) usable.add(parent);
        }
        addAnyOf(usable);
        addMaxSpecificity(usable);
    }

    // ==========================================
    // 読む
    // ==========================================

    /** {@code v[i]} から空白・結合子・終わりの手前まで読み、その位置を返す。 */
    int parse(List<ComponentValue> v, int i) {
        int n = v.size();
        while (i < n && !CssSyntax.isWhitespace(v.get(i)) && SelectorParser.combinatorAt(v, i) == 0) {
            ComponentValue c = v.get(i);
            Token t = CssSyntax.tokenOf(c);
            boolean restricted = pseudoKind != NO_PSEUDO || (flags & (AFTER_ELEMENT | AFTER_PART)) != 0;
            if (t != null && t.type() == Type.COLON) {
                boolean element = i + 1 < n && CssSyntax.isToken(v.get(i + 1), Type.COLON);
                int at = i + (element ? 2 : 1);
                if (at >= n) {
                    invalidate();
                    return n;
                }
                ComponentValue name = v.get(at);
                if (element) pseudoElement(name);
                else pseudoClass(name, restricted);
                i = at + 1;
            } else if (restricted) {
                // 擬似要素の後ろには擬似クラス（と ::part() の後ろの擬似要素）しか書けない
                invalidate();
                i++;
            } else if (c instanceof Block b && b.open() == Type.LEFT_BRACKET) {
                if (!attribute(b.body())) invalidate();
                spec[1]++;
                i++;
            } else if (t == null) {
                invalidate();
                i++;
            } else if (t.type() == Type.HASH) {
                // `#1` や `#-2` は id の名前にならない（ハッシュトークンが識別子で始まらない）
                if (!t.flag()) invalidate();
                if (id != null && !id.equals(t.value())) conditions |= Condition.NEVER.bit;
                id = t.value();
                rest.append('#');
                CssSerialization.appendIdentifier(rest, t.value());
                spec[0]++;
                i++;
            } else if (t.isDelim('.')) {
                Token name = i + 1 < n ? CssSyntax.tokenOf(v.get(i + 1)) : null;
                if (name == null || name.type() != Type.IDENT) {
                    invalidate();
                    i++;
                } else {
                    classes = plus(classes, name.value());
                    rest.append('.');
                    CssSerialization.appendIdentifier(rest, name.value());
                    spec[1]++;
                    i += 2;
                }
            } else if (t.isDelim('&')) {
                nesting();
                i++;
            } else if (t.type() == Type.IDENT || t.isDelim('*') || t.isDelim('|')) {
                i = typeSelector(v, i);
            } else {
                // 解釈できない字句（数・文字列・未知の記号）
                invalidate();
                i++;
            }
            anySeen = true;
        }
        return i;
    }

    /**
     * 型セレクタ（と名前空間の接頭辞）: {@code E}・{@code *}・{@code *|E}・{@code |E}・{@code ns|E}。{@code @namespace} を持たないので
     * 既定の名前空間は「任意」で、{@code *|} は書かないのと同じ。{@code |E}（名前空間の無い要素）は HTML の要素に当たらない。
     * 宣言されていない接頭辞は無効。型セレクタは複合セレクタの先頭にしか書けない。
     */
    private int typeSelector(List<ComponentValue> v, int i) {
        if (anySeen) invalidate();
        Token t = CssSyntax.tokenOf(v.get(i));
        String prefix = null; // null: 書いていない / "*" / ""（名前空間なし）/ それ以外は接頭辞
        if (t.isDelim('|')) {
            prefix = "";
            i++;
        } else if (i + 1 < v.size() && CssSyntax.tokenOf(v.get(i + 1)) instanceof Token bar && bar.isDelim('|')
                && i + 2 < v.size() && CssSyntax.tokenOf(v.get(i + 2)) instanceof Token after
                && (after.type() == Type.IDENT || after.isDelim('*'))) {
            prefix = t.isDelim('*') ? "*" : t.value();
            i += 2;
        }
        Token name = i < v.size() ? CssSyntax.tokenOf(v.get(i)) : null;
        if (name == null || !(name.type() == Type.IDENT || name.isDelim('*'))) {
            invalidate();
            return i < v.size() ? i + 1 : i;
        }
        boolean universal = name.isDelim('*');
        String local = universal ? "*" : name.value();
        if (prefix != null && !prefix.isEmpty() && !prefix.equals("*")) invalidate();
        if ("".equals(prefix)) conditions |= Condition.NEVER.bit;
        tag = universal ? "*" : local.toLowerCase(Locale.ROOT);
        String written = universal ? "*" : CssSerialization.identifier(local);
        typeText = "".equals(prefix) ? "|" + written : written;
        if (!universal) spec[2]++;
        return i + 1;
    }

    /**
     * 属性セレクタの中身（{@code [name]}・{@code [name op value i]}・{@code [*|name]}・{@code [|name]}）。名前空間の接頭辞は
     * {@code *}（任意）と空（名前空間なし。HTML の属性はこれ）だけで、ほかの接頭辞は宣言されていないので無効。
     */
    private boolean attribute(List<ComponentValue> raw) {
        List<ComponentValue> b = CssSyntax.trim(raw);
        int i = 0, n = b.size();
        boolean any = false;
        Token t0 = n > 0 ? CssSyntax.tokenOf(b.get(0)) : null;
        Token t1 = n > 1 ? CssSyntax.tokenOf(b.get(1)) : null;
        Token t2 = n > 2 ? CssSyntax.tokenOf(b.get(2)) : null;
        if (t0 != null && t0.isDelim('*') && t1 != null && t1.isDelim('|')) {
            any = true;
            i = 2;
        } else if (t0 != null && t0.isDelim('|') && t1 != null && t1.type() == Type.IDENT) {
            i = 1;
        } else if (t0 != null && t0.type() == Type.IDENT && t1 != null && t1.isDelim('|') && t2 != null && t2.type() == Type.IDENT) {
            return false;
        }
        Token name = i < n ? CssSyntax.tokenOf(b.get(i)) : null;
        if (name == null || name.type() != Type.IDENT) return false;
        i = skipSpace(b, i + 1);
        String lower = name.value().toLowerCase(Locale.ROOT);
        rest.append('[');
        if (any) rest.append("*|");
        CssSerialization.appendIdentifier(rest, lower);
        if (i == n) {
            rest.append(']');
            attrs = plus(attrs, new AttrMatcher(lower, (char) 0, "", false));
            return true;
        }
        Token op = CssSyntax.tokenOf(b.get(i));
        char opChar;
        if (op != null && op.isDelim('=')) {
            opChar = '=';
            i++;
        } else if (op != null && op.type() == Type.DELIM && "~|^$*".contains(op.value()) && i + 1 < n
                && CssSyntax.tokenOf(b.get(i + 1)) instanceof Token eq && eq.isDelim('=')) {
            opChar = op.value().charAt(0);
            i += 2;
        } else {
            return false;
        }
        i = skipSpace(b, i);
        Token value = i < n ? CssSyntax.tokenOf(b.get(i)) : null;
        if (value == null || (value.type() != Type.IDENT && value.type() != Type.STRING)) return false;
        i = skipSpace(b, i + 1);
        boolean ignoreCase = false;
        String modifier = null;
        if (i < n) {
            Token m = CssSyntax.tokenOf(b.get(i));
            if (m == null || !(m.isIdent("i") || m.isIdent("s"))) return false;
            modifier = m.value().toLowerCase(Locale.ROOT);
            ignoreCase = modifier.equals("i");
            if (skipSpace(b, i + 1) != n) return false;
        }
        if (opChar != '=') rest.append(opChar);
        rest.append('=');
        CssSerialization.appendString(rest, value.value());
        if (modifier != null) rest.append(' ').append(modifier);
        rest.append(']');
        attrs = plus(attrs, new AttrMatcher(lower, opChar, value.value(), ignoreCase));
        return true;
    }

    private static int skipSpace(List<ComponentValue> v, int i) {
        while (i < v.size() && CssSyntax.isWhitespace(v.get(i))) i++;
        return i;
    }

    // ==========================================
    // 擬似要素
    // ==========================================

    /** {@code ::name} / {@code ::name(…)}（{@code :before} などの旧記法も）。 */
    private void pseudoElement(ComponentValue nameValue) {
        String name;
        List<ComponentValue> args = null;
        if (nameValue instanceof Function f) {
            name = f.name().toLowerCase(Locale.ROOT);
            args = f.args();
        } else if (CssSyntax.tokenOf(nameValue) instanceof Token t && t.type() == Type.IDENT) {
            name = t.value().toLowerCase(Locale.ROOT);
        } else {
            invalidate();
            return;
        }
        // 擬似要素は :is() などの引数に書けない。2 つ目は ::part() の後ろ（何でも）・::slotted() の後ろ（::before・::after）・
        // ::before と ::after の後ろ（::marker。CSS Pseudo 4 §4）だけ
        if ((flags & NO_PSEUDO_ELEMENT) != 0 || !secondPseudoElementFits(pseudoKind, name)) invalidate();
        boolean second = pseudoKind != NO_PSEUDO;
        spec[2]++;
        rest.append("::").append(name);
        PseudoType type = null;
        int kind = ELEMENT;
        if (args == null) {
            switch (name) {
                case "before" -> {
                    type = PseudoType.BEFORE;
                    kind = BEFORE_AFTER;
                }
                case "after" -> {
                    type = PseudoType.AFTER;
                    kind = BEFORE_AFTER;
                }
                case "marker" -> type = PseudoType.MARKER;
                case "placeholder", "-webkit-input-placeholder", "-moz-placeholder" -> type = PseudoType.PLACEHOLDER;
                case "selection" -> type = PseudoType.SELECTION;
                case "backdrop" -> type = PseudoType.BACKDROP;
                case "first-line" -> type = PseudoType.FIRST_LINE;
                default -> {
                    if (!isKnownUnrendered(name)) invalidate();
                }
            }
        } else {
            rest.append('(');
            switch (name) {
                case "part" -> {
                    // ::part(<ident>+)。シャドウ木が無いので何にも当たらない
                    kind = PART;
                    List<List<ComponentValue>> idents = CssSyntax.splitOnWhitespace(CssSyntax.trim(args));
                    if (idents.isEmpty()) invalidate();
                    for (int k = 0; k < idents.size(); k++) {
                        Token t = idents.get(k).size() == 1 ? CssSyntax.tokenOf(idents.get(k).getFirst()) : null;
                        if (t == null || t.type() != Type.IDENT) invalidate();
                        else CssSerialization.appendIdentifier(k == 0 ? rest : rest.append(' '), t.value());
                    }
                }
                case "slotted" -> {
                    kind = SLOTTED;
                    Selector arg = SelectorParser.complex(args, StyleSheet.CascadeOrigin.AUTHOR, false, nesting,
                            flags | COMPOUND_ONLY | NO_PSEUDO_ELEMENT, null, false);
                    if (!arg.isValid()) invalidate();
                    rest.append(arg.text());
                    addSpecificity(arg.specificity());
                }
                case "highlight" -> {
                    String ident = SelectorParser.singleIdent(args);
                    if (ident == null) invalidate();
                    else CssSerialization.appendIdentifier(rest, ident);
                }
                default -> invalidate();
            }
            rest.append(')');
        }
        pseudoKind = kind;
        if (second || type == null) {
            // 描かない擬似要素・シャドウ木の擬似要素。詳細度は数えるが、要素そのものには一致させない
            conditions |= Condition.NEVER.bit;
            rendered = null;
        } else {
            rendered = type;
        }
    }

    private static boolean secondPseudoElementFits(int previous, String name) {
        return switch (previous) {
            case NO_PSEUDO -> true;
            case PART -> !name.equals("part");
            case SLOTTED -> name.equals("before") || name.equals("after");
            case BEFORE_AFTER -> name.equals("marker");
            default -> false;
        };
    }

    private static boolean isKnownUnrendered(String name) {
        return switch (name) {
            case "first-letter", "file-selector-button", "cue", "spelling-error", "grammar-error", "target-text",
                 "details-content", "checkmark", "picker-icon" -> true;
            // ブラウザもベンダ接頭辞の擬似要素は知らなくても無効にしない
            default -> name.startsWith("-webkit-") || name.startsWith("-moz-");
        };
    }

    // ==========================================
    // 擬似クラス
    // ==========================================

    /** {@code :name} / {@code :name(…)}。{@code restricted} は擬似要素の後ろ（利用者の操作の擬似クラスなどだけ）。 */
    private void pseudoClass(ComponentValue nameValue, boolean restricted) {
        String name;
        List<ComponentValue> args = null;
        if (nameValue instanceof Function f) {
            name = f.name().toLowerCase(Locale.ROOT);
            args = f.args();
        } else if (CssSyntax.tokenOf(nameValue) instanceof Token t && t.type() == Type.IDENT) {
            name = t.value().toLowerCase(Locale.ROOT);
        } else {
            invalidate();
            return;
        }
        // 旧記法の擬似要素（:before・:after・:first-line・:first-letter）
        if (args == null && (name.equals("before") || name.equals("after") || name.equals("first-line") || name.equals("first-letter"))) {
            pseudoElement(nameValue);
            return;
        }
        int mode = pseudoKind != NO_PSEUDO ? pseudoKind : (flags & AFTER_PART) != 0 ? PART : ELEMENT;
        boolean part = mode == PART;
        if (restricted && !allowedAfterPseudoElement(name, mode)) {
            invalidate();
            rest.append(':').append(name);
            return;
        }
        if (!argumentsFit(name, args != null)) {
            invalidate();
            rest.append(':').append(name);
            return;
        }
        rest.append(':').append(name);
        if (args != null) {
            rest.append('(');
            functional(name, args, restricted ? (part ? AFTER_PART : AFTER_ELEMENT) : 0);
            rest.append(')');
            return;
        }
        spec[1]++;
        switch (name) {
            case "hover" -> state |= ElementState.HOVER;
            case "active" -> state |= ElementState.ACTIVE;
            case "focus" -> state |= ElementState.FOCUS;
            case "focus-visible" -> state |= ElementState.FOCUS_VISIBLE;
            case "focus-within" -> state |= ElementState.FOCUS_WITHIN;
            case "checked" -> state |= ElementState.CHECKED;
            case "disabled" -> state |= ElementState.DISABLED;
            case "indeterminate" -> state |= ElementState.INDETERMINATE;
            case "open" -> state |= ElementState.OPEN;
            case "modal" -> state |= ElementState.MODAL;
            case "popover-open" -> state |= ElementState.POPOVER_OPEN;
            case "enabled" -> {
                conditions |= Condition.ENABLED.bit;
                absent |= ElementState.DISABLED;
            }
            case "required" -> conditions |= Condition.REQUIRED.bit;
            case "optional" -> conditions |= Condition.OPTIONAL.bit;
            case "link", "any-link" -> conditions |= Condition.LINK.bit;
            // 履歴を持たないので、どのリンクも未訪問。シャドウ木が無いので :host は何にも当たらない
            case "visited", "host" -> conditions |= Condition.NEVER.bit;
            case "placeholder-shown" -> conditions |= Condition.PLACEHOLDER_SHOWN.bit;
            case "read-only" -> conditions |= Condition.READ_ONLY.bit;
            case "read-write" -> conditions |= Condition.READ_WRITE.bit;
            case "valid" -> conditions |= Condition.VALID.bit;
            case "invalid" -> conditions |= Condition.INVALID_VALUE.bit;
            case "in-range" -> conditions |= Condition.IN_RANGE.bit;
            case "out-of-range" -> conditions |= Condition.OUT_OF_RANGE.bit;
            case "defined" -> conditions |= Condition.DEFINED.bit;
            case "target" -> conditions |= Condition.TARGET.bit;
            case "empty" -> conditions |= Condition.EMPTY.bit;
            case "root" -> conditions |= Condition.ROOT.bit;
            case "scope" -> {
                // @scope の中は根（:where(<根>) と (0,1,0)）、外は文書のルート（querySelector の起点を持たないので）
                if (nesting != null && nesting.scopeRoot() != null) addAnyOf(nesting.scopeRoot());
                else conditions |= Condition.ROOT.bit;
            }
            case "first-child" -> nths = plus(nths, new Nth(0, 1, false, false));
            case "last-child" -> nths = plus(nths, new Nth(0, 1, false, true));
            case "only-child" -> {
                nths = plus(nths, new Nth(0, 1, false, false));
                nths = plus(nths, new Nth(0, 1, false, true));
            }
            case "first-of-type" -> nths = plus(nths, new Nth(0, 1, true, false));
            case "last-of-type" -> nths = plus(nths, new Nth(0, 1, true, true));
            case "only-of-type" -> {
                nths = plus(nths, new Nth(0, 1, true, false));
                nths = plus(nths, new Nth(0, 1, true, true));
            }
            // LIMITATION: 上に無い擬似クラス（:user-valid・:autofill・:fullscreen など）は無効なセレクタとして扱う
            // （ブラウザが知らない擬似クラスを扱うのと同じ）。README の "Not supported"
            default -> invalidate();
        }
    }

    /**
     * 擬似要素の後ろに書ける擬似クラス: 利用者の操作（と論理の組み合わせ）。{@code ::part()} の後ろは木の構造を読まない擬似クラス全て
     * （CSS Shadow Parts §4.2。{@code :state()}・{@code :lang()}・{@code :checked} など）。{@code ::slotted()} の後ろは書けない。
     */
    private static boolean allowedAfterPseudoElement(String name, int mode) {
        if (mode == SLOTTED) return false;
        if (mode == PART) {
            return switch (name) {
                case "empty", "root", "scope", "has", "host", "host-context", "first-child", "last-child", "only-child",
                     "first-of-type", "last-of-type", "only-of-type", "nth-child", "nth-last-child", "nth-of-type",
                     "nth-last-of-type" -> false;
                default -> true;
            };
        }
        return switch (name) {
            case "hover", "active", "focus", "focus-visible", "focus-within", "is", "where", "not" -> true;
            default -> false;
        };
    }

    /** 引数の有無が擬似クラスに合うか（{@code :host} は両方の形がある）。 */
    private static boolean argumentsFit(String name, boolean hasArguments) {
        return switch (name) {
            case "host" -> true;
            case "not", "is", "where", "has", "lang", "dir", "host-context", "state",
                 "nth-child", "nth-last-child", "nth-of-type", "nth-last-of-type" -> hasArguments;
            default -> !hasArguments;
        };
    }

    /** 引数を取る擬似クラス。{@code after} は擬似要素の後ろの {@code :is()} などに渡す制限。 */
    private void functional(String name, List<ComponentValue> args, int after) {
        int nested = (flags & (IN_HAS | COMPOUND_ONLY)) | NO_PSEUDO_ELEMENT | after;
        switch (name) {
            case "is", "where" -> {
                // 寛容なリスト。無効な引数だけを捨てる（全部捨てたら何にも一致しない）。:is() は引数の最大の詳細度、:where() は 0
                List<String> texts = new ArrayList<>();
                boolean[] forgave = {false};
                List<Selector> list = SelectorParser.forgivingList(args, nesting, nested, texts, forgave);
                if (list == null) {
                    invalidate();
                    rest.append(CssSyntax.serialize(CssSyntax.trim(args)));
                    return;
                }
                if (forgave[0]) conditions |= Condition.FORGAVE.bit;
                addAnyOf(list);
                rest.append(String.join(", ", texts));
                if (name.equals("is")) addMaxSpecificity(list);
            }
            case "not" -> {
                // 寛容でないリスト。引数が 1 つでも無効なら :not() ごと無効。詳細度は引数の最大
                List<Selector> list = SelectorParser.strictList(args, nesting, nested);
                if (list == null) {
                    invalidate();
                    rest.append(CssSyntax.serialize(CssSyntax.trim(args)));
                    return;
                }
                for (Selector s : list) if (!s.isSupported()) conditions |= Condition.FORGAVE.bit;
                for (Selector s : list) not = plus(not, s);
                rest.append(joinTexts(list));
                addMaxSpecificity(list);
            }
            case "has" -> {
                // :has() は寛容でないリスト。:has() の中の :has() は（:is() の中でも）書けない。詳細度は引数の最大
                List<String> texts = new ArrayList<>();
                List<RelativeSelector> list = (flags & IN_HAS) != 0 || after != 0 ? null
                        : SelectorParser.relativeList(args, nesting, nested | IN_HAS, texts);
                if (list == null) {
                    invalidate();
                    rest.append(CssSyntax.serialize(CssSyntax.trim(args)));
                    return;
                }
                has = plus(has, List.copyOf(list));
                rest.append(String.join(", ", texts));
                List<Selector> selectors = new ArrayList<>(list.size());
                for (RelativeSelector r : list) {
                    selectors.add(r.selector());
                    if (!r.selector().isSupported()) conditions |= Condition.FORGAVE.bit;
                }
                addMaxSpecificity(selectors);
            }
            case "host", "host-context" -> {
                // シャドウ木が無いので何にも当たらない。引数は複合セレクタ 1 つ（寛容でない）
                Selector arg = SelectorParser.complex(args, StyleSheet.CascadeOrigin.AUTHOR, false, nesting,
                        nested | COMPOUND_ONLY, null, false);
                if (!arg.isValid()) invalidate();
                rest.append(arg.isValid() ? arg.text() : CssSyntax.serialize(CssSyntax.trim(args)));
                conditions |= Condition.NEVER.bit;
                spec[1]++;
                addSpecificity(arg.specificity());
            }
            case "state" -> {
                // カスタム要素の状態（ElementInternals.states）。設定する口が無いので何にも当たらない
                String ident = SelectorParser.singleIdent(args);
                if (ident == null) invalidate();
                else CssSerialization.appendIdentifier(rest, ident);
                conditions |= Condition.NEVER.bit;
                spec[1]++;
            }
            case "lang" -> {
                List<String> ranges = SelectorParser.languageRanges(args, rest);
                if (ranges == null) invalidate();
                else langs = plus(langs, ranges);
                spec[1]++;
            }
            case "dir" -> {
                String ident = SelectorParser.singleIdent(args);
                String direction = ident == null ? "" : ident.toLowerCase(Locale.ROOT);
                if (direction.equals("ltr") || direction.equals("rtl")) dirs = plus(dirs, direction);
                else invalidate();
                rest.append(direction);
                spec[1]++;
            }
            default -> nth(name, args, nested);
        }
    }

    /**
     * {@code :nth-*()} の引数。{@code An+B}、{@code :nth-child} / {@code :nth-last-child} では後ろに {@code of S}
     * （数える兄弟をセレクタに合うものだけにする）を書ける。{@code S} の詳細度は加算される。
     */
    private void nth(String name, List<ComponentValue> args, int nested) {
        boolean ofType = name.endsWith("of-type");
        boolean fromEnd = name.startsWith("nth-last");
        spec[1]++;
        int of = -1;
        for (int k = 1; k < args.size(); k++) {
            if (CssSyntax.tokenOf(args.get(k)) instanceof Token t && t.isIdent("of") && CssSyntax.isWhitespace(args.get(k - 1))) {
                of = k;
                break;
            }
        }
        int[] ab = AnPlusB.parse(of < 0 ? args : args.subList(0, of));
        List<Selector> filter = List.of();
        if (of >= 0) {
            filter = ofType ? null : SelectorParser.strictList(args.subList(of + 1, args.size()), nesting, nested);
            if (filter != null) addMaxSpecificity(filter);
        }
        if (ab == null || filter == null) {
            invalidate();
            rest.append(CssSyntax.serialize(CssSyntax.trim(args)));
            return;
        }
        AnPlusB.append(rest, ab[0], ab[1]);
        if (!filter.isEmpty()) rest.append(" of ").append(joinTexts(filter));
        nths = plus(nths, new Nth(ab[0], ab[1], ofType, fromEnd, List.copyOf(filter)));
    }

    // ==========================================
    // 補助
    // ==========================================

    private void addAnyOf(List<Selector> list) {
        anyOf = plus(anyOf, List.copyOf(list));
    }

    private void addMaxSpecificity(List<Selector> list) {
        Specificity max = null;
        for (Selector s : list) {
            if (max == null || s.specificity().compareTo(max) > 0) max = s.specificity();
        }
        if (max != null) addSpecificity(max);
    }

    private void addSpecificity(Specificity s) {
        spec[0] += s.id();
        spec[1] += s.clazz();
        spec[2] += s.type();
    }

    private static String joinTexts(List<Selector> list) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) sb.append(i == 0 ? "" : ", ").append(list.get(i).text());
        return sb.toString();
    }
}
