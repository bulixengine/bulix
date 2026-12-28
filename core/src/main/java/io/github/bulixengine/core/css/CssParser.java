package io.github.bulixengine.core.css;


import io.github.bulixengine.core.css.CssSyntax.ComponentValue;
import io.github.bulixengine.core.css.CssSyntax.Declaration;
import io.github.bulixengine.core.css.CssSyntax.Item;
import io.github.bulixengine.core.css.CssSyntax.Token;
import io.github.bulixengine.core.css.CssSyntax.Type;
import io.github.bulixengine.core.css.StyleSheet.CascadeOrigin;
import io.github.bulixengine.core.css.StyleSheet.ContainerQuery;
import io.github.bulixengine.core.css.StyleSheet.StyleRule;
import io.github.bulixengine.core.css.model.EasingFunction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * CSS テキストから {@link StyleSheet} を組み立てる入口。
 *
 * 実際の処理は {@link CssSyntax}（トークン → コンポーネント値 → 規則・宣言）→ {@link CssRuleParser}（積み上げ）→
 * {@link SelectorParser}（セレクタ）に分かれていて、このクラスはその組み立てだけを行う。
 */
public final class CssParser {

    private CssParser() {}

    /** 作者スタイルシートとしてパースする。 */
    public static StyleSheet parse(String css, int rootW) {
        return parse(css, rootW, CascadeOrigin.AUTHOR);
    }

    public static StyleSheet parse(String css, int rootW, CascadeOrigin origin) {
        return parse(css, MediaEnvironment.of(rootW, 0), origin);
    }

