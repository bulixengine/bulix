package io.github.bulixengine.core.l2_document.css.syntax;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * CSS Syntax Module Level 3 のトークナイザと、その上のコンポーネント値・規則・宣言のパーサ。
 *
 * 何が壊れていたか: 以前は {@code CssTokenizer} が文字を走査して「プレリュード＋波括弧ブロック」に切るだけで、
 * 宣言の値は文字列のまま正規表現（{@code NUMBER_WITH_UNIT} など）で何度も読み直していた。
 * ネストした規則（CSS ネスト）は波括弧の対応だけでは読めず、{@code url()} や文字列の例外を
 * 各所が自前で数えていた。
 *
 * ここでは仕様 §4（トークナイズ）と §5（パース）に従い、
 * <ol>
 *   <li>文字列を {@link Token} の列にする（{@link #tokenize}）</li>
 *   <li>トークン列を {@link ComponentValue}（保存されたトークン・関数・単純ブロック）の木にする（{@link #parseComponentValues}）</li>
 *   <li>木を規則の列（{@link #parseRuleList}）と、宣言と入れ子の規則が混じる列（{@link #parseBlockContents}）にする</li>
 * </ol>
 * 値の中身を読む側（長さ・色・数式・セレクタ以外のプロパティ）は文字列を読み直さず、この木を読む。
 */
public final class CssSyntax {

    private CssSyntax() {}

    // ==========================================
    // トークン
    // ==========================================

    public enum Type {
        IDENT, FUNCTION, AT_KEYWORD, HASH, STRING, BAD_STRING, URL, BAD_URL, DELIM,
        NUMBER, PERCENTAGE, DIMENSION, WHITESPACE, CDO, CDC, COLON, SEMICOLON, COMMA,
        LEFT_BRACKET, RIGHT_BRACKET, LEFT_PAREN, RIGHT_PAREN, LEFT_BRACE, RIGHT_BRACE
    }

    /**
     * @param value  識別子・関数名・{@code @} 名・{@code #} 名は（エスケープを解いた）名前、文字列と URL は中身、
     *               {@code DELIM} はその 1 文字。それ以外は空
     * @param number 数値トークンの値（{@code PERCENTAGE} は {@code 50%} の 50）
     * @param unit   {@code DIMENSION} の単位（小文字化しない）。それ以外は空
     * @param flag   {@code NUMBER} / {@code DIMENSION} / {@code PERCENTAGE} では整数か、{@code HASH} では ID として有効な名前か
     * @param raw    ソース上の文字列。コメントは含まない
     */
    public record Token(Type type, String value, double number, String unit, boolean flag,
                        String raw, int start, int end) {

        public boolean is(Type t) {
            return type == t;
        }

        public boolean isDelim(char c) {
            return type == Type.DELIM && value.length() == 1 && value.charAt(0) == c;
        }

        public boolean isIdent(String name) {
            return type == Type.IDENT && value.equalsIgnoreCase(name);
        }
    }

    /** 文字列をトークン列にする（仕様 §4.3 の consume a token を EOF まで繰り返す）。 */
    public static List<Token> tokenize(String source) {
        return new CssLexer.Tokenizer(CssLexer.preprocess(source == null ? "" : source)).run();
    }


    /** {@code at} から識別子が始まるか（仕様 §4.3.9 の 3 コードポイントの判定）。 */
    public static boolean startsIdentifier(String text, int at) {
        return new CssLexer.Tokenizer(text).startsIdentifier(at);
    }

    // ==========================================
    // コンポーネント値
    // ==========================================

    /** 保存されたトークン・関数・単純ブロックのいずれか（仕様 §5.4.7〜§5.4.9）。 */
    public sealed interface ComponentValue permits Preserved, Function, Block {
        int start();

        int end();
    }

    public record Preserved(Token token) implements ComponentValue {
        @Override
        public int start() {
            return token.start();
        }

        @Override
        public int end() {
            return token.end();
        }
    }

    /** {@code name( … )}。{@code args} は括弧の内側のコンポーネント値（カンマも保存されたトークンとして残る）。 */
    public record Function(String name, List<ComponentValue> args, int start, int end) implements ComponentValue {
        public boolean is(String expected) {
            return name.equalsIgnoreCase(expected);
        }
    }

    /** {@code ( … )} / {@code [ … ]} / {@code { … }}。{@code open} は開きのトークン種別。 */
    public record Block(Type open, List<ComponentValue> body, int start, int end) implements ComponentValue {}

    /**
     * 字句 {@code source} をコンポーネント値の木に読む。記憶しない: 宣言・条件・段の値は 1 回読んだ列か型付きの値を持ち回し（{@link ParsedValue}・
     * {@code SpecifiedValue}）、同じ字句を読み直すのは字句しか無い入口だけ（BX-323B。以前はプロセスで共有する記憶が、描画と補間が算出値の字句を
     * 毎フレーム読み直すのを隠していた）。
     */
    public static List<ComponentValue> parseComponentValues(String source) {
        return parseComponentValues(tokenize(source));
    }

    /** 読んだ値 {@code values}。null（字句しか無い入口）なら字句 {@code text} を読む。 */
    public static List<ComponentValue> valuesOf(String text, List<ComponentValue> values) {
        return values != null ? values : parseComponentValues(text);
    }

    /** トークン列をコンポーネント値の木にする。閉じていない関数・ブロックは EOF で閉じる。 */
    public static List<ComponentValue> parseComponentValues(List<Token> tokens) {
        return consumeSequence(tokens, new int[]{0}, null, new int[1], 0);
    }

    /**
     * 関数・ブロックの入れ子の深さの上限（BX-325 ①）。これより深い入れ子は中身を読まずに空の関数・ブロックにする（値は文法に合わずに捨てられる）。
     * 以前は上限が無く、{@code ((((…} を数万重ねた値でスタックが溢れた。
     */
    static final int MAX_NESTING = 256;

    /**
     * {@code closer} が null なら EOF まで。そうでなければ対応する閉じのトークンまで（閉じは読み捨てる）。
     *
     * @param closedAt 閉じのトークンで終わったらその終端、EOF で終わったら -1 が入る
     */
    private static List<ComponentValue> consumeSequence(List<Token> tokens, int[] cursor, Type closer, int[] closedAt, int depth) {
        List<ComponentValue> out = new ArrayList<>();
        closedAt[0] = -1;
        while (cursor[0] < tokens.size()) {
            Token t = tokens.get(cursor[0]);
            if (closer != null && t.type() == closer) {
                cursor[0]++;
                closedAt[0] = t.end();
                return out;
            }
            out.add(consumeValue(tokens, cursor, depth));
        }
        return out;
    }

    private static ComponentValue consumeValue(List<Token> tokens, int[] cursor, int depth) {
        Token t = tokens.get(cursor[0]++);
        int[] closedAt = {-1};
        switch (t.type()) {
            case LEFT_PAREN, LEFT_BRACKET, LEFT_BRACE -> {
                Type closer = t.type() == Type.LEFT_PAREN ? Type.RIGHT_PAREN
                        : t.type() == Type.LEFT_BRACKET ? Type.RIGHT_BRACKET : Type.RIGHT_BRACE;
                List<ComponentValue> body = depth >= MAX_NESTING ? skipNested(tokens, cursor, closer, closedAt)
                        : consumeSequence(tokens, cursor, closer, closedAt, depth + 1);
                return new Block(t.type(), body, t.start(), endOf(t, body, closedAt[0]));
            }
            case FUNCTION -> {
                List<ComponentValue> args = depth >= MAX_NESTING ? skipNested(tokens, cursor, Type.RIGHT_PAREN, closedAt)
                        : consumeSequence(tokens, cursor, Type.RIGHT_PAREN, closedAt, depth + 1);
                return new Function(t.value(), args, t.start(), endOf(t, args, closedAt[0]));
            }
            default -> {
                return new Preserved(t);
            }
        }
    }

    /** 上限より深い入れ子: 対応する閉じまで読み飛ばす（再帰しない）。中身は空。 */
    private static List<ComponentValue> skipNested(List<Token> tokens, int[] cursor, Type closer, int[] closedAt) {
        java.util.ArrayDeque<Type> open = new java.util.ArrayDeque<>();
        open.push(closer);
        closedAt[0] = -1;
        while (cursor[0] < tokens.size()) {
            Token t = tokens.get(cursor[0]++);
            switch (t.type()) {
                case LEFT_PAREN, FUNCTION -> open.push(Type.RIGHT_PAREN);
                case LEFT_BRACKET -> open.push(Type.RIGHT_BRACKET);
                case LEFT_BRACE -> open.push(Type.RIGHT_BRACE);
                default -> {
                    if (t.type() == open.peek()) {
                        open.pop();
                        if (open.isEmpty()) {
                            closedAt[0] = t.end();
                            return List.of();
                        }
                    }
                }
            }
        }
        return List.of();
    }

    /** 閉じで終わったなら閉じの終端、EOF で閉じたなら中身の終端（中身が空なら開きの終端）。 */
    private static int endOf(Token open, List<ComponentValue> body, int closedAt) {
        if (closedAt >= 0) return closedAt;
        return body.isEmpty() ? open.end() : body.getLast().end();
    }

    // ==========================================
    // コンポーネント値の操作
    // ==========================================

    /**
     * 注釈が字句の間に残した隙間（{@code rgb(10/**&#47;175)}。注釈は字句にならない）を空白の字句に置き換えた列（入れ子も）。隙間が無ければ
     * {@code values} そのもの。値の読み手は空白で語を分けるので、書き戻して読み直したときと同じ語の区切りにする（BX-325 ①。以前は宣言の値を
     * 書き戻した字句〔隙間は空白〕から読み直していた）。
     */
    public static List<ComponentValue> commentGapsAsWhitespace(List<ComponentValue> values) {
        if (!hasCommentGap(values)) return values;
        List<ComponentValue> out = new ArrayList<>(values.size() + 2);
        ComponentValue previous = null;
        for (ComponentValue v : values) {
            if (previous != null && v.start() > previous.end() && !isWhitespace(v) && !isWhitespace(previous)) {
                out.add(new Preserved(new Token(Type.WHITESPACE, " ", 0, null, false, " ", previous.end(), v.start())));
            }
            out.add(switch (v) {
                case Function f -> new Function(f.name(), commentGapsAsWhitespace(f.args()), f.start(), f.end());
                case Block bl -> new Block(bl.open(), commentGapsAsWhitespace(bl.body()), bl.start(), bl.end());
                case Preserved pr -> pr;
            });
            previous = v;
        }
        return out;
    }

    private static boolean hasCommentGap(List<ComponentValue> values) {
        ComponentValue previous = null;
        for (ComponentValue v : values) {
            if (previous != null && v.start() > previous.end() && !isWhitespace(v) && !isWhitespace(previous)) return true;
            if (v instanceof Function f && hasCommentGap(f.args()) || v instanceof Block bl && hasCommentGap(bl.body())) return true;
            previous = v;
        }
        return false;
    }

    public static boolean isWhitespace(ComponentValue v) {
        return v instanceof Preserved p && p.token().type() == Type.WHITESPACE;
    }

    public static boolean isToken(ComponentValue v, Type type) {
        return v instanceof Preserved p && p.token().type() == type;
    }

    public static Token tokenOf(ComponentValue v) {
        return v instanceof Preserved p ? p.token() : null;
    }

    /** 成分値の列がただ 1 つの字句なら、その字句（関数・括弧の塊や 2 つ以上の値なら null）。 */
    public static Token soleToken(List<ComponentValue> values) {
        return values.size() == 1 ? tokenOf(values.getFirst()) : null;
    }

    /**
     * 成分値の列がただ 1 つの識別子なら、それを {@code Locale#ROOT} で小文字にした語（それ以外は null）。背景の層の位置・大きさ・敷き方・箱、
     * 変形の原点、マスクの合成が 1 語のキーワードを読む口（BX-357 A5。既定値は読み手ごとに持つ）。
     */
    public static String soleIdent(List<ComponentValue> values) {
        Token t = soleToken(values);
        return t != null && t.type() == Type.IDENT ? t.value().toLowerCase(Locale.ROOT) : null;
    }

    /** 前後の空白を除いた部分列。 */
    public static List<ComponentValue> trim(List<ComponentValue> values) {
        int from = 0;
        int to = values.size();
        while (from < to && isWhitespace(values.get(from))) from++;
        while (to > from && isWhitespace(values.get(to - 1))) to--;
        return values.subList(from, to);
    }

    /** 最上位の {@code separator} 区切りで分ける（各要素は前後の空白を除く）。空の要素も残す。 */
    public static List<List<ComponentValue>> split(List<ComponentValue> values, Type separator) {
        List<List<ComponentValue>> out = new ArrayList<>();
        int from = 0;
        for (int i = 0; i < values.size(); i++) {
            if (isToken(values.get(i), separator)) {
                out.add(trim(values.subList(from, i)));
                from = i + 1;
            }
        }
        out.add(trim(values.subList(from, values.size())));
        return out;
    }

    /** 最上位の空白区切りで分ける。空白は結果に含めない。 */
    public static List<List<ComponentValue>> splitOnWhitespace(List<ComponentValue> values) {
        List<List<ComponentValue>> out = new ArrayList<>();
        List<ComponentValue> current = new ArrayList<>();
        for (ComponentValue v : values) {
            if (isWhitespace(v)) {
                if (!current.isEmpty()) out.add(current);
                current = new ArrayList<>();
            } else {
                current.add(v);
            }
        }
        if (!current.isEmpty()) out.add(current);
        return out;
    }

    /** 最上位の空白で区切った語（関数の中の空白では切らない）。{@code cubic-bezier(0, 0, 1, 1)} は 1 語。 */
    public static List<String> words(String value) {
        List<String> out = new ArrayList<>();
        for (List<ComponentValue> part : splitOnWhitespace(parseComponentValues(value))) {
            out.add(serialize(part));
        }
        return out;
    }

    /** コンポーネント値を CSS のテキストに戻す。コメントで隔てられていたトークンの間には空白を 1 つ入れる。 */
    public static String serialize(List<ComponentValue> values) {
        return serialize(values, Token::raw);
    }

    /**
     * トークンごとに出力する文字列を差し替えながらテキストに戻す（単位の換算など、値の一部だけを書き換えるとき）。
     * 関数・ブロックの中も辿る。
     */
    public static String serialize(List<ComponentValue> values, java.util.function.Function<Token, String> tokenText) {
        StringBuilder sb = new StringBuilder();
        appendSerialized(sb, values, tokenText);
        return sb.toString();
    }

    public static String serialize(ComponentValue value) {
        return serialize(List.of(value), Token::raw);
    }

    private static void appendSerialized(StringBuilder sb, List<ComponentValue> values,
                                         java.util.function.Function<Token, String> tokenText) {
        ComponentValue previous = null;
        for (ComponentValue v : values) {
            // 空白の隣には足さない（語を繋いだ値〔ShorthandWords〕の空白は元の位置を持たない）
            if (previous != null && v.start() > previous.end() && !isWhitespace(v) && !isWhitespace(previous)) sb.append(' ');
            switch (v) {
                case Preserved p -> sb.append(tokenText.apply(p.token()));
                case Function f -> {
                    sb.append(f.name()).append('(');
                    appendSerialized(sb, f.args(), tokenText);
                    sb.append(')');
                }
                case Block b -> {
                    sb.append(openChar(b.open()));
                    appendSerialized(sb, b.body(), tokenText);
                    sb.append(closeChar(b.open()));
                }
            }
            previous = v;
        }
    }

    /**
     * 列 {@code values} のトークンを {@code replacement} の値で置き換えた列（null を返したトークンはそのまま。関数・ブロックの中も辿る）。
     * 1 つも置き換えなければ {@code values} そのもの。置き換える値は元のトークンの位置を持つこと（{@link #at}）。
     */
    public static List<ComponentValue> rewrite(List<ComponentValue> values, java.util.function.Function<Token, ComponentValue> replacement) {
        List<ComponentValue> out = null;
        for (int i = 0, n = values.size(); i < n; i++) { // 反復子を作らない（要素ごとに呼ばれる）
            ComponentValue v = values.get(i), r = v;
            switch (v) {
                case Preserved p -> {
                    ComponentValue with = replacement.apply(p.token());
                    if (with != null) r = with;
                }
                case Function f -> {
                    List<ComponentValue> args = rewrite(f.args(), replacement);
                    if (args != f.args()) r = new Function(f.name(), args, f.start(), f.end());
                }
                case Block b -> {
                    List<ComponentValue> body = rewrite(b.body(), replacement);
                    if (body != b.body()) r = new Block(b.open(), body, b.start(), b.end());
                }
            }
            if (r != v && out == null) out = new ArrayList<>(values);
            if (out != null) out.set(i, r);
        }
        return out != null ? out : values;
    }

    /** 値 {@code v} を、トークン {@code place} の位置に置いたもの（{@link #rewrite} の置き換え）。 */
    public static ComponentValue at(ComponentValue v, Token place) {
        return switch (v) {
            case Preserved p -> new Preserved(new Token(p.token().type(), p.token().value(), p.token().number(), p.token().unit(), p.token().flag(),
                    p.token().raw(), place.start(), place.end()));
            case Function f -> new Function(f.name(), f.args(), place.start(), place.end());
            case Block b -> new Block(b.open(), b.body(), place.start(), place.end());
        };
    }

    private static char openChar(Type open) {
        return open == Type.LEFT_PAREN ? '(' : open == Type.LEFT_BRACKET ? '[' : '{';
    }

    private static char closeChar(Type open) {
        return open == Type.LEFT_PAREN ? ')' : open == Type.LEFT_BRACKET ? ']' : '}';
    }

    // ==========================================
    // 規則と宣言
    // ==========================================

    /**
     * 規則 1 つ。{@code atName} が null なら修飾規則（{@code a { … }}）、そうでなければ {@code @名前}。
     * {@code block} は波括弧の中身で、{@code @import …;} のように波括弧を持たないアットルールでは null。
     */
    public record Rule(String atName, List<ComponentValue> prelude, List<ComponentValue> block) {
        public boolean isAtRule() {
            return atName != null;
        }

        public boolean hasBlock() {
            return block != null;
        }

        public String preludeText() {
            return serialize(trim(prelude));
        }
    }

    /** 宣言 1 つ。{@code value} は {@code !important} を除いた値（コンポーネント値）。 */
    public record Declaration(String name, List<ComponentValue> value, boolean important) {
        public String valueText() {
            return serialize(trim(value));
        }
    }

    /** ブロックの中身の 1 項目。{@link Declaration} か入れ子の {@link Rule} のどちらか。 */
    public record Item(Declaration declaration, Rule rule) {}

    /** 最上位の規則リスト（仕様 §5.4.1）。{@code <!--} と {@code -->} は読み捨てる。 */
    public static List<Rule> parseRuleList(String source) {
        return parseRuleList(parseComponentValues(source), true);
    }

    public static List<Rule> parseRuleList(List<ComponentValue> values, boolean topLevel) {
        List<Rule> out = new ArrayList<>();
        int i = 0;
        while (i < values.size()) {
            ComponentValue v = values.get(i);
            if (isWhitespace(v)) {
                i++;
                continue;
            }
            if (topLevel && v instanceof Preserved p && (p.token().type() == Type.CDO || p.token().type() == Type.CDC)) {
                i++;
                continue;
            }
            int[] next = {i};
            Rule rule = v instanceof Preserved p && p.token().type() == Type.AT_KEYWORD
                    ? consumeAtRule(values, next)
                    : consumeQualifiedRule(values, next);
            i = next[0];
            if (rule != null) out.add(rule);
        }
        return out;
    }

    private static Rule consumeAtRule(List<ComponentValue> values, int[] cursor) {
        String name = ((Preserved) values.get(cursor[0]++)).token().value();
        List<ComponentValue> prelude = new ArrayList<>();
        while (cursor[0] < values.size()) {
            ComponentValue v = values.get(cursor[0]++);
            if (isToken(v, Type.SEMICOLON)) return new Rule(name, prelude, null);
            if (v instanceof Block b && b.open() == Type.LEFT_BRACE) return new Rule(name, prelude, b.body());
            prelude.add(v);
        }
        return new Rule(name, prelude, null);
    }

    /** 波括弧のブロックまでをプレリュードとする。ブロックが無いまま EOF なら捨てる（仕様の parse error）。 */
    private static Rule consumeQualifiedRule(List<ComponentValue> values, int[] cursor) {
        List<ComponentValue> prelude = new ArrayList<>();
        while (cursor[0] < values.size()) {
            ComponentValue v = values.get(cursor[0]++);
            if (v instanceof Block b && b.open() == Type.LEFT_BRACE) {
                // `--x:hover { … }` はカスタムプロパティの宣言とも規則とも読めて曖昧なので、規則としては捨てる（§5.4.3）
                return startsCustomProperty(prelude, firstNonWhitespace(prelude)) ? null : new Rule(null, prelude, b.body());
            }
            prelude.add(v);
        }
        return null;
    }

    private static int firstNonWhitespace(List<ComponentValue> values) {
        int i = 0;
        while (i < values.size() && isWhitespace(values.get(i))) i++;
        return i;
    }

    /**
     * ブロックの中身を宣言と入れ子の規則に分ける（CSS Syntax §5.4.4 と CSS Nesting §3）。
     *
     * {@code ;} までに波括弧のブロックが現れたらその項目は入れ子の規則、現れなければ宣言。
     * {@code --x: { … }} のようにカスタムプロパティの値に波括弧が入る宣言は、名前と {@code :} で先に判定する。
     */
    public static List<Item> parseBlockContents(List<ComponentValue> body) {
        List<Item> out = new ArrayList<>();
        int i = 0;
        while (i < body.size()) {
            ComponentValue v = body.get(i);
            if (isWhitespace(v) || isToken(v, Type.SEMICOLON)) {
                i++;
                continue;
            }
            if (v instanceof Preserved p && p.token().type() == Type.AT_KEYWORD) {
                int[] cursor = {i};
                out.add(new Item(null, consumeAtRule(body, cursor)));
                i = cursor[0];
                continue;
            }
            int end = i;
            boolean customProperty = startsCustomProperty(body, i);
            Block ruleBlock = null;
            while (end < body.size() && !isToken(body.get(end), Type.SEMICOLON)) {
                if (!customProperty && body.get(end) instanceof Block b && b.open() == Type.LEFT_BRACE) {
                    ruleBlock = b;
                    break;
                }
                end++;
            }
            if (ruleBlock != null) {
                out.add(new Item(null, new Rule(null, new ArrayList<>(body.subList(i, end)), ruleBlock.body())));
                i = end + 1;
            } else {
                Declaration declaration = parseDeclaration(body.subList(i, end));
                if (declaration != null) out.add(new Item(declaration, null));
                i = end + 1;
            }
        }
        return out;
    }

    private static boolean startsCustomProperty(List<ComponentValue> body, int i) {
        if (i >= body.size() || !(body.get(i) instanceof Preserved p) || p.token().type() != Type.IDENT || !p.token().value().startsWith("--")) {
            return false;
        }
        int j = i + 1;
        while (j < body.size() && isWhitespace(body.get(j))) j++;
        return j < body.size() && isToken(body.get(j), Type.COLON);
    }

    /** {@code name : value [!important]}。名前と {@code :} が無い、カスタムプロパティでないのに値が空のときは null（宣言ごと捨てる）。 */
    public static Declaration parseDeclaration(List<ComponentValue> tokens) {
        List<ComponentValue> trimmed = trim(tokens);
        if (trimmed.isEmpty() || !(trimmed.getFirst() instanceof Preserved first)
                || first.token().type() != Type.IDENT) {
            return null;
        }
        int i = 1;
        while (i < trimmed.size() && isWhitespace(trimmed.get(i))) i++;
        if (i >= trimmed.size() || !isToken(trimmed.get(i), Type.COLON)) return null;

        List<ComponentValue> value = new ArrayList<>(trimmed.subList(i + 1, trimmed.size()));
        boolean important = stripImportant(value);
        String name = first.token().value();
        boolean custom = name.startsWith("--");
        if (!custom) name = name.toLowerCase(Locale.ROOT);
        List<ComponentValue> trimmedValue = trim(value);
        // 空の値は、カスタムプロパティでは有効な空のトークン列（未定義ではなく、var() のフォールバックを使わない。
        // CSS Syntax 3 §5.4.6・CSS Variables 1 §2。BX-317A まで捨てていた）
        if (trimmedValue.isEmpty() && !custom || ParsedValue.hasBadTokens(trimmedValue, true)) return null; // 壊れた字句は var() の中でも無効
        return new Declaration(name, new ArrayList<>(trimmedValue), important);
    }

    /** 末尾の {@code ! important}（間の空白可）を value から取り除く。取り除いたら true。 */
    private static boolean stripImportant(List<ComponentValue> value) {
        int end = value.size();
        while (end > 0 && isWhitespace(value.get(end - 1))) end--;
        if (end == 0 || !(value.get(end - 1) instanceof Preserved last) || !last.token().isIdent("important")) {
            return false;
        }
        int bang = end - 2;
        while (bang >= 0 && isWhitespace(value.get(bang))) bang--;
        if (bang < 0 || !(value.get(bang) instanceof Preserved b) || !b.token().isDelim('!')) return false;
        while (value.size() > bang) value.removeLast();
        return true;
    }

    /** {@code style} 属性のようにブロックの中身だけのテキストを宣言の列にする（入れ子の規則は無視）。 */
    public static List<Declaration> parseDeclarationList(String source) {
        List<Declaration> out = new ArrayList<>();
        for (Item item : parseBlockContents(parseComponentValues(source))) {
            if (item.declaration() != null) out.add(item.declaration());
        }
        return out;
    }

    /** ASCII の英字か（単位・関数名の字句。CSS の数値と単位の切り出しが共有する。BX-357）。 */
    public static boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }
}
