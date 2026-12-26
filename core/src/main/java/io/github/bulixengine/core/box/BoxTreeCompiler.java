package io.github.bulixengine.core.box;

import io.github.bulixengine.core.dom.element.ElementRole;
import io.github.bulixengine.core.css.ComputedStyle;
import io.github.bulixengine.core.css.InvalidationSets;
import io.github.bulixengine.core.css.Style;
import io.github.bulixengine.core.css.WritingModes;
import io.github.bulixengine.core.css.StyleSheet;
import io.github.bulixengine.core.dom.node.ChangeKind;
import io.github.bulixengine.core.dom.node.ChangeLedger;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.NodeType;
import io.github.bulixengine.core.raster.svg.SvgReference;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * 入力側の増分コンパイラ（Engine v3 M2a。計画書 §3.3 A）。{@code (DOM, 凍結した ChangeLedger, 前回の BoxNode 木) → BoxNode 木}。
 *
 * <p><b>変更の入口は {@link ChangeLedger} だけ</b>。DOM の節に汚れの欄は足さない。呼び出し側がフレームの始めに
 * {@link ChangeLedger#freeze()} した世代を読み、その世代の変更の節と祖先（{@code 変更数 × 深さ}）だけを「触れられた」とする。</p>
 *
 * <p>前回の木と DOM を<b>並走</b>させて照合するので、節 → 前回の箱の対応表は持たない（ヒープの増分ゼロ）。節 {@code n} は次の 3 通り:</p>
 * <ol>
 *   <li><b>O(1) 完全スキップ</b>: 触れられておらず、親から渡る継承群・カスタムプロパティが前回と同じ参照なら、前回の箱を
 *       そのまま（{@code ==}）返す。部分木は辿らない。</li>
 *   <li><b>継承の打ち切り</b>: 解き直した結果の群が前回と同値なら前回のインスタンスへ寄せる（{@link Style#shareEqualGroups}）。
 *       子へ渡る継承群の参照が変わらないので、触れられていない子孫は 1. に落ちる。</li>
 *   <li><b>継承値が本当に変わった</b>: 子を全員解き直す（CSS の仕様上避けられない費用）。</li>
 * </ol>
 *
 * <p>子の並びは {@link BoxChildren} のチャンクごとに照合し、DOM の並びが同じで触れられていないチャンクは同じ参照のまま使う。
 * 8,000 子への 1 件挿入で作り直すチャンクは挿入位置の 1 個（伸びて 64 を超えたら 2 個）。</p>
 *
 * <p>{@code inherit} キーワードを使う文書では、子の要素の算出値が親の非継承の値に依り得るので、親の算出スタイルが変わったら
 * 子の要素を解き直す（文字の節は解き直さない）。</p>
 *
 * <p>非局所の依存は次の規則 1 つに閉じる: 兄弟の位置を読むセレクタ（{@code + ~ :nth-* :empty}）を使う文書では、子の増減が
 * あった親の子のうち、変わった所から規則が届く子（{@link SiblingWindow}。M5-13）を解き直す。規則が子の子孫に及ぶ（{@code .a + .b .c}）
 * ならその子の部分木を、親の {@code :empty} が親の兄弟に及ぶ（{@code .e:empty + .x}）なら祖父母の子（とその部分木）も解き直す（M5-11。
 * 範囲は {@link InvalidationSets#childListReach}。台帳は子の並びの変わった親の 1 件だけ）。{@code :has()} の持ち主と {@code capitalize} の語の続きは、
 * 台帳の節から届く節（{@link NonLocalReach}）を解き直す（M6f ⑩）。カウンタ・主語でない {@code :has()} を使う文書と、台帳があふれた／節を絞れない
 * 変更（全体の {@code STYLE}）の世代は、全ての節を解き直す（前回の箱を渡すので、値の変わらない箱・チャンクは前回の参照のまま。
 * M6f ⑩。以前は前回の木を捨てて下流の {@code ==} の照合が全て外れた）。コンテナ問い合わせは、容器の寸法が変わった（{@link #restyleContainers}）・
 * 容器の {@code container-type} / {@code container-name} が変わったときに容器の部分木を解き直す（M2b-5）。</p>
 */
public final class BoxTreeCompiler {
    /**
     * {@code SELF_BOX}: スタイルは解き直さず箱だけを作り直す（アンカーの再計算点 {@link ChangeKind#ANCHOR}・走っている補間の重ねの文脈の出入り
     * {@link ChangeKind#MOTION}）。{@code CHILD_EMPTINESS}: 子の子の並びが変わり、子の {@code :empty} を読む規則が後続の兄弟に及ぶ（M5-11）。 */
    private static final int SELF_STYLE = 1, SELF_CHILDREN = 2, SELF_TEXT = 4, SELF_BOX = 8, CHILD_EMPTINESS = 16;
    /**
     * 文脈の符号（{@link BoxNode#context}。下位 4 ビットは箱を置く流れの書字方向）に足す、flex・grid の項目の印（M7-4c）。
     * 箱の親（{@code display: contents} の祖先を飛ばした親）が flex・grid のコンテナなら、子の外側の表示型はブロックになる
     * （CSS Display 3 §2.7 blockification。{@link BoxKind#of(HtmlNode, Style, boolean)}）。印は文脈の符号に入るので、親の表示型が
     * 変わった子は O(1) の使い回し（{@code prev.context == flow}）から外れ、箱を作り直す。
     */
    static final int ITEM = 0x400;
    /**
     * 文脈の符号に足す、祖先（箱を置く流れを含む）のどれかの流れが縦書きの印（M8-5 ③）。流れの外の箱の包含ブロックは親の流れの外（遠い
     * 祖先）にあり得るので、横書きの絶対位置の箱も、縦書きの祖先があれば書字方向の根の候補にする（{@link #writingRoot}）。横書きだけの
     * 文書では立たない。
     */
    static final int VERTICAL_ABOVE = 0x800;

    private StyleSource styles;
    /** 前回のコンパイルで使った解き方（{@link #restyleWith} で替わったら次のコンパイルで全ての要素を解き直す）。 */
    private StyleSource compiledWith;
    /**
     * この組み立てでビューポートの大きさが前回から変わったか。大きさは整形の記憶の鍵（箱の {@code ==} と {@code ConstraintSpace}）に無いので、
     * ビューポートの単位を使う箱は、算出値（{@code 50vw} の文字）が前回と等しくても前回の箱・レイアウトの入力の箱を使い回さない
     * （使い回すと、幅の決まった親の中で前の大きさの幅が残る。夜間の差分ファズ cards の種 21793001）。
     */
    private boolean viewportMoved;
    private BoxNode root;
    /** ビューが持つ、流れの外の要素の覚えたスクロール量（G8。{@link #remembered}）。箱を作るときに写す。 */
    private Map<HtmlNode, RememberedScroll> remembered = Map.of();
    /** ビューが持つ、走っている補間の重ねの文脈（M3g-7。{@link #stackingMotion}）。箱を作るときに写す。 */
    private StackingMotion stackingMotion = StackingMotion.NONE;
    /** ビューの画像の読み方（M3f-8・M9-3B。{@link #images}）。置換要素と背景・マスクの層の写しを作るときに引く。 */
    private ViewImages images;
    /** 文書の中の参照（{@code clip-path}・{@code mask-image} の {@code url(#id)}）の参照先と引く要素（M9-3B ②）。 */
    private final PaintReferences references = new PaintReferences();
    /** 層の画像の写しが {@code #id} を引く口（要素ごとに作らない）。 */
    private final Function<String, SvgReference> resolveReference = references::resolve;

    // ---- 1 回のコンパイルの間だけ使う（凍結した台帳から作る） ----
    private final Map<HtmlNode, Integer> self = new IdentityHashMap<>();
    private final Set<HtmlNode> touched = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<HtmlNode> parentOfTouched = Collections.newSetFromMap(new IdentityHashMap<>());
    private boolean positional, usesInherit;
    /** 子の並びの変化が及ぶ範囲（{@link InvalidationSets#childListReach}。位置を読む規則が無ければ 0）。 */
    private int childListReach;
    private InvalidationSets siblingSets;
    /** 部分木を全て解き直す容器（{@link #restyleContainers}）と、その中を辿っている深さ（0 より大きい間は子孫を全て解き直す）。 */
    private final Set<HtmlNode> restyleBelow = Collections.newSetFromMap(new IdentityHashMap<>());
    private int deep;
    /** 文書から外れて戻った部分木の根（{@link ChangeKind#RETURNED}）。前回の箱を使わず、初めて入った節として組む（M6a-11）。 */
    private final Set<HtmlNode> returned = Collections.newSetFromMap(new IdentityHashMap<>());
    /** カウンタを使う文書のコンパイル中だけ非 null（文書順に積み上げる。カウンタを使う文書は常に全ての節を解き直す）。 */
    private Counters counters;
    private final Counters counterState = new Counters();
    private io.github.bulixengine.core.css.CounterStyles counterStyles = io.github.bulixengine.core.css.CounterStyles.builtins();
    /** 非局所の依存（{@code :has()}・{@code capitalize}・カウンタ）の規則の事実と、台帳の節から届く節（M6f ⑩）。 */
    private final NonLocalReach nonLocal = new NonLocalReach();
    private final java.util.function.Consumer<HtmlNode> markStyle = n -> markSelf(n, SELF_STYLE), markText = n -> markSelf(n, SELF_TEXT);
    /** 全ての節を解き直している間（台帳の節を絞れない世代）。文字の節は文字列も読み直す。 */
    private boolean wholePass;

    private final Stats stats = new Stats();

    public BoxTreeCompiler(StyleSource styles) {
        this.styles = styles;
    }

    /** 直前のコンパイルの観測値（テスト・計測用）。 */
    public static final class Stats {
        boolean full;
        int rebuiltBoxes, restyled, reinherited, rebuiltChunks, reusedChunks;

        /** 全体を作り直したか。 */
        public boolean full() { return full; }
        /** 新しく作った {@link BoxNode} の数。 */
        public int rebuiltBoxes() { return rebuiltBoxes; }
        /** 算出スタイルを解き直した節の数。 */
        public int restyled() { return restyled; }
        /** 親の継承する値だけが変わり、継承する群だけを作り直した節の数（M5-10）。 */
        public int reinherited() { return reinherited; }
        /** 新しく作った {@link BoxChunk} の数（チャンク化した親のもの）。 */
        public int rebuiltChunks() { return rebuiltChunks; }
        /** 前回の参照のまま使ったチャンクの数。 */
        public int reusedChunks() { return reusedChunks; }

        void reset() {
            full = false;
            rebuiltBoxes = restyled = reinherited = rebuiltChunks = reusedChunks = 0;
        }

        @Override
        public String toString() {
            return "full=" + full + " rebuiltBoxes=" + rebuiltBoxes + " restyled=" + restyled + " reinherited=" + reinherited
                    + " rebuiltChunks=" + rebuiltChunks + " reusedChunks=" + reusedChunks;
        }
    }

    public Stats stats() { return stats; }

    /** 前回の結果（まだ無ければ null）。 */
    public BoxNode root() { return root; }

    /** 箱の木 {@code root} の要素の算出スタイル（擬似要素と文字を除く。全体を作り直す前の値として {@link StyleSource#history} へ渡す）。 */
    public static Map<HtmlNode, Style> elementStyles(BoxNode root) {
        Map<HtmlNode, Style> out = new IdentityHashMap<>();
        java.util.ArrayDeque<BoxNode> stack = new java.util.ArrayDeque<>();
        if (root != null) stack.push(root);
        while (!stack.isEmpty()) {
            BoxNode b = stack.pop();
            if (b.node != null && b.pseudo == BoxNode.Pseudo.NONE && b.node.nodeType == NodeType.ELEMENT && b.style != null) out.put(b.node, b.style);
            for (int c = 0, cn = b.children.chunkCount(); c < cn; c++) {
                BoxChunk ch = b.children.chunk(c);
                for (int i = 0, n = ch.size(); i < n; i++) stack.push(ch.get(i));
            }
        }
        return out;
    }

    /**
     * スタイルの解き方を差し替える（ビューポートの大きさ・DPR の変化: {@code vw} などの単位・メディアクエリ・置換要素の候補が変わる）。次の
     * {@link #compile} は、掛かる規則が替わった（{@link StyleSource#sameRules} でない）なら全ての要素を、そうでなければビューポートに依る
     * 要素（{@link #markViewportDependent}）だけを解き直す。どちらも前回の木と並走して、値が同じ群は前回のインスタンスへ寄せ、何も変わらない
     * 箱は前回の参照のまま返す（下流のレイアウトのキャッシュが {@code ==} で当たる）。
     */
    public void restyleWith(StyleSource styles) {
        this.styles = styles;
    }

    /**
     * ビューが持つ覚えたスクロール量の表を結ぶ（G8。参照を持つだけで写さない）。値が変わった要素は、ビューが台帳の
     * {@link ChangeKind#ANCHOR} で知らせる（知らせない限り前回の箱の値のまま）。
     */
    public void remembered(Map<HtmlNode, RememberedScroll> table) {
        this.remembered = table != null ? table : Map.of();
    }

    /**
     * 走っている補間の重ねの文脈（M3g-7。{@link StackingMotion}）を替える。前の値と違う節は、ビューが同じ世代の台帳の
     * {@link ChangeKind#MOTION} で知らせる（知らせない節は前回の箱の値のまま）。
     */
    public void stackingMotion(StackingMotion motion) {
        this.stackingMotion = motion != null ? motion : StackingMotion.NONE;
    }

    /** 箱に写している走っている補間の重ねの文脈。 */
    public StackingMotion stackingMotion() {
        return stackingMotion;
    }

    /**
     * 画像の固有の画素数と SVG の文書を答える口を結ぶ（M3f-8・M9-3B。null なら引かない）。答えが変わった画像の要素（取得と復号が済んだ）は、
     * ビューが台帳の {@link ChangeKind#REPLACED} で知らせる（知らせない限り前回の箱の値のまま）。
     */
    public void images(ViewImages images) {
        this.images = images;
    }

    /**
     * 文書の中の {@code <clipPath>}・{@code <mask>} の参照先のうち、中の要素のマスクの層が文書の外の画像を引くもの（画像が届いたらビューが台帳の
     * {@link ChangeKind#REPLACED} に載せ、参照する要素を作り直させる。M9-3B ②）。
     */
    public void referenceImageTargets(java.util.function.Consumer<HtmlNode> out) {
        references.imageTargets(out);
    }

    /**
     * 箱の木を作る。{@code ledger} は呼び出し側が凍結済みであること（この世代の変更を読む）。最初の呼び出し、根の節が
     * 変わったとき、全体に効く世代は、全体を作り直す。解き方が前回と違えば（{@link #restyleWith}）その分を解き直す。
     */
    public BoxNode compile(HtmlNode domRoot, ChangeLedger ledger) {
        stats.reset();
        domRoot.nodeIds().reading(); // ここから読む番号は、読んだ箱を載せないフレームが確定するまでほかの節へ渡らない（M6a-11）
        BoxNode prevRoot = root != null && root.node == domRoot ? root : null;
        boolean full = readLedger(ledger) || prevRoot == null;
        StyleSheet sheet = styles.sheet();
        references.begin(domRoot, sheet, images, full);
        if (!full) references.stale(domRoot, ledger, node -> markSelf(node, SELF_BOX)); // 参照先が変わった要素を作り直す
        boolean resolved = !full && styles != compiledWith;
        // カウンタは文書順に値を積み直すので、解き直すなら全ての節を解き直す（restyleContainers と同じ）
        if (resolved && nonLocal.counters()) full = true;
        boolean rulesChanged = resolved && !styles.sameRules(compiledWith);
        viewportMoved = compiledWith != null && (compiledWith.viewportW() != styles.viewportW() || compiledWith.viewportH() != styles.viewportH());
        compiledWith = styles;
        stats.full = full;
        counters = full && nonLocal.counters() ? counterState : null;
        if (counters != null) counters.clear();
        if (sheet != null) counterStyles = io.github.bulixengine.core.css.CounterStyles.of(sheet.counterStyles);
        if (resolved && !full) {
            if (rulesChanged) {
                touched.add(domRoot);
                deep = 1; // 根から下の全ての要素を解き直す（restyleContainers の容器の部分木と同じ）
            } else {
                markViewportDependent(domRoot);
            }
        }
        if (full && prevRoot != null) { // 前回の箱を渡して全ての節を解き直す（値の変わらない箱は前回の参照のまま）
            wholePass = true;
            deep = 1;
        }
        StyleSource pass = styles;
        pass.beginPass(); // 照合の結果が同じ要素の算出スタイルを、この組み立ての間だけ共有する（M3f-4）
        try {
            root = compileNode(domRoot, Style.DEFAULT, prevRoot, full, Style.NO_REINHERIT, WritingModes.HORIZONTAL);
            if (full) { // 全体を組んだ: 台帳のあふれの境目を文書の節の数に合わせる（M3f-4。全ての節を解き直すので、解いた数が節の数）
                ChangeLedger target = ledger != null ? ledger : pass.ledger();
                if (target != null) target.fitDocument(stats.restyled + stats.reinherited);
            }
            return root;
        } finally {
            pass.endPass();
            wholePass = false;
            viewportMoved = false;
            nonLocal.clear();
            deep = 0;
            self.clear();
            restyleBelow.clear();
            returned.clear();
            touched.clear();
            parentOfTouched.clear();
        }
    }

    /**
     * 掛かる規則が同じままビューポートの大きさか DPR だけが変わった: 大きさが変わったなら前回の算出値がビューポートの単位を使った要素（派生の事実
     * {@code StyleFacts.usesViewportUnits}）と、ビューポート・DPR で候補を選ぶ置換要素（{@link ReplacedInput#dependsOnViewport}）・ルート要素
     * （{@code rem} の基準を解き方に覚えさせる）を、台帳の {@code STYLE} と同じく「自身が変わった節」にする。継承値が変われば子孫は
     * 継承の打ち切りの規則で解き直される。
     */
    private void markViewportDependent(HtmlNode domRoot) {
        for (HtmlNode c : domRoot.children()) if (c.nodeType == NodeType.ELEMENT) markSelf(c, SELF_STYLE);
        java.util.ArrayDeque<BoxNode> stack = new java.util.ArrayDeque<>();
        stack.push(root);
        while (!stack.isEmpty()) {
            BoxNode b = stack.pop();
            if (b.kind != BoxKind.TEXT && b.node != null && b.style != null
                    && (viewportMoved && (b.style.facts.usesViewportUnits || pseudoUsesViewport(b)) || ReplacedInput.dependsOnViewport(b.node))) {
                markSelf(b.node.isPseudoNode() && b.node.parent() != null ? b.node.parent() : b.node, SELF_STYLE);
            }
            BoxChildren kids = b.children;
            for (int c = 0, cn = kids.chunkCount(); c < cn; c++) {
                BoxChunk ch = kids.chunk(c);
                for (int i = 0, n = ch.size(); i < n; i++) stack.push(ch.get(i));
            }
        }
    }

    /** 疑似要素の箱（{@link BoxNode#flow} にあり {@code children} には無い）がビューポートの単位を使うか。持ち主を解き直すと作り直される。 */
    private static boolean pseudoUsesViewport(BoxNode b) {
        for (BoxNode.Pseudo which : PSEUDOS) {
            BoxNode p = b.pseudoChild(which);
            if (p != null && p.style.facts.usesViewportUnits) return true;
        }
        return false;
    }

    private static final BoxNode.Pseudo[] PSEUDOS = {BoxNode.Pseudo.BEFORE, BoxNode.Pseudo.AFTER, BoxNode.Pseudo.MARKER};

    private void markSelf(HtmlNode node, int bit) {
        self.merge(node, bit, (a, b) -> a | b);
        for (HtmlNode cur = node; cur != null && touched.add(cur); cur = cur.parent()) {
            if (cur.parent() != null) parentOfTouched.add(cur.parent());
        }
    }

    /**
     * コンテナ問い合わせの 2 段目（M2b-5）: レイアウトの後で寸法が変わった容器 {@code containers} の子孫を全て解き直す（容器の寸法を読む
     * {@code @container} と {@code cqw} などの単位）。カウンタを使う文書は文書順の値を積み直すので全ての節を解き直す。
     */
    public BoxNode restyleContainers(HtmlNode domRoot, java.util.Collection<HtmlNode> containers) {
        StyleSheet sheet = styles.sheet();
        nonLocal.read(sheet);
        if (root == null || root.node != domRoot || nonLocal.counters()) return compile(domRoot, null);
        stats.reset();
        readSheet(sheet);
        counters = null;
        try {
            for (HtmlNode c : containers) {
                restyleBelow.add(c);
                for (HtmlNode cur = c; cur != null && touched.add(cur); cur = cur.parent()) {
                    if (cur.parent() != null) parentOfTouched.add(cur.parent());
                }
            }
            root = compileNode(domRoot, Style.DEFAULT, root, false, Style.NO_REINHERIT, WritingModes.HORIZONTAL);
            return root;
        } finally {
            restyleBelow.clear();
            deep = 0;
            touched.clear();
            parentOfTouched.clear();
        }
    }

    /** 凍結した世代から「自身が変わった節」と「触れられた節（祖先を含む）」を作る。全体を作り直すべき世代なら true。 */
    private boolean readLedger(ChangeLedger ledger) {
        StyleSheet sheet = styles.sheet();
        readSheet(sheet);
        nonLocal.read(sheet);
        if (ledger == null) return true;
        if (ledger.frozenOverflow()) return true;
        int n = ledger.frozenSize();
        // カウンタは文書順の非局所の状態（:has() の持ち主と capitalize の語の続きは、下で台帳の節から届く節を足す。M6f ⑩）。コンテナ問い合わせは
        // 容器の寸法が変わったときに駆動側が restyleContainers で容器の部分木を解き直す（M2b-5。容器のスタイルの変化は容器の子の解き直しとして届く）
        if (n > 0 && nonLocal.wholeTree()) return true;
        for (int i = 0; i < n; i++) {
            HtmlNode node = ledger.frozenNode(i);
            if (node == null) {
                if (ledger.frozenIs(i, ChangeKind.SCROLL)) continue; // 箱の木には効かない
                return true;
            }
            if (ledger.frozenIs(i, ChangeKind.RETURNED)) { // 規則の及ぶ範囲は、親の CHILDREN が新しい子と同じに広げる
                returned.add(node);
                markSelf(node, SELF_STYLE);
                continue;
            }
            int bit = ledger.frozenIs(i, ChangeKind.CHILDREN) ? SELF_CHILDREN
                    : ledger.frozenIs(i, ChangeKind.TEXT) ? SELF_TEXT
                    : ledger.frozenIs(i, ChangeKind.SCROLL) ? 0
                    : ledger.frozenIs(i, ChangeKind.ANCHOR) || ledger.frozenIs(i, ChangeKind.MOTION)
                    || ledger.frozenIs(i, ChangeKind.REPLACED) ? SELF_BOX : SELF_STYLE;
            if (bit == 0) continue;
            if (ledger.frozenIs(i, ChangeKind.STYLE_SUBTREE)) restyleBelow.add(node); // 子孫を全て解き直す（容器の 2 段目と同じ仕組み）
            if (bit == SELF_CHILDREN && (childListReach & InvalidationSets.REACH_PARENT_SIBLINGS) != 0 && node.parent() != null) {
                self.merge(node.parent(), CHILD_EMPTINESS, (a, b) -> a | b); // 祖父母の子（node の兄弟）を解き直す
            }
            markSelf(node, bit);
            if (bit != SELF_BOX) nonLocal.reach(node, bit == SELF_CHILDREN, bit == SELF_TEXT, markStyle, markText);
        }
        return false;
    }

    private void readSheet(StyleSheet sheet) {
        positional = sheet != null && sheet.usesPositionalSelectors();
        usesInherit = sheet != null && sheet.usesInheritKeyword();
        siblingSets = positional ? sheet.invalidationSets() : null;
        childListReach = positional ? siblingSets.childListReach() : 0;
    }

    /**
     * 節 1 つ。{@code prev} は同じ節の前回の箱（無ければ null）。{@code restyle} は親の継承値が変わった・兄弟の位置が
     * 変わったなど、この節自身を解き直すべきとき。{@code parentStyle} は親のカスケードの算出スタイル（軸を入れ替える前）、
     * {@code flow} は節を置く文脈の符号（{@link BoxNode#context}: 置く流れの書字方向と項目の印）。書字方向は祖先の継承値
     * {@code writing-mode} で決まるので、変われば祖先か自分の解き直しとして届く。{@code reinherit} は解き直しの理由が親の値の
     * 変化だけのときに変わった種類（{@link Style#inheritedChange}）で、自分の宣言がそれに依らなければ継承する群だけを作り直す（M5-10）。
     */
    private BoxNode compileNode(HtmlNode n, Style parentStyle, BoxNode prev, boolean restyle, int reinherit, int flow) {
        if (prev != null && !restyle && !touched.contains(n) && prev.context == flow) return prev; // 1. O(1) 完全スキップ
        int selfKinds = self.getOrDefault(n, 0);
        // 文字の節のスタイルは親だけで決まる（Style.forTextChild）ので、文字の節への STYLE は解き直しの理由にしない
        boolean resolve = prev == null || restyle || ((selfKinds & SELF_STYLE) != 0 && n.nodeType != NodeType.TEXT);
        Style style;
        Style starting = null; // @starting-style の始まりのスタイル（StyleSource#resolve が返す。M7-6）
        // 閉じた details の summary 以外の子は箱を作らない（HTML §15.5.? 。旧 RenderTreeBuilder と同じ。open の付け外しは details の
        // 解き直しとして届き、下の kidsRestyle で子を解き直す）。解く前に決め、描かない子は補間を始めず、描いていなかった前の箱は「前のスタイルの
        // 無い要素」として渡す（M9-4 ④。以前は種類を決める前に補間の記録へ渡し、閉じている間に @starting-style からの遷移を始めた）
        boolean closedDetailsChild = n.nodeType == NodeType.ELEMENT && n.parent() != null && n.parent().is(ElementRole.DETAILS)
                && !n.parent().hasAttribute("open") && !n.is(ElementRole.SUMMARY);
        Style shownBefore = prev != null && (prev.kind != BoxKind.NONE || prev.style.facts.displayNone) ? prev.style : null;
        boolean matched = false, reinherited = false; // 要素に掛かる規則を引き直したか・継承し直しただけか
        boolean transitionsInherited = false; // 継ぐプロパティを遷移で動かしているか（子を解き直す。M9-4 ④）
        if (n.nodeType == NodeType.TEXT) {
            style = resolve ? styles.text(parentStyle, prev != null ? prev.style : null) : prev.style;
            if (resolve) stats.restyled++;
        } else if (n.nodeType == NodeType.ELEMENT) {
            // 親の継承する値だけが変わった（M5-10）: 自分の宣言が変わった種類に依らなければ、継承しない群は前回のまま
            Style re = resolve && prev != null && reinherit != Style.NO_REINHERIT && (selfKinds & SELF_STYLE) == 0
                    ? styles.reinherit(n, prev.style, parentStyle, reinherit) : null;
            if (re != null) stats.reinherited++;
            else if (resolve) stats.restyled++;
            matched = resolve && re == null;
            reinherited = re != null;
            if (re != null || !resolve) {
                style = re != null ? re : prev.style;
            } else {
                StyleSource.Resolved r = styles.resolve(n, parentStyle, shownBefore, !closedDetailsChild);
                style = r.style();
                starting = r.starting();
                transitionsInherited = r.transitionsInherited();
            }
        } else {
            style = Style.DEFAULT;
            if (resolve) stats.restyled++;
        }
        if (prev != null) style = style.shareEqualGroups(cascaded(n, prev)); // 2. 継承の打ち切り
        // ビューポートへ overflow を伝えた要素の使用値（M8-23）
        if (n.nodeType == NodeType.ELEMENT) style = ViewportOverflow.used(n, style, parentStyle, prev != null ? prev.style : null);
        BoxKind kind = closedDetailsChild ? BoxKind.NONE : BoxKind.of(n, style, (flow & ITEM) != 0);
        // 補間の始まりはここで決める（M3d-6）: 解き直した要素の新旧の群を == で比べる。箱を作っていなかった節は初めてとして渡す
        if (resolve && n.nodeType == NodeType.ELEMENT) {
            styles.changed(n, io.github.bulixengine.core.css.MotionTable.ELEMENT,
                    prev != null && prev.kind != BoxKind.NONE ? prev.style : null, kind != BoxKind.NONE ? style : null, starting);
        }
        // 継承し直しただけで部分木が台帳に載っていない要素は、属性と子孫の DOM も前回のまま（属性の変化は自身の STYLE として届く）なので、
        // 属性の写しは前回の値（M3d-2）
        boolean domSame = reinherited && prev.kind == kind && !touched.contains(n);
        PopoverLink popover = kind == BoxKind.NONE ? null : domSame ? prev.popover() : PopoverLink.of(n); // 暗黙のアンカーの属性の写し（M2b-5）
        if (popover != null && prev != null && popover.equals(prev.popover())) popover = prev.popover();
        String text = null;
        BoxChildren children = BoxChunk.EMPTY;
        BoxNode before = null, after = null, marker = null;
        Style firstLine = null, firstLetter = null, backdrop = null;
        if (kind == BoxKind.TEXT) {
            text = TextContent.of(n, style, prev, (selfKinds & SELF_TEXT) != 0 || wholePass);
        } else if (kind != BoxKind.NONE) {
            boolean usable = prev != null && prev.kind != BoxKind.NONE && prev.kind != BoxKind.TEXT;
            boolean kidsRestyle = !usable || style.inherited != prev.style.inherited || style.inheritedPaint != prev.style.inheritedPaint
                    || style.custom != prev.style.custom
                    || (resolve && n.is(ElementRole.DETAILS)) || transitionsInherited
                    || (usable && ViewportOverflow.rootChanged(n, style, prev.style)); // body が伝えるかを決め直す（M8-23）
            // 子の解き直しの理由が継承する値の変化だけなら、子は継承し直してよい（--*・details・縦書きの文脈・容器の変化は全部を解く）
            // inherit キーワードは要素にしか効かない（文字の節のスタイルは親の継承群だけで決まる）
            boolean elemRestyle = usable && usesInherit && style != cascaded(n, prev);
            int childReinherit = (kidsRestyle || elemRestyle) && usable && style.custom == prev.style.custom
                    && !(resolve && n.is(ElementRole.DETAILS))
                    ? Style.inheritedChange(prev.style, style) : Style.NO_REINHERIT;
            boolean element = n.nodeType == NodeType.ELEMENT;
            // コンテナ問い合わせの相手（擬似要素と子孫の祖先の列。M2b-5）。容器の種類・名前が変わったら子孫を全て解き直す
            boolean deepen = element && (restyleBelow.contains(n) || (usable && containerChanged(style, prev.style)));
            if (element) styles.scope().push(n, style);
            if (deepen) deep++;
            try {
                // display: contents の要素はカウンタを当てず範囲も閉じない（子は親の子の並びの兄弟として数える。Blink・Gecko と同じ。M8-16 ⑧）
                boolean counted = counters != null && kind != BoxKind.CONTENTS;
                if (counted && element) counters.apply(n, style, MarkerBoxes.listItem(style));
                int mark = counted ? counters.mark((style.facts.containment & ComputedStyle.CONTAIN_STYLE) != 0) : 0;
                // 疑似要素: 持ち主を解き直したとき（とカウンタを使う文書）だけ作り直し、それ以外は前回の箱のまま
                boolean pseudos = element && PseudoBoxes.capable(n);
                // 寸法が変わった容器の疑似要素も解き直す（疑似要素にとっては持ち主が容器。M2b-5）
                boolean redoPseudo = resolve || counters != null || !usable || deepen || deep > 0 || (selfKinds & SELF_BOX) != 0;
                // 子が flex・grid の項目か（疑似要素も項目。M7-4c）
                int item = itemOf(kind, flow);
                if (pseudos && MarkerBoxes.listItem(style)) marker = redoPseudo ? marker(n, style, usable ? prev.marker() : null) : prev.marker();
                if (pseudos) before = redoPseudo ? pseudo(BoxNode.Pseudo.BEFORE, n, style, usable ? prev : null, item != 0) : prev.pseudoChild(BoxNode.Pseudo.BEFORE);
                int childContext = childContext(writingRoot(n, style, kind, flow), kind, flow);
                // 子の流れの書字方向・項目の印・縦書きの祖先が変わった（親の表示型など、継承値に現れない変化）なら子を解き直す
                boolean contextMoved = usable && childContext != childContext(prev.orthogonal, prev.kind, prev.context);
                if (contextMoved) kidsRestyle = true;
                if (deep > 0) kidsRestyle = true;
                if (kidsRestyle && (deep > 0 || contextMoved)) childReinherit = Style.NO_REINHERIT;
                children = n.is(ElementRole.TEXTAREA) ? PseudoBoxes.value(n, style, usable ? prev.children : BoxChunk.EMPTY)
                        : compileChildren(n, style, usable ? prev.children : null, kidsRestyle, elemRestyle, childReinherit, selfKinds, childContext);
                // 番号に依るマーカー: 子の並びが変わった・子に触れた（li の value は箱を変えない）・自分を解き直した（start・reversed）なら
                // 文書順に数え直す（カウンタを使う文書は Counters）
                // display: contents の中の項目は箱の親が数える（MarkerBoxes#renumber が中へ辿る。M7-4c）
                // 項目の部分木の中の項目も、間に一覧（counter-reset）が無ければ同じ番号の続き（M8-16 ㉑）。そこへ触れても子の並びは変わらないことがある
                if (counters == null && kind != BoxKind.CONTENTS) {
                    boolean nested = children.hasNestedOrdinals();
                    if (nested && (children.hasOrdinalMarkers() || MarkerBoxes.ownsNumbers(style)) || children.hasOrdinalMarkers()
                            && (!usable || children != prev.children || resolve || parentOfTouched.contains(n))) {
                        int[] rebuilt = {0};
                        children = MarkerBoxes.renumber(n, style, children, styles, counterStyles, rebuilt);
                        stats.rebuiltBoxes += rebuilt[0];
                    }
                }
                if (pseudos) after = redoPseudo ? pseudo(BoxNode.Pseudo.AFTER, n, style, usable ? prev : null, item != 0) : prev.pseudoChild(BoxNode.Pseudo.AFTER);
                if (pseudos && firstLineContainer(kind)) { // ::first-line（値を持つ部品の中身には当てない。値が前回と同じなら前回の参照）
                    firstLine = redoPseudo || !usable ? styles.firstLine(n, style) : prev.firstLine();
                    if (usable && firstLine != null && firstLine.equals(prev.firstLine())) firstLine = prev.firstLine();
                }
                if (pseudos && firstLineContainer(kind) && styles.usesFirstLetter()) { // ::first-letter（継承元は最初の文字を持つ箱。M8-16）
                    Style from = FirstLetterBoxes.carrierParent(before, children, after, style);
                    firstLetter = from != null ? styles.firstLetter(n, from) : null;
                    if (usable && firstLetter != null && firstLetter.equals(prev.firstLetter())) firstLetter = prev.firstLetter();
                }
                if (element && topLayerCapable(n, popover)) { // ::backdrop（描画だけが読む。値が前回と同じなら前回の参照）
                    backdrop = redoPseudo || !usable ? styles.backdrop(n, style) : prev.backdrop();
                    if (usable && backdrop != null && backdrop.equals(prev.backdrop())) backdrop = prev.backdrop();
                }
                if (counted) counters.release(mark);
            } finally {
                if (deepen) deep--;
                if (element) styles.scope().pop();
            }
        }
        // 置換要素の大きさの入力（属性・選択肢の文字）の写し。値が前回と同じなら前回の参照（属性だけの変化も箱の変化として下流へ届く）
        ReplacedInput replaced = kind == BoxKind.NONE || kind == BoxKind.TEXT ? null
                : domSame ? prev.replaced() : ReplacedInput.of(n, styles.viewportW(), styles.viewportH(), styles.devicePixelRatio(), images);
        if (replaced != null && prev != null && replaced.equals(prev.replaced())) replaced = prev.replaced();
        // 覚えたスクロール量（G8。全て 0 なら載せない。値が前回と同じなら前回の参照）
        RememberedScroll anchorScroll = kind == BoxKind.NONE || n.nodeType != NodeType.ELEMENT ? null : remembered.get(n);
        if (anchorScroll != null && anchorScroll.zero()) anchorScroll = null;
        if (anchorScroll != null && prev != null && anchorScroll.equals(prev.anchorScroll())) anchorScroll = prev.anchorScroll();
        // Top Layer の表示順（M9-2A。対話状態の写し。開閉・開き直しは対話状態の変化として台帳がこの節を届ける）
        int topLayer = kind == BoxKind.NONE || n.nodeType != NodeType.ELEMENT || !topLayerCapable(n, popover) ? 0 : topLayerOrder(n);
        // 背景・マスクの画像の大きさと SVG の文書（M9-3B。置換要素と同じビューの読み方から。画像が届いたらビューが REPLACED で知らせる）
        // 描画が読む DOM の値（M3b-1・決定 F。値が前回と同じなら前回の参照。属性だけの変化も最新の箱の変化として描画へ届く）
        DomValues values = kind == BoxKind.NONE ? DomValues.NONE
                : DomValues.of(n, styles.sheet(), matched, images, prev != null ? prev.values : null);
        // 文書の中の <clipPath>・<mask> の参照先の写し（M9-3B ②。参照先が変わったら PaintReferences#stale が作り直させる）。inline の <svg> が
        // 部分木の外から引いた id も覚える（引いた要素が変われば <svg> を写し直す）
        SvgReference clipRef = kind == BoxKind.NONE || kind == BoxKind.TEXT || n.nodeType != NodeType.ELEMENT
                ? null : domSame ? prev.extras.clip() : references.track(n, style, values.svg() != null ? values.svg().outsideIds() : null);
        LayerImages layerImages = kind == BoxKind.NONE || kind == BoxKind.TEXT ? null
                : domSame ? prev.extras.images() : LayerImages.of(style, firstLine, firstLetter, images, resolveReference, prev != null ? prev.extras.images() : null);
        BoxExtras extras = BoxExtras.of(replaced, marker, MarkerBoxes.NO_ORDINAL, TableBoxes.spanOf(n, kind, BoxNode.Pseudo.NONE), popover,
                firstLine, firstLetter, backdrop, topLayer, anchorScroll, layerImages, clipRef, prev != null ? prev.extras : null);
        // 走っている補間の重ねの文脈（M3g-7。集合が変わった節は台帳の MOTION で届く）
        boolean motionStacking = kind != BoxKind.NONE && n.nodeType == NodeType.ELEMENT
                && stackingMotion.has(n, io.github.bulixengine.core.css.MotionTable.ELEMENT);
        // 書字方向の根（M8-2）: 座標の写し方が置かれた流れと違う箱は自分の書字方向で組む（スタイルは物理のまま。レイアウトが論理の軸で読む）
        int orth = kind == BoxKind.NONE ? 0 : writingRoot(n, style, kind, flow);
        boolean freshLayout = viewportMoved && style.facts.usesViewportUnits;
        if (n.parent() == null && kind != BoxKind.NONE) style = ViewportOverflow.viewport(children, prev != null ? prev.style : null); // M8-23
        if (prev != null && !freshLayout && style == prev.style && orth == prev.orthogonal && flow == prev.context
                && kind == prev.kind && text == prev.text && children == prev.children
                && extras == prev.extras && before == prev.pseudoChild(BoxNode.Pseudo.BEFORE) && after == prev.pseudoChild(BoxNode.Pseudo.AFTER)
                && values == prev.values && motionStacking == prev.motionStacking && prev.sameIdentity(n)) return prev;
        stats.rebuiltBoxes++;
        return new BoxNode(n, style, kind, text, children, BoxNode.Pseudo.NONE, before, after, extras, prev != null ? prev.flow : null,
                flow, orth, values, motionStacking, prev != null && !freshLayout ? prev.layout : null);
    }

    /**
     * 書字方向 {@code context} の流れ（文脈の符号の下位 4 ビット）に置かれた要素の書字方向の根の符号（{@link BoxNode#orthogonal}。根でなければ 0）。
     * 根は座標の写し方（{@link WritingModes#coordinates}）が流れと違うブロックコンテナ・flex・grid・表の箱（CSS Writing Modes 4 §3.1。置換要素と
     * 疑似要素は根にならない）。絶対・固定位置の箱は包含ブロックが親の流れの外（書字方向の違う祖先）にあり得るので、縦書きが関わる
     * なら（自分が縦書きか、縦書きの流れの祖先がある {@link #VERTICAL_ABOVE}）流れと同じ写し方でも根の候補にする（組むときの書字方向と
     * 比べて受け持つかを決めるのは {@code OrthogonalFlow#adapts}）。M8-5 ③: 以前は自分が縦書きの箱だけで、縦書きの包含ブロックの中に
     * 横書きの親を挟んで置いた横書きの絶対位置の箱は根にならず、縦書きの軸で組まれていた（作り直しでも誤り）。
     */
    private static int writingRoot(HtmlNode n, Style style, BoxKind kind, int context) {
        if (n.nodeType != NodeType.ELEMENT || n.isPseudoNode() || !rootCandidate(kind)) return 0;
        if (n.definition().atomic()) return 0; // 置換要素・部品は根にならない
        int own = WritingModes.flowOf(style.inherited.writingMode), flow = context & 0x0F;
        if (WritingModes.coordinates(own) != WritingModes.coordinates(flow)) return BoxNode.WRITING_ROOT | own;
        var pos = style.box.position;
        boolean positioned = pos == io.github.bulixengine.core.css.model.Position.ABSOLUTE
                || pos == io.github.bulixengine.core.css.model.Position.FIXED;
        return positioned && (own != WritingModes.HORIZONTAL || (context & VERTICAL_ABOVE) != 0) ? BoxNode.WRITING_ROOT | own : 0;
    }

    /**
     * 根の符号 {@code orth}・種類 {@code kind}・文脈 {@code context} の箱が子へ渡す文脈の符号: 子を置く流れの書字方向（{@link #childFlow}）・
     * 項目の印（{@link #itemOf}）・縦書きの祖先の印（{@link #VERTICAL_ABOVE}。自分の文脈が持つか、子を置く流れが縦書き）。
     */
    private static int childContext(int orth, BoxKind kind, int context) {
        int flow = childFlow(orth, context);
        boolean vertical = (context & VERTICAL_ABOVE) != 0 || WritingModes.isVertical(flow);
        return flow | itemOf(kind, context) | (vertical ? VERTICAL_ABOVE : 0);
    }

    /** 書字方向の根になれる箱の種類（ブロックコンテナ・flex・grid・表）。 */
    private static boolean rootCandidate(BoxKind k) {
        return switch (k) {
            case BLOCK, INLINE_BLOCK, FLEX, INLINE_FLEX, GRID, INLINE_GRID, TABLE, INLINE_TABLE -> true;
            default -> false;
        };
    }

    /** 根の符号 {@code orth}・文脈 {@code context} の箱の子を置く流れの書字方向（根は自分の書字方向、他は置かれた流れのまま）。 */
    private static int childFlow(int orth, int context) {
        return orth != 0 ? orth & 0x0F : context & 0x0F;
    }

    /** 要素 {@code n} の Top Layer の表示順の番号（文書の対話状態が振る。文書に無い・入っていなければ 0）。 */
    private static int topLayerOrder(HtmlNode n) {
        return n.getOwnerDocument() instanceof io.github.bulixengine.core.dom.node.HtmlDocument doc && doc.interactionState() != null
                ? doc.interactionState().topLayerOrder(n) : 0;
    }

    /** {@code ::backdrop} を持てる要素（Top Layer に入る {@code dialog}・{@code popover}。属性は写し {@code popover} から読む）。 */
    private static boolean topLayerCapable(HtmlNode n, PopoverLink popover) {
        return "dialog".equals(n.tag) || (popover != null && popover.popover());
    }

    /** {@code ::first-line} を持てるブロックコンテナ（ブロック・インラインブロック・表のセルと見出し。旧 {@code LayoutBox.isFirstLineContainer}）。 */
    private static boolean firstLineContainer(BoxKind kind) {
        return kind == BoxKind.BLOCK || kind == BoxKind.INLINE_BLOCK || kind == BoxKind.TABLE_CELL || kind == BoxKind.TABLE_CAPTION;
    }

    /**
     * リスト項目のマーカー。番号はカウンタを使う文書なら {@code Counters} の値、それ以外は前回の番号（無ければ 1）を仮に使い、親が
     * {@link MarkerBoxes#renumber} で直す。
     */
    private BoxNode marker(HtmlNode owner, Style style, BoxNode prev) {
        int ordinal = counters != null ? counters.value(Counters.LIST_ITEM)
                : prev != null && prev.ordinal() != MarkerBoxes.NO_ORDINAL ? prev.ordinal() : 1;
        BoxNode b = MarkerBoxes.build(owner, BoxNode.Pseudo.MARKER, style, prev, styles, counters, counterStyles, ordinal, images);
        if (b != null && b != prev) stats.rebuiltBoxes += 2;
        return b;
    }

    /** 疑似要素 {@code which} の箱。{@code item} は持ち主の箱が flex・grid のコンテナ（疑似要素が項目）か（M7-4c）。 */
    private BoxNode pseudo(BoxNode.Pseudo which, HtmlNode owner, Style style, BoxNode prevOwner, boolean item) {
        BoxNode prev = prevOwner != null ? prevOwner.pseudoChild(which) : null;
        StyleSource.Resolved resolved = styles.pseudo(owner, style, which == BoxNode.Pseudo.AFTER, prev != null ? prev.style : null);
        BoxNode b = PseudoBoxes.build(which, owner, resolved, prev, styles, counters, counterStyles, viewportMoved, item, images);
        int kind = which == BoxNode.Pseudo.AFTER ? io.github.bulixengine.core.css.MotionTable.AFTER
                : io.github.bulixengine.core.css.MotionTable.BEFORE;
        // 疑似要素の補間の始まり（M3d-6）。初めて作る疑似要素は @starting-style のスタイルから（M9-4 ④）
        if (b != prev) styles.changed(owner, kind, prev != null ? prev.style : null, b != null ? b.style : null,
                b != null && resolved != null ? resolved.starting() : null);
        if (b != null) b = b.withMotionStacking(stackingMotion.has(owner, kind)); // 走っている補間の重ねの文脈（M3g-7）
        if (b != null && b != prev) stats.rebuiltBoxes++;
        return b;
    }

    /**
     * 種類 {@code kind}・文脈 {@code context} の箱の子に足す項目の印（{@link #ITEM}。flex・grid のコンテナの子と、項目の文脈にある
     * {@code display: contents} の子。それ以外は 0）。
     */
    private static int itemOf(BoxKind kind, int context) {
        return kind.flexContainer() || kind.gridContainer() || (kind == BoxKind.CONTENTS && (context & ITEM) != 0) ? ITEM : 0;
    }

    /** 容器の種類・名前が変わったか（非継承なので子の解き直しとして届かない。子孫のコンテナ問い合わせの相手が変わる）。 */
    private static boolean containerChanged(Style a, Style b) {
        return a.rare.containerType != b.rare.containerType || !java.util.Objects.equals(a.rare.containerName, b.rare.containerName);
    }

    /**
     * 前回の箱 {@code prev} の、子へ渡したスタイル: 文書の根の箱は {@link Style#DEFAULT}（箱が持つのはビューポートの値 {@link ViewportOverflow#viewport}。
     * 子の {@code inherit} がビューポートの値を読まない。M8-23）、他は箱のスタイル。
     */
    private static Style cascaded(HtmlNode n, BoxNode prev) {
        return n.parent() == null ? Style.DEFAULT : prev.style;
    }

    /** 子の並び。前回の並びのチャンクのうち、DOM の並びが同じで触れられていないものは参照のまま使う。 */
    private BoxChildren compileChildren(HtmlNode p, Style pStyle, BoxChildren prevKids, boolean parentChanged, boolean elemRestyle,
                                        int reinherit, int selfKinds, int flow) {
        List<HtmlNode> dom = p.children();
        int n = dom.size();
        if (prevKids == null) {
            List<BoxNode> fresh = new ArrayList<>(n);
            for (int i = 0; i < n; i++) fresh.add(compileNode(dom.get(i), pStyle, null, true, Style.NO_REINHERIT, flow));
            BoxChildren out = BoxChildren.of(fresh);
            if (out.chunkCount() > 1) stats.rebuiltChunks += out.chunkCount();
            return out;
        }
        boolean childListChanged = (selfKinds & SELF_CHILDREN) != 0, emptiness = (selfKinds & CHILD_EMPTINESS) != 0;
        boolean restyleAll = parentChanged || emptiness; // 子の :empty は親の兄弟（この子の並び）の照合を変える
        if (emptiness) reinherit = Style.NO_REINHERIT;
        boolean anyTouched = parentOfTouched.contains(p);
        if (!restyleAll && !elemRestyle && !childListChanged && !anyTouched) return prevKids;
        // 位置のセレクタ: 子の並びの変わった所から規則が届く子 [lo, hi) を解き直す（M5-13）
        long reach = positional && childListChanged && !emptiness ? SiblingWindow.of(dom, prevKids, siblingSets, returned) : 0;
        int lo = (int) (reach >>> 32), hi = (int) reach;
        // 規則が子の子孫に及ぶなら、子の部分木を全て解き直す（深さの数え方は容器の 2 段目と同じ。例外のときは compile が 0 に戻す）
        boolean subtrees = lo < hi && (childListReach & InvalidationSets.REACH_CHILD_SUBTREES) != 0;
        boolean emptySubtrees = emptiness && (childListReach & InvalidationSets.REACH_PARENT_SIBLING_SUBTREES) != 0;
        if (emptySubtrees) deep++;
        boolean chunked = prevKids.chunkCount() > 1;
        List<BoxChunk> out = new ArrayList<>(prevKids.chunkCount() + 1);
        List<BoxNode> pending = new ArrayList<>();
        int d = 0;
        for (int k = 0, kc = prevKids.chunkCount(); k < kc; k++) {
            BoxChunk c = prevKids.chunk(k);
            if (!restyleAll && !elemRestyle && (d + c.size() <= lo || d >= hi) && chunkIntact(c, dom, d, anyTouched)) {
                flush(pending, out, chunked);
                out.add(c);
                if (chunked) stats.reusedChunks++;
                d += c.size();
                continue;
            }
            int end = anchorIndex(dom, d, prevKids, k + 1, p);
            int base = pending.size();
            for (int i = d; i < end; i++) {
                HtmlNode ch = dom.get(i);
                boolean in = i >= lo && i < hi;
                if (in && subtrees) deep++;
                pending.add(compileNode(ch, pStyle, previous(c, ch, i - d), restyleAll || in || (elemRestyle && ch.nodeType == NodeType.ELEMENT),
                        in ? Style.NO_REINHERIT : reinherit, flow));
                if (in && subtrees) deep--;
            }
            if (c.sameItems(pending, base)) { // 中身が前回と同じ: チャンクも同じ参照
                for (int i = pending.size() - 1; i >= base; i--) pending.remove(i);
                flush(pending, out, chunked);
                out.add(c);
                if (chunked) stats.reusedChunks++;
            }
            d = end;
        }
        for (int i = d; i < n; i++) pending.add(compileNode(dom.get(i), pStyle, null, true, Style.NO_REINHERIT, flow)); // 末尾に足された子
        if (emptySubtrees) deep--;
        flush(pending, out, chunked);
        if (out.size() == prevKids.chunkCount()) {
            boolean same = true;
            for (int k = 0; k < out.size() && same; k++) same = out.get(k) == prevKids.chunk(k);
            if (same) return prevKids;
        }
        BoxChildren result = BoxChildren.ofChunks(out);
        if (!chunked && result.chunkCount() > 1) stats.rebuiltChunks += result.chunkCount();
        return result;
    }

    /** チャンク {@code c} の中の、節 {@code n} の前回の箱（無ければ null）。文書から外れて戻った節は、前の箱も続いていた補間も持たない。 */
    private BoxNode previous(BoxChunk c, HtmlNode n, int hint) {
        if (returned.isEmpty() || !returned.contains(n)) return c.find(n, hint);
        styles.forget(n);
        return null;
    }

    /** チャンク {@code c} の子が DOM の {@code d} から同じ節の並びで続き、どれも触れられていないか。 */
    private boolean chunkIntact(BoxChunk c, List<HtmlNode> dom, int d, boolean anyTouched) {
        int size = c.size();
        if (d + size > dom.size()) return false;
        for (int i = 0; i < size; i++) {
            HtmlNode node = c.get(i).node;
            if (dom.get(d + i) != node) return false;
            if (anyTouched && touched.contains(node)) return false;
        }
        return true;
    }

    /**
     * DOM の {@code d} 以降で、{@code from} 番目以降のチャンクの（今も {@code p} の子である）先頭の節が現れる位置。
     * 無ければ DOM の末尾。並べ替えで前へ動いた節は見つからないので、次の候補へ進む。
     */
    private static int anchorIndex(List<HtmlNode> dom, int d, BoxChildren prevKids, int from, HtmlNode p) {
        int n = dom.size();
        for (int k = from, kc = prevKids.chunkCount(); k < kc; k++) {
            BoxChunk c = prevKids.chunk(k);
            for (int j = 0, cs = c.size(); j < cs; j++) {
                HtmlNode a = c.get(j).node;
                if (a.parent() != p) continue;
                for (int i = d; i < n; i++) if (dom.get(i) == a) return i;
            }
        }
        return n;
    }

    /** 作り直した子をチャンクにして {@code out} へ足す（{@link BoxChildren#MAX_CHUNK} 以下は 1 個、超えたら 32 ずつ）。 */
    private void flush(List<BoxNode> pending, List<BoxChunk> out, boolean chunked) {
        int n = pending.size();
        if (n == 0) return;
        if (n <= BoxChildren.MAX_CHUNK) {
            out.add(new BoxChunk(pending.toArray(new BoxNode[0])));
            if (chunked) stats.rebuiltChunks++;
        } else {
            for (int from = 0; from < n; from += BoxChildren.CHUNK) {
                out.add(new BoxChunk(pending.subList(from, Math.min(n, from + BoxChildren.CHUNK)).toArray(new BoxNode[0])));
                if (chunked) stats.rebuiltChunks++;
            }
        }
        pending.clear();
    }
}
