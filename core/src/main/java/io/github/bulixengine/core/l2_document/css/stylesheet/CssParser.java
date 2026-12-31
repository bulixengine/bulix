package io.github.bulixengine.core.l2_document.css.stylesheet;

import io.github.bulixengine.core.l2_document.css.property_grammar.DeclarationCheck;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyIds;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.at_rule_types.KeyframeBlock;
import io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes;
import io.github.bulixengine.core.l2_document.css.at_rule_types.PositionTryRule;
import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.core.l2_document.css.selector_matching.Selector;
import io.github.bulixengine.core.l2_document.css.selector_matching.SelectorParser;
import io.github.bulixengine.core.l2_document.css.stylesheet.declaration_block.CompiledDeclarations;
import io.github.bulixengine.core.l2_document.css.stylesheet.named_definitions.Condition;
import io.github.bulixengine.core.l2_document.css.stylesheet.named_definitions.CounterStyle;
import io.github.bulixengine.core.l2_document.css.stylesheet.named_definitions.CounterStyles;
import io.github.bulixengine.core.l2_document.css.stylesheet.named_definitions.CustomPropertyRegistration;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssNames;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssProperty;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Declaration;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Item;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Type;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet.ContainerQuery;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet.StyleRule;
import io.github.bulixengine.core.l2_document.css.keyword_types.EasingFunction;

import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.Substitutions;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.Easings;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * CSS の字句から {@link ParsedSheet}（1 枚を解析した結果）を作る入口。文書のシート {@link StyleSheet} は {@link SheetAssembly} が組む。
 *
 * 実際の処理は {@link CssSyntax}（トークン → コンポーネント値 → 規則・宣言）→ {@link CssRuleParser}（積み上げ）→
 * {@link SelectorParser}（セレクタ）に分かれていて、このクラスはその組み立てだけを行う。
 */
public final class CssParser {

    private CssParser() {}

    /**
     * CSS 1 枚を解析する。
     *
     * @param name 頁から見た CSS の名前（{@code <link>} の {@code href}・{@code @import} の名前）。中の名前はここから数える。{@code <style>} と
     *             Java からの CSS は null（頁から数える）
     */
    public static ParsedSheet sheet(String css, @Nullable String name, CascadeOrigin origin) {
        ParsedSheet sheet = new ParsedSheet(origin, name);
        if (css != null && !css.isEmpty()) CssRuleParser.parseStylesheet(css, new CssRuleParser.Context(sheet));
        return sheet;
    }

    /** 1 枚だけの作者スタイルシートとしてパースする（{@code @import} は読まない）。 */
    public static StyleSheet parse(String css, int rootW) {
        return parse(css, rootW, CascadeOrigin.AUTHOR);
    }

    public static StyleSheet parse(String css, int rootW, CascadeOrigin origin) {
        return parse(css, MediaEnvironment.of(rootW, 0), origin);
    }

    /**
     * {@code @media} の評価に使う環境を指定してパースする（{@code @import} は読まない）。
     * {@code @media} の条件は規則に付けて残し、ビューポートが変わったときは
     * {@link StyleSheet#updateMediaEnvironment} が条件だけを評価し直す（CSS を読み直さない）。
     */
    public static StyleSheet parse(String css, MediaEnvironment env, CascadeOrigin origin) {
        return new SheetAssembly(env, null).add(sheet(css, null, origin), null, origin == CascadeOrigin.AUTHOR ? 0 : -1).build();
    }

    /**
     * 互換のための薄い窓口。切り出し・分割は {@link CssSyntax} のトークンの上で行い、
     * 文字列リテラル・{@code url()}・コメントの扱いは仕様どおり（各所で数え直さない）。
     */
    public static final class CssTokenizer {

        private CssTokenizer() {}

        /**
         * 1 つの波括弧ブロック。
         * prelude は波括弧の前の部分（セレクタリスト、または @media などのアットルール）、
         * body は波括弧の中身（ネストしたブロックを含み得る生テキスト）。
         * 波括弧を持たない文のアットルール（{@code @import ...;}）は body が null。
         */
        public record Block(String prelude, String body) {

            /** @media などのアットルールなら true。 */
            public boolean isAtRule() {
                return prelude.startsWith("@");
            }
        }

        /**
         * トップレベルのブロック列に切り出す。波括弧を伴わないアットルールは {@code @import} だけを
         * 文として残し（body が null の {@link Block}）、{@code @charset} などは捨てる。
         */
        public static List<Block> tokenize(String css) {
            List<Block> blocks = new ArrayList<>();
            if (css == null || css.isEmpty()) return blocks;
            for (CssSyntax.Rule rule : CssSyntax.parseRuleList(css)) {
                if (rule.isAtRule()) {
                    String prelude = "@" + rule.atName();
                    String params = rule.preludeText();
                    if (!params.isEmpty()) prelude += " " + params;
                    if (!rule.hasBlock()) {
                        if (rule.atName().equalsIgnoreCase("import")) blocks.add(new Block(prelude, null));
                        continue;
                    }
                    blocks.add(new Block(prelude, CssSyntax.serialize(rule.block())));
                } else {
                    blocks.add(new Block(rule.preludeText(), CssSyntax.serialize(rule.block())));
                }
            }
            return blocks;
        }

