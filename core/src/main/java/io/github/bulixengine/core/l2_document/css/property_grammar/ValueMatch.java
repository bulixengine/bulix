package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.property_grammar.ValueGrammar.AnyOrder;
import io.github.bulixengine.core.l2_document.css.property_grammar.ValueGrammar.Func;
import io.github.bulixengine.core.l2_document.css.property_grammar.ValueGrammar.Keyword;
import io.github.bulixengine.core.l2_document.css.property_grammar.ValueGrammar.Literal;
import io.github.bulixengine.core.l2_document.css.property_grammar.ValueGrammar.Node;
import io.github.bulixengine.core.l2_document.css.property_grammar.ValueGrammar.NonEmpty;
import io.github.bulixengine.core.l2_document.css.property_grammar.ValueGrammar.OneOf;
import io.github.bulixengine.core.l2_document.css.property_grammar.ValueGrammar.Repeat;
import io.github.bulixengine.core.l2_document.css.property_grammar.ValueGrammar.Seq;
import io.github.bulixengine.core.l2_document.css.property_grammar.ValueGrammar.TypeRef;

import java.util.Arrays;

/**
 * 値の並び 1 つと文法の照合 1 回分（{@link ValueGrammar.Run#matchAll}）。後戻りしながら、並び全体に合う読み方を探す。
 *
 * <p>合った後に続けて試すもの（{@link Next}）と、合わなかったときの戻り先（{@link #push}）をヒープに持ち、呼び出しを重ねない。以前は続きを
 * ラムダで渡していたので、値が 1 つ進むたびに呼び出しが深くなり、正しい値でも長い並び（{@code background} の 40 層・{@code polygon()} の
 * 640 点）でスタックがあふれて文書を開けなかった。呼び出しが重なるのは関数の引数だけで、深さは字句の入れ子の上限までに収まる。</p>
 */
final class ValueMatch {
    /**
     * 節が合った後の続き。{@code node} の型で読み分ける: {@link Seq} は次の項の番号 {@code a}、{@link AnyOrder} は使った項の印 {@code a} と数
     * {@code b}、{@link Repeat} は合った回数 {@code a} と今の項の始まり {@code b}、{@link NonEmpty} は群の始まり {@code a}。
     */
    private record Next(Node node, int a, int b, Next then) {}

    /** 戻り先 1 つの整数の数: 位置・次に試す項の番号・使った項の印・数。 */
    private static final int INTS = 4;
    /** 初めに用意する戻り先の数。足りなければ倍にする。 */
    private static final int FIRST_BACKS = 4;

    private final ValueGrammar.Run run;
    private final ComponentValue[] in;

    /** 今試す節（null なら {@link #then} へ進む）・位置・その後の続き（null は並びの終わり）。 */
    private Node node;
    private int pos;
    private Next then;

    /** 戻り先の置き場。多くの値は戻り先を持たずに決まるので、初めて積むときに作る。 */
    private Node[] backNodes;
    private Next[] backThen;
    private int[] backInts;
    private int backs;

    ValueMatch(ValueGrammar.Run run, ComponentValue[] in) {
        this.run = run;
        this.in = in;
    }

    /** {@code root} が並び全体に合うか。 */
    boolean matches(Node root) {
        node = root;
        while (true) {
            if (node == null && then == null && pos == in.length) return true;
            boolean on = node != null ? enter() : follow();
            if (!on && !back()) return false;
        }
    }

    /** 今の節を試す。合わなければ false（戻り先へ）。 */
    private boolean enter() {
        if (!run.step()) return false;
        Node n = node;
        if (n instanceof Keyword kw) return pos < in.length && ValueGrammar.isIdent(in[pos], kw.word()) && advance();
        if (n instanceof Literal lit) return pos < in.length && ValueGrammar.isLiteral(in[pos], lit.c()) && advance();
        if (n instanceof TypeRef t) return type(t);
        if (n instanceof Func f) {
            return pos < in.length && in[pos] instanceof CssSyntax.Function fn && fn.name().equalsIgnoreCase(f.name())
                    && run.matchAll(f.body(), ValueGrammar.withoutWhitespace(fn.args())) && advance();
        }
        if (n instanceof Seq s) return item(s, 0);
        if (n instanceof OneOf o) return choice(o, 0);
        if (n instanceof AnyOrder a) return anyOrder(a, 0, 0);
        if (n instanceof Repeat r) return repeat(r, 0);
        NonEmpty e = (NonEmpty) n;
        then = new Next(e, pos, 0, then);
        node = e.item();
        return true;
    }

    /** 節が合ったので、続きを 1 つ進める。 */
    private boolean follow() {
        Next k = then;
        if (k == null) return false; // 並びの途中で文法が終わった
        then = k.then;
        if (k.node instanceof Seq s) return item(s, k.a);
        if (k.node instanceof AnyOrder a) return anyOrder(a, k.a, k.b);
        if (k.node instanceof Repeat r) return pos > k.b && repeat(r, k.a);
        if (k.node instanceof NonEmpty) return pos > k.a;
        throw new IllegalStateException("続きを持たない節: " + k.node);
    }