    /**
     * {@code @media} の評価と {@code @import} の解決に使う環境を指定してパースする。
     * {@code @media} の条件は規則に付けて残し、ビューポートが変わったときは
     * {@link StyleSheet#updateMediaEnvironment} が条件だけを評価し直す（CSS を読み直さない）。
     */
    public static StyleSheet parse(String css, MediaEnvironment env, CascadeOrigin origin) {
        StyleSheet sheet = new StyleSheet();
        sheet.updateMediaEnvironment(env);
        if (css == null || css.isEmpty()) return sheet;

        // @font-face はフック側が解釈する（src の URL 解決などが要る）。渡すのは今の環境で @media・@supports の条件が真の規則だけ
        // （CSS Conditional 3 §2。以前は CSS 全体を渡し、@media not all の中の規則まで登録した。M8-6 ③）
        List<String> fontFaces = CssRuleParser.parseInto(css, sheet, env, origin);
        // 受け手は文脈（ビュー）の HostServices#fontFaceRules（M6a-0。以前はプロセスに 1 つの fontFaceCallback）
        io.github.bulixengine.core.text.font.FontFaceRules.acceptRules(fontFaces);
        sheet.fontFaces(fontFaces);
        sheet.updateMediaEnvironment(env);

        // 安定ソートなので、詳細度が同じルールは記述順（後勝ち）が保たれる
        sheet.sortCascade();
        return sheet;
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
     * {@link CssSyntax} の規則・宣言を {@link StyleSheet} に積み上げるパーサ。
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
         * @param starting   {@code @starting-style} の中か（M7-3b）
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

        /** パースの間だけ要る入力（読み込み先のシート・環境・オリジン）と、読んだ規則の並び（読み終えたらシートへ 1 度に足す）。 */
        private record Context(StyleSheet sheet, MediaEnvironment env, CascadeOrigin origin, List<StyleRule> rules, List<String> fontFaces) {}

        public static List<String> parseInto(String css, StyleSheet sheet, int rootW, CascadeOrigin origin) {
            return parseInto(css, sheet, MediaEnvironment.of(rootW, 0), origin);
        }

        /** 規則をシートへ読み、条件が真の {@code @font-face} を {@code @font-face{…}} の形で順に返す。 */
        public static List<String> parseInto(String css, StyleSheet sheet, MediaEnvironment env, CascadeOrigin origin) {
            Context ctx = new Context(sheet, env, origin, new ArrayList<>(), new ArrayList<>());
            parseStylesheet(css, ctx, Scope.root(), 0);
            sheet.append(ctx.rules()); // 規則の集合は読み終えたときに 1 度だけ作る（M3f-2）
            return ctx.fontFaces();
        }

        private static void parseStylesheet(String css, Context ctx, Scope scope, int depth) {
            if (depth > MAX_AT_RULE_DEPTH) return;

            // @import はシートの先頭（@charset と @layer の文を除く他の規則より前）にあるときだけ有効（CSS の規定）
            boolean importsAllowed = true;
            for (CssSyntax.Rule rule : CssSyntax.parseRuleList(css)) {
                if (!rule.isAtRule()) {
                    importsAllowed = false;
                    handleStyleRule(rule, ctx, scope, depth);
                    continue;
                }
                String name = rule.atName().toLowerCase(Locale.ROOT);
                if (name.equals("import")) {
                    if (importsAllowed) handleImport(rule, ctx, scope, depth);
                } else if (name.equals("charset")) {
                    continue;
                } else if (name.equals("layer") && !rule.hasBlock()) {
                    declareLayers(rule, ctx, scope);
                } else {
                    importsAllowed = false;
                    handleAtRule(rule, ctx, scope, depth);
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
         * 読み込んだシートは @import を書いた位置に、同じオリジンの規則として入る。層を指定すればその層に入り、
         * {@code supports()} が偽なら読まない。メディアクエリは規則に付けて残す（ビューポートが変わっても読み直さない）。
         */
        private static void handleImport(CssSyntax.Rule rule, Context ctx, Scope scope, int depth) {
            if (ctx.env().importResolver() == null) return;
            List<ComponentValue> prelude = CssSyntax.trim(rule.prelude());
            if (prelude.isEmpty()) return;

            String url = importUrl(prelude.getFirst());
            if (url == null) return;
            List<ComponentValue> rest = CssSyntax.trim(prelude.subList(1, prelude.size()));

            Scope target = scope;
            int i = 0;
            if (i < rest.size() && isIdent(rest.get(i), "layer")) {
                target = target.inLayer(appendLayer(ctx, scope.layer(), List.of(ctx.sheet().layers.newAnonymousName())));
                i++;
            } else if (i < rest.size() && rest.get(i) instanceof CssSyntax.Function f && f.is("layer")) {
                List<String> path = layerPath(f.args());
                if (path == null) return;
                target = target.inLayer(appendLayer(ctx, scope.layer(), path));
                i++;
            }
            while (i < rest.size() && CssSyntax.isWhitespace(rest.get(i))) i++;
            if (i < rest.size() && rest.get(i) instanceof CssSyntax.Function f && f.is("supports")) {
                if (!evaluateImportSupports(f)) return;
                i++;
            }
            String media = CssSyntax.serialize(CssSyntax.trim(rest.subList(Math.min(i, rest.size()), rest.size())));
            if (!media.isEmpty()) target = target.withMedia(media);

            String imported = ctx.env().importResolver().apply(url);
            if (imported != null && !imported.isEmpty()) parseStylesheet(imported, ctx, target, depth + 1);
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
            return immutable;
        }

        // ---- アットルール

        private static boolean mediaHolds(Scope scope, MediaEnvironment env) {
            for (Condition<MediaEnvironment> q : scope.media()) if (!q.holds(env)) return false;
            return true;
        }

        private static void handleAtRule(CssSyntax.Rule rule, Context ctx, Scope scope, int depth) {
            String name = rule.atName().toLowerCase(Locale.ROOT);
            switch (name) {
                case "media" -> {
                    if (rule.hasBlock()) {
                        String condition = rule.preludeText();
                        parseConditionalBody(rule.block(), ctx, condition.isEmpty() ? scope : scope.withMedia(condition), depth + 1);
                    }
                }
                case "supports" -> {
                    if (rule.hasBlock() && AtRuleProcessor.evaluateSupports(rule.preludeText())) {
                        parseConditionalBody(rule.block(), ctx, scope, depth + 1);
                    }
                }
                case "layer" -> handleLayerBlock(rule, ctx, scope, depth);
                case "container" -> {
                    ContainerQuery query = containerQuery(rule);
                    if (query != null && rule.hasBlock()) {
                        parseConditionalBody(rule.block(), ctx, scope.withContainer(query), depth + 1);
                    }
                }
                case "scope" -> handleScope(rule, ctx, scope, depth);
                case "starting-style" -> {
                    // 中の規則は前のスタイルの無い要素の遷移の始まりにだけ掛かる（CSS Transitions 2 §3.2。M7-3b）
                    if (rule.hasBlock()) {
                        parseConditionalBody(rule.block(), ctx, scope.inStartingStyle(), depth + 1);
                    }
                }
                case "keyframes", "-webkit-keyframes" -> collectKeyframes(rule, ctx.sheet());
                case "property" -> registerProperty(rule, ctx.sheet());
                case "counter-style" -> collectCounterStyle(rule, ctx.sheet());
                case "position-try" -> collectPositionTry(rule, ctx.sheet());
                case "font-face" -> {
                    // 登録は文脈の HostServices#fontFaceRules が受け取る（今の環境で @media の条件が真のものだけ。@supports は偽なら中を読まない）
                    if (rule.hasBlock() && mediaHolds(scope, ctx.env())) {
                        ctx.fontFaces().add("@font-face{" + CssSyntax.serialize(rule.block()) + "}");
                    }
                }
                default -> {
                    // 未対応のアットルール（@page など）は無視する
                }
            }
        }

        // ---- @scope

        /**
         * {@code @scope (<根>) [to (<下限>)] { ... }}。中のセレクタは根の子孫だけに当たり（詳細度は 0）、
         * 下限の要素とその子孫は主語から外れる。{@code :scope} は根を指し（詳細度は擬似クラス 1 つ）、{@code &} は根を指す
         * {@code :where(:scope)}（詳細度 0）、規則の外に書いた宣言は根に当たる。規則は根のセレクタを持ち、カスケードは詳細度の後・
         * 出現順の前に根からの近さで比べる（{@link StyleResolver}。CSS Cascade 6 §2.5・§6.6。M7-3b）。
         * LIMITATION: 根を省く形（{@code <style>} の親が根）は未対応。近さは主語から最も近い根で数え、下限が間に挟まる根も数える。
         */
        private static void handleScope(CssSyntax.Rule rule, Context ctx, Scope scope, int depth) {
            if (!rule.hasBlock()) return;
            String prelude = rule.preludeText().trim();
            if (!prelude.startsWith("(")) return;
            int close = matchingParen(prelude, 0);
            if (close < 0) return;
            String rootText = prelude.substring(1, close).trim();
            String rest = prelude.substring(close + 1).trim();
            String limitText = null;
            if (!rest.isEmpty()) {
                if (!rest.regionMatches(true, 0, "to", 0, 2)) return;
                String tail = rest.substring(2).trim();
                if (!tail.startsWith("(")) return;
                int end = matchingParen(tail, 0);
                if (end != tail.length() - 1) return;
                limitText = tail.substring(1, end).trim();
            }
            if (rootText.isEmpty()) return;
            // 根の指す要素が 1 つでも書けないセレクタなら規則ごと捨てる（寛容でないリスト）。根は詳細度 0（:where(<根>)）
            List<Selector> roots = SelectorParser.parseList(rootText);
            if (roots == null) return;
            Selector rootSelector = SelectorParser.where(roots);
            List<Selector> limit = null;
            if (limitText != null) {
                if (limitText.isEmpty()) return;
                limit = new ArrayList<>();
                for (String item : CssRuleParser.splitList(limitText)) {
                    // 根から見て下限の要素（その子孫も）。根と下限の間にある要素は、根のスコープに入らない
                    for (String shape : new String[]{item, item + " *"}) {
                        Selector s = SelectorParser.parse(rootSelector.text() + " " + shape, ctx.origin(), false);
                        if (!s.isValid()) return;
                        limit.add(s);
                    }
                }
            }
            parseConditionalBody(rule.block(), ctx, scope.inScope(List.of(rootSelector), limit), depth + 1);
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

        private static void handleLayerBlock(CssSyntax.Rule rule, Context ctx, Scope scope, int depth) {
            if (!rule.hasBlock()) return;
            List<String> path;
            if (CssSyntax.trim(rule.prelude()).isEmpty()) {
                path = List.of(ctx.sheet().layers.newAnonymousName());
            } else {
                path = layerPath(rule.prelude());
                if (path == null) return;
            }
            parseConditionalBody(rule.block(), ctx, scope.inLayer(appendLayer(ctx, scope.layer(), path)), depth + 1);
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
         * {@code animation-timing-function}（段から次の段までの緩急。M9-3B）以外の {@code animation-*} は無効（CSS Animations 1 §4.2）。文法に合わない値の宣言も捨てる（M8-4 ③。以前は確かめずに持ち、補間で
         * 壊れた値を描いた）。
         */
        private static void collectKeyframes(CssSyntax.Rule rule, StyleSheet sheet) {
            if (!rule.hasBlock()) return;
            List<ComponentValue> prelude = CssSyntax.trim(rule.prelude());
            if (prelude.size() != 1) return;
            Token nameToken = CssSyntax.tokenOf(prelude.getFirst());
            if (nameToken == null || (nameToken.type() != Type.IDENT && nameToken.type() != Type.STRING)) return;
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
                    if (!CompiledDeclarations.accepts(property, value)) continue;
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
                // 描画の側のチャネルの値は段ごとに 1 度だけ型付きで読み、同じ宣言の複数のセレクタは読んだ値を共有する（M9-4 ③）
                KeyframeBlock typed = KeyframeBlock.of(stops.getFirst(), easing, java.util.Collections.unmodifiableMap(new LinkedHashMap<>(declarations)));
                for (float stop : stops) blocks.add(typed.at(stop));
            }
            sheet.keyframes.put(name, new Keyframes(name, List.copyOf(blocks)));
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
        private static void collectCounterStyle(CssSyntax.Rule rule, StyleSheet sheet) {
            if (!rule.hasBlock()) return;
            List<ComponentValue> prelude = CssSyntax.trim(rule.prelude());
            if (prelude.size() != 1) return;
            Token nameToken = CssSyntax.tokenOf(prelude.getFirst());
            if (nameToken == null || nameToken.type() != Type.IDENT) return;
            String name = nameToken.value();
            if (CounterStyles.isReservedName(name)) return;

            List<Declaration> declarations = new ArrayList<>();
            for (Item item : CssSyntax.parseBlockContents(rule.block())) {
                Declaration declaration = item.declaration();
                // 記述子に !important は無い（付いた宣言は無効）
                if (declaration != null && !declaration.important()) declarations.add(declaration);
            }
            CounterStyle style = CounterStyle.fromDeclarations(name, declarations);
            // 無効な規則は無視する（同じ名前の先の定義は残る）
            if (style != null) sheet.counterStyles.put(name, style);
        }

        // ---- @property

        private static void registerProperty(CssSyntax.Rule rule, StyleSheet sheet) {
            if (!rule.hasBlock()) return;
            List<ComponentValue> prelude = CssSyntax.trim(rule.prelude());
            if (prelude.size() != 1) return;
            Token nameToken = CssSyntax.tokenOf(prelude.getFirst());
            if (nameToken == null || nameToken.type() != Type.IDENT) return;

            Map<String, String> descriptors = new LinkedHashMap<>();
            for (Item item : CssSyntax.parseBlockContents(rule.block())) {
                if (item.declaration() != null) {
                    descriptors.put(item.declaration().name().toLowerCase(Locale.ROOT), item.declaration().valueText());
                }
            }
            CustomPropertyRegistration registration =
                    CustomPropertyRegistration.fromDescriptors(nameToken.value(), descriptors);
            // 無効な @property は無視する（先に登録されたものは残る）。同じ名前は後のものが勝つ
            if (registration != null) sheet.registeredProperties.put(registration.name(), registration);
        }

        // ---- @position-try

        /**
         * {@code @position-try <dashed-ident> { ... }} を読む（CSS Anchor Positioning 1 §6.1）。
         * {@code !important} と対象外のプロパティ（inset / margin / sizing / self-alignment / position-anchor / position-area 以外）は捨てる。
         */
        private static void collectPositionTry(CssSyntax.Rule rule, StyleSheet sheet) {
            if (!rule.hasBlock()) return;
            List<ComponentValue> prelude = CssSyntax.trim(rule.prelude());
            if (prelude.size() != 1) return;
            Token nameToken = CssSyntax.tokenOf(prelude.getFirst());
            if (nameToken == null || nameToken.type() != Type.IDENT || !nameToken.value().startsWith("--")) return;
            String name = nameToken.value();

            Map<String, String> declarations = new LinkedHashMap<>();
            for (Item item : CssSyntax.parseBlockContents(rule.block())) {
                Declaration d = item.declaration();
                if (d == null || d.important()) continue;
                putPositionTryDecl(d.name().toLowerCase(Locale.ROOT), ParsedValue.of(d.value()), declarations);
            }
            sheet.positionTryRules.put(name, new PositionTryRule(name, declarations));
        }

        /**
         * {@code @position-try} の宣言 1 つ。使えるのは位置を試すプロパティ（{@link #positionTryProperty}）だけで、文法に合わない値は捨て、
         * ショートハンドは宣言の表の展開器でロングハンドへ分ける（M8-4 ③。以前は物理の名前を 1 つずつ書き並べ、{@code inset}・{@code margin}・
         * {@code place-self} を専用の写しで分け、値は確かめなかった）。論理の inset・margin・寸法は名前のまま持ち、当てるときに要素の向きで
         * 物理へ写す（{@code AnchorTry}。M7-3a）。
         */
        static void putPositionTryDecl(String prop, ParsedValue val, Map<String, String> out) {
            if (!positionTryProperty(prop) || !CompiledDeclarations.accepts(prop, val)) return;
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
        static boolean positionTryProperty(String prop) {
            if (prop.equals("position-anchor") || prop.equals("position-area")) return true;
            if (prop.equals("align-self") || prop.equals("justify-self") || prop.equals("place-self")) return true;
            if (prop.equals("inset") || prop.startsWith("inset-") || prop.equals("margin") || prop.startsWith("margin-")) {
                return ComputedStyle.idOf(prop) >= 0 && !prop.equals("margin-trim");
            }
            return switch (prop) {
                case "top", "right", "bottom", "left", "width", "height", "min-width", "max-width", "min-height", "max-height",
                     "inline-size", "block-size", "min-inline-size", "max-inline-size", "min-block-size", "max-block-size" -> true;
                default -> false;
            };
        }

        // ---- スタイル規則

        private static void handleStyleRule(CssSyntax.Rule rule, Context ctx, Scope scope, int depth) {
            if (depth > MAX_AT_RULE_DEPTH || !rule.hasBlock()) return;

            // セレクタリストに無効なセレクタが 1 つでもあれば規則全体を捨てる（Selectors 4 §3.1）。
            // 何が壊れていたか: 以前は未知の擬似クラスを読み飛ばしたので、規則が全要素に掛かっていた。M7-4a までは前置きを文字列に戻してから
            // 読み直し、@scope の :scope を正規表現で置き換えていた（コメントが空白になり a/**/.b を子孫結合子と読んだ）
            List<Selector> selectors = new ArrayList<>();
            SelectorParser.Nesting nesting = scope.nesting();
            for (List<ComponentValue> part : CssSyntax.split(rule.prelude(), Type.COMMA)) {
                Selector parsed = SelectorParser.parseRule(part, ctx.origin(), false, nesting);
                if (!parsed.isValid()) return;
                selectors.add(parsed);
            }

            parseStyleBlock(CssSyntax.parseBlockContents(rule.block()), selectors, ctx, scope, depth);
        }

        /**
         * スタイル規則の中身を宣言の塊と入れ子の規則に分けて積む。宣言は、入れ子の規則を挟むたびに
         * 別の規則に分ける（CSS Nesting: 入れ子の規則の後ろに書いた宣言は、その後ろの順になる）。
         */
        private static void parseStyleBlock(List<Item> items, List<Selector> selectors, Context ctx,
                                            Scope scope, int depth) {
            // 宣言は読むときに 1 回だけ確かめて前処理する（M7-5。規則の最初のカスケードで読み直して確かめ直さない）
            CompiledDeclarations.Builder normal = new CompiledDeclarations.Builder(null);
            CompiledDeclarations.Builder important = new CompiledDeclarations.Builder(null);
            Scope nested = scope.nestedIn(selectors);

            for (Item item : items) {
                if (item.declaration() != null) {
                    Declaration d = item.declaration();
                    (d.important() ? important : normal).declare(d);
                    continue;
                }
                flush(selectors, normal, important, ctx, scope);
                normal = new CompiledDeclarations.Builder(null);
                important = new CompiledDeclarations.Builder(null);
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
                if (!normal.isEmpty()) addRule(ctx.rules(), selector, false, normalTexts, normalCompiled, scope);
                if (!important.isEmpty()) addRule(ctx.rules(), selector, true, importantTexts, importantCompiled, scope);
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
     * スタイルシートを読むときの外部環境（{@code @media} の評価と {@code @import} の解決）。
     *
     * @param width              ビューポートの幅（px）
     * @param height             ビューポートの高さ（px）。0 は「分からない」
     * @param prefersDark        {@code prefers-color-scheme: dark} を真にするか
     * @param prefersReducedMotion {@code prefers-reduced-motion: reduce} を真にするか
     * @param importResolver     {@code @import} の URL → CSS テキスト。null なら {@code @import} を無視する
     * @param resolution         デバイスピクセル比（1 CSS px あたりのデバイスピクセル、{@code resolution} の dppx）
     */
    public record MediaEnvironment(int width, int height, boolean prefersDark, boolean prefersReducedMotion,
                                   Function<String, String> importResolver, float resolution) {

        public MediaEnvironment(int width, int height, boolean prefersDark, boolean prefersReducedMotion,
                                Function<String, String> importResolver) {
            this(width, height, prefersDark, prefersReducedMotion, importResolver, 1.0f);
        }

        /**
         * 幅と高さだけが分かっている環境。色の好みは light、動きの抑制は無し、デバイスピクセル比は 1
         * （どれも CSS で「好みを示していない」ときの値）。
         */
        public static MediaEnvironment of(int width, int height) {
            return new MediaEnvironment(width, height, false, false, null, 1.0f);
        }

        public MediaEnvironment withImportResolver(Function<String, String> resolver) {
            return new MediaEnvironment(width, height, prefersDark, prefersReducedMotion, resolver, resolution);
        }

        public MediaEnvironment withSize(int newWidth, int newHeight) {
            return new MediaEnvironment(newWidth, newHeight, prefersDark, prefersReducedMotion, importResolver, resolution);
        }

        public MediaEnvironment withResolution(float dppx) {
            return new MediaEnvironment(width, height, prefersDark, prefersReducedMotion, importResolver, dppx);
        }
    }
}