        /**
         * セレクタリストをカンマで分割する。
         * :not(a, b) や [title=","] の中のカンマでは分割しない。
         */
        public static List<String> splitSelectorList(String selectors) {
            List<String> out = new ArrayList<>();
            for (String s : splitTopLevel(selectors, ',')) {
                String t = s.trim();
                if (!t.isEmpty()) out.add(t);
            }
            return out;
        }

        /**
         * 文字列・丸括弧・角括弧・波括弧の外側にある {@code sep}（{@code ,} {@code ;} {@code :} のいずれか）でのみ分割する。
         * 区切り文字自体は結果に含まれず、各要素の前後の空白は除く。
         */
        public static List<String> splitTopLevel(String s, char sep) {
            List<String> out = new ArrayList<>();
            if (s == null || s.isEmpty()) return out;
            Type separator = switch (sep) {
                case ',' -> Type.COMMA;
                case ';' -> Type.SEMICOLON;
                case ':' -> Type.COLON;
                default -> throw new IllegalArgumentException("区切りは , ; : のいずれか: " + sep);
            };
            for (List<ComponentValue> part : CssSyntax.split(CssSyntax.parseComponentValues(s), separator)) {
                out.add(CssSyntax.serialize(part));
            }
            return out;
        }
    }

    /**
     * {@link CssSyntax} の規則・宣言を {@link ParsedSheet} に積み上げるパーサ。
     *
     * 入れ子（CSS ネスト）・{@code @layer}・{@code @container}・{@code @media} / {@code @supports} の入れ子・
     * {@code @property}・型付きの {@code @keyframes} を扱う。条件付き規則は、中の規則に条件を付けて平らに積む。
     */
    public static final class CssRuleParser {

        /** @media / @supports / @import のネストが異常に深い CSS で再帰が暴走しないための上限。 */
        private static final int MAX_AT_RULE_DEPTH = 16;

        private CssRuleParser() {}

        /**
         * 規則を積むときの文脈。外側のアットルールから引き継ぐ条件と、入れ子の親のセレクタ。
         *
         * @param layer      {@code @layer} の道筋（層に入っていなければ空）
         * @param media      外側の {@code @media} の条件（外側から順）
         * @param containers 外側の {@code @container} の条件（外側から順）
         * @param parents    入れ子の親の規則のセレクタ（{@code &} の指す先）。最上位は null
         * @param rootSelectors 外側の {@code @scope (<根>)} の根（{@code :where(<根>)} の 1 本。{@code :scope} の指す先）。無ければ null
         * @param scopeLimit {@code @scope (...) to (<下限>)} の下限（根の直下の規則の主語から外す対象）。無ければ null
         * @param starting   {@code @starting-style} の中か（BX-318B）
         */
        private record Scope(List<String> layer, List<Condition<MediaEnvironment>> media, List<ContainerQuery> containers,
                             List<Selector> parents, List<Selector> rootSelectors,
                             List<Selector> scopeLimit, boolean starting) {

            static Scope root() {
                return new Scope(List.of(), List.of(), List.of(), null, null, null, false);
            }

            Scope inLayer(List<String> path) {
                return new Scope(path, media, containers, parents, rootSelectors, scopeLimit, starting);
            }

            Scope withMedia(String condition) {
                List<Condition<MediaEnvironment>> next = new ArrayList<>(media);
                next.add(AtRuleProcessor.mediaQuery(condition));
                return new Scope(layer, List.copyOf(next), containers, parents, rootSelectors, scopeLimit, starting);
            }

            Scope withContainer(ContainerQuery query) {
                List<ContainerQuery> next = new ArrayList<>(containers);
                next.add(query);
                return new Scope(layer, media, List.copyOf(next), parents, rootSelectors, scopeLimit, starting);
            }

            /** 入れ子の規則の中。{@code &} は親の規則になるので、根からの下限はこの規則の親がすでに持っている。 */
            Scope nestedIn(List<Selector> selectors) {
                return new Scope(layer, media, containers, selectors, rootSelectors,
                        selectors == rootSelectors ? scopeLimit : null, starting);
            }

            Scope inScope(List<Selector> rootSelectors, List<Selector> limit) {
                return new Scope(layer, media, containers, rootSelectors, rootSelectors, limit, starting);
            }

            /** セレクタの解析に渡す文脈（{@code &}・{@code :scope}・下限）。最上位は null。 */
            SelectorParser.Nesting nesting() {
                return parents == null ? null : new SelectorParser.Nesting(parents, rootSelectors, scopeLimit);
            }

            Scope inStartingStyle() {
                return new Scope(layer, media, containers, parents, rootSelectors, scopeLimit, true);
            }
        }