    /** 値を 1 つ読んで続きへ。 */
    private boolean advance() {
        pos++;
        node = null;
        return true;
    }

    private boolean type(TypeRef t) {
        if (t.property()) {
            PropertyRegistry.Property p = PropertyRegistry.get(t.name());
            ValueGrammar g = p != null ? p.grammar() : null;
            if (g == null) throw new IllegalStateException("文法の無いプロパティを参照した: " + t.name());
            node = g.root();
            return true;
        }
        Node production = ValueTypes.production(t.name());
        if (production != null) {
            node = production;
            return true;
        }
        return pos < in.length && ValueTypes.one(t, in[pos]) && advance();
    }

    private boolean item(Seq s, int i) {
        int n = s.items().size();
        if (i + 1 < n) then = new Next(s, i + 1, 0, then);
        node = i < n ? s.items().get(i) : null;
        return true;
    }

    /** {@code from} 番目からの選択肢を順に試す。1 語だけの選択肢が合わないことはその場で分かるので、戻り先を積まずに次へ進む。 */
    private boolean choice(OneOf o, int from) {
        int last = o.items().size() - 1;
        int i = from;
        while (i < last && misses(o.items().get(i))) {
            run.step(); // 試した手数は、積んで戻るときと同じに数える
            i++;
        }
        if (i < last) push(o, i + 1, 0, 0);
        node = o.items().get(i);
        return true;
    }

    /** 1 語か記号 1 つの節で、今の値に合わないか。ほかの節は試すまで分からないので false。 */
    private boolean misses(Node n) {
        if (n instanceof Keyword kw) return pos >= in.length || !ValueGrammar.isIdent(in[pos], kw.word());
        return n instanceof Literal lit && (pos >= in.length || !ValueGrammar.isLiteral(in[pos], lit.c()));
    }

    /** 順不同の項: ここまでで足りていれば先に続きを試し、だめなら残りの項を順に試す。 */
    private boolean anyOrder(AnyOrder a, int used, int count) {
        if (a.all() ? used == (1 << a.items().size()) - 1 : count > 0) {
            push(a, 0, used, count);
            node = null;
            return true;
        }
        return anyItem(a, 0, used, count);
    }

    /** まだ使っていない項を {@code from} 番目から探して試す。 */
    private boolean anyItem(AnyOrder a, int from, int used, int count) {
        int n = a.items().size();
        for (int i = from; i < n; i++) {
            if ((used & (1 << i)) != 0) continue;
            if (i + 1 < n) push(a, i + 1, used, count);
            then = new Next(a, used | (1 << i), count + 1, then);
            node = a.items().get(i);
            return true;
        }
        return false;
    }

    /** 繰り返し: もう 1 回を先に試し、だめなら（回数が足りていれば）ここで終える。 */
    private boolean repeat(Repeat r, int count) {
        boolean separated = !r.comma() || count == 0 || pos < in.length && ValueGrammar.isLiteral(in[pos], ',');
        if (count >= r.max() || !separated) {
            node = null;
            return count >= r.min();
        }
        if (count >= r.min()) push(r, 0, 0, count);
        if (r.comma() && count > 0) pos++;
        then = new Next(r, count + 1, pos, then);
        node = r.item();
        return true;
    }

    private void push(Node n, int next, int used, int count) {
        if (backNodes == null) {
            backNodes = new Node[FIRST_BACKS];
            backThen = new Next[FIRST_BACKS];
            backInts = new int[FIRST_BACKS * INTS];
        } else if (backs == backNodes.length) {
            backNodes = Arrays.copyOf(backNodes, backs * 2);
            backThen = Arrays.copyOf(backThen, backs * 2);
            backInts = Arrays.copyOf(backInts, backs * 2 * INTS);
        }
        int at = backs * INTS;
        backNodes[backs] = n;
        backThen[backs++] = then;
        backInts[at] = pos;
        backInts[at + 1] = next;
        backInts[at + 2] = used;
        backInts[at + 3] = count;
    }

    /** 最後の戻り先から別の読み方を始める。戻り先が無ければ false（どの読み方も合わない）。 */
    private boolean back() {
        while (backs > 0) {
            Node n = backNodes[--backs];
            int at = backs * INTS;
            pos = backInts[at];
            then = backThen[backs];
            int next = backInts[at + 1];
            boolean on = true;
            if (n instanceof OneOf o) on = choice(o, next);
            else if (n instanceof AnyOrder a) on = anyItem(a, next, backInts[at + 2], backInts[at + 3]);
            else node = null; // 繰り返しをここで終える
            if (on) return true;
        }
        return false;
    }
}