        /** パースの間だけ要る物: 読み込み先と、前の {@code @import} の後に名前の出た層。 */
        private record Context(ParsedSheet sheet, List<List<String>> declared) {
            Context(ParsedSheet sheet) {
                this(sheet, new ArrayList<>(0));
            }

            CascadeOrigin origin() { return sheet.origin; }
        }

        private static void parseStylesheet(String css, Context ctx) {
            Scope scope = Scope.root();
            // @import は、@charset と @layer の文を除く文法に合ったほかの規則より前にあるときだけ有効（CSS Cascade 5 §3）。文法に合わない規則は
            // 無かった物として扱い、後ろの @import を止めない（BX-409。以前は、読めない規則が 1 つあると後ろの @import を全て捨てた）
            boolean importsAllowed = true;
            for (CssSyntax.Rule rule : CssSyntax.parseRuleList(css)) {
                if (!rule.isAtRule()) {
                    if (handleStyleRule(rule, ctx, scope, 0)) importsAllowed = false;
                    continue;
                }
                String name = rule.atName().toLowerCase(Locale.ROOT);
                if (name.equals("import")) {
                    if (importsAllowed) handleImport(rule, ctx);
                } else if (name.equals("charset")) {
                    continue;
                } else if (name.equals("layer") && !rule.hasBlock()) {
                    declareLayers(rule, ctx, scope);
                } else if (handleAtRule(rule, ctx, scope, 0)) {
                    importsAllowed = false;
                }
            }
        }

        /** 条件付きアットルールの中身。最上位の文脈なら規則の列、入れ子の文脈なら宣言と入れ子の規則の列。 */
        private static void parseConditionalBody(List<ComponentValue> body, Context ctx, Scope scope, int depth) {
            if (depth > MAX_AT_RULE_DEPTH) return;
            if (scope.parents() == null) {
                for (CssSyntax.Rule rule : CssSyntax.parseRuleList(body, false)) {
                    if (rule.isAtRule()) handleAtRule(rule, ctx, scope, depth);
                    else handleStyleRule(rule, ctx, scope, depth);
                }
            } else {
                parseStyleBlock(CssSyntax.parseBlockContents(body), scope.parents(), ctx, scope, depth);
            }
        }

        // ---- @import

        /**
         * {@code @import <url> [layer | layer(<name>)]? [supports(<condition>)]? <media-query-list>?;}。
         * 読む先は {@link SheetAssembly} が聞き、@import を書いた位置に、同じオリジンの規則として入れる。層を指定すればその層に入り、
         * {@code supports()} が偽なら読まない。メディアクエリは規則に付けて残す（ビューポートが変わっても読み直さない）。
         */
        private static void handleImport(CssSyntax.Rule rule, Context ctx) {
            List<ComponentValue> prelude = CssSyntax.trim(rule.prelude());
            if (prelude.isEmpty()) return;

            String url = importUrl(prelude.getFirst());
            if (url == null) return;
            List<ComponentValue> rest = CssSyntax.trim(prelude.subList(1, prelude.size()));

            List<List<String>> before = List.copyOf(ctx.declared());
            List<String> layer = List.of();
            int i = 0;
            if (i < rest.size() && isIdent(rest.get(i), "layer")) {
                layer = appendLayer(ctx, layer, List.of(ctx.sheet().layers.newAnonymousName()));
                i++;
            } else if (i < rest.size() && rest.get(i) instanceof CssSyntax.Function f && f.is("layer")) {
                List<String> path = layerPath(f.args());
                if (path == null) return;
                layer = appendLayer(ctx, layer, path);
                i++;
            }
            while (i < rest.size() && CssSyntax.isWhitespace(rest.get(i))) i++;
            if (i < rest.size() && rest.get(i) instanceof CssSyntax.Function f && f.is("supports")) {
                if (!evaluateImportSupports(f)) return;
                i++;
            }
            String media = CssSyntax.serialize(CssSyntax.trim(rest.subList(Math.min(i, rest.size()), rest.size())));
            ctx.declared().clear();
            ctx.sheet().imports.add(new ParsedSheet.Import(before, CssNames.resolve(ctx.sheet().base, url), layer,
                    media.isEmpty() ? List.of() : List.of(AtRuleProcessor.mediaQuery(media))));
        }

        private static String importUrl(ComponentValue first) {
            if (first instanceof CssSyntax.Function f && f.is("url")) {
                List<ComponentValue> args = CssSyntax.trim(f.args());
                Token t = CssSyntax.soleToken(args);
                return t != null && t.type() == Type.STRING ? t.value() : null;
            }
            Token t = CssSyntax.tokenOf(first);
            if (t == null) return null;
            return t.type() == Type.STRING || t.type() == Type.URL ? t.value() : null;
        }

        /** {@code supports(display: grid)} は宣言の形、{@code supports(not (display: grid))} は条件の形。 */
        private static boolean evaluateImportSupports(CssSyntax.Function f) {
            String text = CssSyntax.serialize(f.args()).trim();
            boolean declaration = false;
            for (ComponentValue v : f.args()) {
                if (CssSyntax.isToken(v, Type.COLON)) {
                    declaration = true;
                    break;
                }
            }
            return AtRuleProcessor.evaluateSupports(declaration ? "(" + text + ")" : text);
        }

        private static boolean isIdent(ComponentValue v, String name) {
            Token t = CssSyntax.tokenOf(v);
            return t != null && t.isIdent(name);
        }

        // ---- @layer

        /** {@code @layer a, b.c;}。名前を登録して順を決めるだけで、規則は生まない。 */
        private static void declareLayers(CssSyntax.Rule rule, Context ctx, Scope scope) {
            for (List<ComponentValue> name : CssSyntax.split(rule.prelude(), Type.COMMA)) {
                List<String> path = layerPath(name);
                if (path != null) appendLayer(ctx, scope.layer(), path);
            }
        }

        /** {@code a.b} のような層の名前を道筋にする。名前でなければ null。 */
        private static List<String> layerPath(List<ComponentValue> name) {
            List<String> path = new ArrayList<>();
            boolean expectIdent = true;
            for (ComponentValue v : CssSyntax.trim(name)) {
                Token t = CssSyntax.tokenOf(v);
                if (t == null) return null;
                if (expectIdent) {
                    if (t.type() != Type.IDENT) return null;
                    path.add(t.value());
                } else if (!t.isDelim('.')) {
                    return null;
                }
                expectIdent = !expectIdent;
            }
            return path.isEmpty() || expectIdent ? null : path;
        }

        /** 現在の層の下に道筋を足した完全な道筋を登録して返す。 */
        private static List<String> appendLayer(Context ctx, List<String> base, List<String> path) {
            List<String> full = new ArrayList<>(base);
            full.addAll(path);
            List<String> immutable = List.copyOf(full);
            ctx.sheet().layers.declare(immutable);
            ctx.declared().add(immutable);
            return immutable;
        }

        // ---- アットルール

        /** アットルールを読む。文法に合った規則なら true（使わない規則・条件が偽の規則も。後ろの {@code @import} を止める）。 */
        private static boolean handleAtRule(CssSyntax.Rule rule, Context ctx, Scope scope, int depth) {
            String name = rule.atName().toLowerCase(Locale.ROOT);
            if (name.equals("namespace")) return !rule.hasBlock() && !CssSyntax.trim(rule.prelude()).isEmpty();
            if (!rule.hasBlock()) return false;
            switch (name) {
                case "media" -> {
                    String condition = rule.preludeText();
                    parseConditionalBody(rule.block(), ctx, condition.isEmpty() ? scope : scope.withMedia(condition), depth + 1);
                    return true;
                }
                case "supports" -> {
                    String condition = rule.preludeText();
                    if (!AtRuleProcessor.evaluateSupports(condition)) return condition.indexOf('(') >= 0; // 括弧の無い条件は文法に合わない
                    parseConditionalBody(rule.block(), ctx, scope, depth + 1);
                    return true;
                }
                case "layer" -> {
                    return handleLayerBlock(rule, ctx, scope, depth);
                }
                case "container" -> {
                    ContainerQuery query = containerQuery(rule);
                    if (query == null) return false;
                    parseConditionalBody(rule.block(), ctx, scope.withContainer(query), depth + 1);
                    return true;
                }
                case "scope" -> {
                    return handleScope(rule, ctx, scope, depth);
                }
                case "starting-style" -> {
                    // 中の規則は前のスタイルの無い要素の遷移の始まりにだけ掛かる（CSS Transitions 2 §3.2。BX-318B）
                    parseConditionalBody(rule.block(), ctx, scope.inStartingStyle(), depth + 1);
                    return true;
                }
                case "keyframes", "-webkit-keyframes" -> {
                    return collectKeyframes(rule, ctx.sheet());
                }
                case "property" -> {
                    return registerProperty(rule, ctx.sheet());
                }
                case "counter-style" -> {
                    return collectCounterStyle(rule, ctx.sheet());
                }
                case "position-try" -> {
                    return collectPositionTry(rule, ctx.sheet());
                }
                case "font-face" -> {
                    // 登録は文脈の HostServices#fontFaceRules が受け取る（組むときの環境で @media の条件が真のものだけ。CSS Conditional 3 §2。
                    // @supports は偽なら中を読まない）
                    if (!CssSyntax.trim(rule.prelude()).isEmpty()) return false;
                    ctx.sheet().fontFaces.add(new ParsedSheet.FontFace(
                            "@font-face{" + CssSyntax.serialize(CssNames.rebase(ctx.sheet().base, rule.block())) + "}", scope.media()));
                    return true;
                }
                // 使わないが、文法に合った規則。ほかの名前は知らない規則で、無かった物として扱う
                case "page", "font-feature-values", "font-palette-values", "view-transition" -> {
                    return true;
                }
                default -> {
                    return false;
                }
            }
        }

        // ---- @scope

        /**
         * {@code @scope (<根>) [to (<下限>)] { ... }}。中のセレクタは根の子孫だけに当たり（詳細度は 0）、
         * 下限の要素とその子孫は主語から外れる。{@code :scope} は根を指し（詳細度は擬似クラス 1 つ）、{@code &} は根を指す
         * {@code :where(:scope)}（詳細度 0）、規則の外に書いた宣言は根に当たる。規則は根のセレクタを持ち、カスケードは詳細度の後・
         * 出現順の前に根からの近さで比べる（{@code StyleResolver}。CSS Cascade 6 §2.5・§6.6。BX-318B）。
         * LIMITATION: 根を省く形（{@code <style>} の親が根）は未対応。近さは主語から最も近い根で数え、下限が間に挟まる根も数える。
         */
        private static boolean handleScope(CssSyntax.Rule rule, Context ctx, Scope scope, int depth) {
            String prelude = rule.preludeText().trim();
            if (prelude.isEmpty()) return true;
            if (!prelude.startsWith("(")) return false;
            int close = matchingParen(prelude, 0);
            if (close < 0) return false;
            String rootText = prelude.substring(1, close).trim();
            String rest = prelude.substring(close + 1).trim();
            String limitText = null;
            if (!rest.isEmpty()) {
                if (!rest.regionMatches(true, 0, "to", 0, 2)) return false;
                String tail = rest.substring(2).trim();
                if (!tail.startsWith("(")) return false;
                int end = matchingParen(tail, 0);
                if (end != tail.length() - 1) return false;
                limitText = tail.substring(1, end).trim();
            }
            if (rootText.isEmpty()) return false;
            // 根の指す要素が 1 つでも書けないセレクタなら規則ごと捨てる（寛容でないリスト）。根は詳細度 0（:where(<根>)）
            List<Selector> roots = SelectorParser.parseList(rootText);
            if (roots == null) return false;
            Selector rootSelector = SelectorParser.where(roots);
            List<Selector> limit = null;
            if (limitText != null) {
                if (limitText.isEmpty()) return false;
                limit = new ArrayList<>();
                for (String item : CssRuleParser.splitList(limitText)) {
                    // 根から見て下限の要素（その子孫も）。根と下限の間にある要素は、根のスコープに入らない
                    for (String shape : new String[]{item, item + " *"}) {
                        Selector s = SelectorParser.parse(rootSelector.text() + " " + shape, ctx.origin(), false);
                        if (!s.isValid()) return false;
                        limit.add(s);
                    }
                }
            }
            parseConditionalBody(rule.block(), ctx, scope.inScope(List.of(rootSelector), limit), depth + 1);
            return true;
        }

        private static List<String> splitList(String text) {
            return CssTokenizer.splitSelectorList(text);
        }

        /** {@code text[open]} の丸括弧に対応する閉じ括弧の位置。文字列の中は数えない。無ければ -1。 */
        private static int matchingParen(String text, int open) {
            int depth = 0;
            char quote = 0;
            for (int i = open; i < text.length(); i++) {
                char c = text.charAt(i);
                if (quote != 0) {
                    if (c == '\\') i++;
                    else if (c == quote) quote = 0;
                    continue;
                }
                if (c == '"' || c == '\'') quote = c;
                else if (c == '(') depth++;
                else if (c == ')' && --depth == 0) return i;
            }
            return -1;
        }

        private static boolean handleLayerBlock(CssSyntax.Rule rule, Context ctx, Scope scope, int depth) {
            List<String> path;
            if (CssSyntax.trim(rule.prelude()).isEmpty()) {
                path = List.of(ctx.sheet().layers.newAnonymousName());
            } else {
                path = layerPath(rule.prelude());
                if (path == null) return false;
            }
            parseConditionalBody(rule.block(), ctx, scope.inLayer(appendLayer(ctx, scope.layer(), path)), depth + 1);
            return true;
        }

        /** {@code @container [name]? <condition>}。名前は条件の前の識別子（{@code not} / {@code and} / {@code or} を除く）。 */
        private static ContainerQuery containerQuery(CssSyntax.Rule rule) {
            List<ComponentValue> prelude = CssSyntax.trim(rule.prelude());
            if (prelude.isEmpty()) return null;
            String name = "";
            int from = 0;
            Token first = CssSyntax.tokenOf(prelude.getFirst());
            if (first != null && first.type() == Type.IDENT) {
                String word = first.value().toLowerCase(Locale.ROOT);
                if (!word.equals("not") && !word.equals("and") && !word.equals("or")) {
                    name = first.value();
                    from = 1;
                }
            }
            String condition = CssSyntax.serialize(CssSyntax.trim(prelude.subList(from, prelude.size())));
            return condition.isEmpty() ? null : ContainerQuery.of(name, condition);
        }

        // ---- @keyframes

        /**
         * {@code @keyframes} を型付きのブロック列にする。キーフレームのセレクタは {@code from} / {@code to} /
         * 0〜100 の割合（カンマで複数）。読めないセレクタのブロックは捨てる。{@code !important} の宣言と、
         * {@code animation-timing-function}（段から次の段までの緩急。BX-323B）以外の {@code animation-*} は無効（CSS Animations 1 §4.2）。文法に合わない値の宣言も捨てる（BX-325 ③。以前は確かめずに持ち、補間で
         * 壊れた値を描いた）。
         */
        private static boolean collectKeyframes(CssSyntax.Rule rule, ParsedSheet sheet) {
            List<ComponentValue> prelude = CssSyntax.trim(rule.prelude());
            if (prelude.size() != 1) return false;
            Token nameToken = CssSyntax.tokenOf(prelude.getFirst());
            if (nameToken == null || (nameToken.type() != Type.IDENT && nameToken.type() != Type.STRING)) return false;
            String name = nameToken.value();

            List<KeyframeBlock> blocks = new ArrayList<>();
            for (CssSyntax.Rule step : CssSyntax.parseRuleList(rule.block(), false)) {
                if (step.isAtRule()) continue;
                List<Float> stops = keyframeStops(step.prelude());
                if (stops == null) continue;
                Map<String, String> declarations = new LinkedHashMap<>();
                EasingFunction easing = null;
                for (Item item : CssSyntax.parseBlockContents(step.block())) {
                    Declaration d = item.declaration();
                    if (d == null || d.important()) continue;
                    String property = d.name().toLowerCase(Locale.ROOT);
                    boolean ofStep = property.equals(CssProperty.ANIMATION_TIMING_FUNCTION);
                    if (!ofStep && property.startsWith("animation")) continue;
                    ParsedValue value = ParsedValue.of(d.value());
                    if (!DeclarationCheck.accepts(property, value)) continue;
                    if (ofStep) { // 段から次の段までの緩急（CSS Animations 1 §4.3。列なら最初の値）。var() は名指した要素が解く（NamedRules）
                        declarations.remove(property);
                        easing = null;
                        if (Substitutions.resolvable(value.text())) declarations.put(property, value.text());
                        else easing = Easings.of(CssSyntax.split(value.values(), Type.COMMA).getFirst());
                        continue;
                    }
                    declarations.remove(d.name());
                    declarations.put(d.name(), value.text());
                }
                // 描画の側のチャネルの値は段ごとに 1 度だけ型付きで読み、同じ宣言の複数のセレクタは読んだ値を共有する（BX-329 ③）
                KeyframeBlock typed = KeyframeBlock.of(stops.getFirst(), easing, java.util.Collections.unmodifiableMap(new LinkedHashMap<>(declarations)));
                for (float stop : stops) blocks.add(typed.at(stop));
            }
            sheet.keyframes.put(name, new Keyframes(name, List.copyOf(blocks)));
            return true;
        }

        private static List<Float> keyframeStops(List<ComponentValue> prelude) {
            List<Float> out = new ArrayList<>();
            for (List<ComponentValue> stop : CssSyntax.split(prelude, Type.COMMA)) {
                if (stop.size() != 1) return null;
                Token t = CssSyntax.tokenOf(stop.getFirst());
                if (t == null) return null;
                if (t.type() == Type.IDENT && t.isIdent("from")) {
                    out.add(0f);
                } else if (t.type() == Type.IDENT && t.isIdent("to")) {
                    out.add(100f);
                } else if (t.type() == Type.PERCENTAGE && t.number() >= 0 && t.number() <= 100) {
                    out.add((float) t.number());
                } else {
                    return null;
                }
            }
            return out.isEmpty() ? null : out;
        }

        // ---- @counter-style

        /**
         * {@code @counter-style <name> { ... }} を読む（CSS Counter Styles 3 §3）。
         * 名前は大文字小文字を区別する（{@code <custom-ident>}）。予約名・読めない宣言は規則ごと無効。
         */
        private static boolean collectCounterStyle(CssSyntax.Rule rule, ParsedSheet sheet) {
            List<ComponentValue> prelude = CssSyntax.trim(rule.prelude());
            if (prelude.size() != 1) return false;
            Token nameToken = CssSyntax.tokenOf(prelude.getFirst());
            if (nameToken == null || nameToken.type() != Type.IDENT) return false;
            String name = nameToken.value();
            if (CounterStyles.isReservedName(name)) return false;

            List<Declaration> declarations = new ArrayList<>();
            for (Item item : CssSyntax.parseBlockContents(rule.block())) {
                Declaration declaration = item.declaration();
                // 記述子に !important は無い（付いた宣言は無効）
                if (declaration != null && !declaration.important()) declarations.add(declaration);
            }
            CounterStyle style = CounterStyle.fromDeclarations(name, declarations);
            // 無効な規則は無視する（同じ名前の先の定義は残る）
            if (style != null) sheet.counterStyles.put(name, style);
            return true;
        }

        // ---- @property

        private static boolean registerProperty(CssSyntax.Rule rule, ParsedSheet sheet) {
            List<ComponentValue> prelude = CssSyntax.trim(rule.prelude());
            if (prelude.size() != 1) return false;
            Token nameToken = CssSyntax.tokenOf(prelude.getFirst());
            if (nameToken == null || nameToken.type() != Type.IDENT) return false;

            Map<String, String> descriptors = new LinkedHashMap<>();
            for (Item item : CssSyntax.parseBlockContents(rule.block())) {
                if (item.declaration() != null) {
                    descriptors.put(item.declaration().name().toLowerCase(Locale.ROOT), item.declaration().valueText());
                }
            }
            CustomPropertyRegistration registration =
                    CustomPropertyRegistration.fromDescriptors(nameToken.value(), descriptors);
            // 無効な @property は無視する（先に登録されたものは残る）。同じ名前は後のものが勝つ
            if (registration == null) return false;
            sheet.registeredProperties.put(registration.name(), registration);
            return true;
        }

        // ---- @position-try

        /**
         * {@code @position-try <dashed-ident> { ... }} を読む（CSS Anchor Positioning 1 §6.1）。
         * {@code !important} と対象外のプロパティ（inset / margin / sizing / self-alignment / position-anchor / position-area 以外）は捨てる。
         */
        private static boolean collectPositionTry(CssSyntax.Rule rule, ParsedSheet sheet) {
            List<ComponentValue> prelude = CssSyntax.trim(rule.prelude());
            if (prelude.size() != 1) return false;
            Token nameToken = CssSyntax.tokenOf(prelude.getFirst());
            if (nameToken == null || nameToken.type() != Type.IDENT || !nameToken.value().startsWith("--")) return false;
            String name = nameToken.value();

            Map<String, String> declarations = new LinkedHashMap<>();
            for (Item item : CssSyntax.parseBlockContents(rule.block())) {
                Declaration d = item.declaration();
                if (d == null || d.important()) continue;
                putPositionTryDecl(d.name().toLowerCase(Locale.ROOT), ParsedValue.of(d.value()), declarations);
            }
            sheet.positionTryRules.put(name, new PositionTryRule(name, declarations));
            return true;
        }

        /**
         * {@code @position-try} の宣言 1 つ。使えるのは位置を試すプロパティ（{@link #positionTryProperty}）だけで、文法に合わない値は捨て、
         * ショートハンドは宣言の表の展開器でロングハンドへ分ける（BX-325 ③。以前は物理の名前を 1 つずつ書き並べ、{@code inset}・{@code margin}・
         * {@code place-self} を専用の写しで分け、値は確かめなかった）。論理の inset・margin・寸法は名前のまま持ち、当てるときに要素の向きで
         * 物理へ写す（{@code AnchorTry}。BX-318A）。
         */
        static void putPositionTryDecl(String prop, ParsedValue val, Map<String, String> out) {
            if (!positionTryProperty(prop) || !DeclarationCheck.accepts(prop, val)) return;
            PropertyRegistry.Property p = PropertyRegistry.get(prop);
            if (p == null) return;
            if (!p.isShorthand()) {
                out.put(prop, val.text());
                return;
            }
            if (p.expander() == null) return;
            if (Substitutions.resolvable(val.text())) { // 名指した要素が var() を解いてから分ける（PositionTryRule#computed）
                out.put(prop, val.text());
                return;
            }
            for (Map.Entry<String, ParsedValue> e : p.expander().apply(val).entrySet()) {
                if (positionTryProperty(e.getKey()) && e.getValue() != null) out.put(e.getKey(), e.getValue().text());
            }
        }

        /**
         * {@code @position-try} で使えるプロパティか（CSS Anchor Positioning 1 §5.1 の群: inset・margin・寸法・自分の揃え・
         * {@code position-anchor}・{@code position-area}。物理と論理、ロングハンドとショートハンド）。
         */
        public static boolean positionTryProperty(String prop) {
            if (prop.equals("position-anchor") || prop.equals("position-area")) return true;
            if (prop.equals("align-self") || prop.equals("justify-self") || prop.equals("place-self")) return true;
            if (prop.equals("inset") || prop.startsWith("inset-") || prop.equals("margin") || prop.startsWith("margin-")) {
                return PropertyIds.of(prop) >= 0 && !prop.equals("margin-trim");
            }
            return switch (prop) {
                case "top", "right", "bottom", "left", "width", "height", "min-width", "max-width", "min-height", "max-height",
                     "inline-size", "block-size", "min-inline-size", "max-inline-size", "min-block-size", "max-block-size" -> true;
                default -> false;
            };
        }

        // ---- スタイル規則

        /** スタイル規則を読む。文法に合った規則なら true。 */
        private static boolean handleStyleRule(CssSyntax.Rule rule, Context ctx, Scope scope, int depth) {
            if (depth > MAX_AT_RULE_DEPTH || !rule.hasBlock()) return false;

            // セレクタリストに無効なセレクタが 1 つでもあれば規則全体を捨てる（Selectors 4 §3.1）。
            // 何が壊れていたか: 以前は未知の擬似クラスを読み飛ばしたので、規則が全要素に掛かっていた。BX-312A までは前置きを文字列に戻してから
            // 読み直し、@scope の :scope を正規表現で置き換えていた（コメントが空白になり a/**/.b を子孫結合子と読んだ）
            List<Selector> selectors = new ArrayList<>();
            SelectorParser.Nesting nesting = scope.nesting();
            for (List<ComponentValue> part : CssSyntax.split(rule.prelude(), Type.COMMA)) {
                Selector parsed = SelectorParser.parseRule(part, ctx.origin(), false, nesting);
                if (!parsed.isValid()) return false;
                selectors.add(parsed);
            }

            parseStyleBlock(CssSyntax.parseBlockContents(rule.block()), selectors, ctx, scope, depth);
            return true;
        }

        /**
         * スタイル規則の中身を宣言の塊と入れ子の規則に分けて積む。宣言は、入れ子の規則を挟むたびに
         * 別の規則に分ける（CSS Nesting: 入れ子の規則の後ろに書いた宣言は、その後ろの順になる）。
         */
        private static void parseStyleBlock(List<Item> items, List<Selector> selectors, Context ctx,
                                            Scope scope, int depth) {
            // 宣言は読むときに 1 回だけ確かめて前処理する（BX-327。規則の最初のカスケードで読み直して確かめ直さない）
            String base = ctx.sheet().base;
            CompiledDeclarations.Builder normal = new CompiledDeclarations.Builder(null, base);
            CompiledDeclarations.Builder important = new CompiledDeclarations.Builder(null, base);
            Scope nested = scope.nestedIn(selectors);

            for (Item item : items) {
                if (item.declaration() != null) {
                    Declaration d = item.declaration();
                    (d.important() ? important : normal).declare(d);
                    continue;
                }
                flush(selectors, normal, important, ctx, scope);
                normal = new CompiledDeclarations.Builder(null, base);
                important = new CompiledDeclarations.Builder(null, base);
                CssSyntax.Rule nestedRule = item.rule();
                if (nestedRule.isAtRule()) handleAtRule(nestedRule, ctx, nested, depth + 1);
                else handleStyleRule(nestedRule, ctx, nested, depth + 1);
            }
            flush(selectors, normal, important, ctx, scope);
        }

        /**
         * 通常宣言と {@code !important} 宣言は別の規則として積み、詳細度の重要度の印でカスケードの勝敗を決める。セレクタのリストの規則は
         * 宣言の表と前処理（どちらも不変）を共有する。
         */
        private static void flush(List<Selector> selectors, CompiledDeclarations.Builder normal, CompiledDeclarations.Builder important,
                                  Context ctx, Scope scope) {
            Map<String, String> normalTexts = normal.texts(), importantTexts = important.texts();
            CompiledDeclarations normalCompiled = normal.build(), importantCompiled = important.build();
            for (Selector selector : selectors) {
                if (!normal.isEmpty()) addRule(ctx.sheet().rules, selector, false, normalTexts, normalCompiled, scope);
                if (!important.isEmpty()) addRule(ctx.sheet().rules, selector, true, importantTexts, importantCompiled, scope);
            }
        }

        private static void addRule(List<StyleRule> rules, Selector selector, boolean important,
                                    Map<String, String> properties, CompiledDeclarations compiled, Scope scope) {
            StyleRule rule = new StyleRule(important ? selector.withImportant(true) : selector, properties, compiled);
            rule.layer = scope.layer();
            rule.mediaQueries = scope.media();
            rule.containerQueries = scope.containers();
            rule.scopeRoot = scope.rootSelectors() != null ? scope.rootSelectors().getFirst() : null;
            rule.startingStyle = scope.starting();
            rules.add(rule);
        }
    }

    /**
     * {@code @media} の条件を評価する環境。
     *
     * @param width              ビューポートの幅（px）
     * @param height             ビューポートの高さ（px）。0 は「分からない」
     * @param prefersDark        {@code prefers-color-scheme: dark} を真にするか
     * @param prefersReducedMotion {@code prefers-reduced-motion: reduce} を真にするか
     * @param resolution         デバイスピクセル比（1 CSS px あたりのデバイスピクセル、{@code resolution} の dppx）
     */
    public record MediaEnvironment(int width, int height, boolean prefersDark, boolean prefersReducedMotion, float resolution) {

        /**
         * 幅と高さだけが分かっている環境。色の好みは light、動きの抑制は無し、デバイスピクセル比は 1
         * （どれも CSS で「好みを示していない」ときの値）。
         */
        public static MediaEnvironment of(int width, int height) {
            return new MediaEnvironment(width, height, false, false, 1.0f);
        }

        public MediaEnvironment withSize(int newWidth, int newHeight) {
            return new MediaEnvironment(newWidth, newHeight, prefersDark, prefersReducedMotion, resolution);
        }

        public MediaEnvironment withResolution(float dppx) {
            return new MediaEnvironment(width, height, prefersDark, prefersReducedMotion, dppx);
        }
    }
}
