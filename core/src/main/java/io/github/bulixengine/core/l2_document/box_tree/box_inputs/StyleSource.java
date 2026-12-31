package io.github.bulixengine.core.l2_document.box_tree.box_inputs;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_types.ContainerScope;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.DeclaredMotion;
import io.github.bulixengine.core.l2_document.css.GeneratedContentStyles;
import io.github.bulixengine.core.l2_document.css.selector_matching.PseudoType;
import io.github.bulixengine.core.l2_document.css.selector_matching.SelectorMatcher;
import io.github.bulixengine.core.l2_document.css.stylesheet.MatchedRules;
import io.github.bulixengine.core.l2_document.css.animation.MotionTable;
import io.github.bulixengine.core.l2_document.css.computed_style.ParentChange;
import io.github.bulixengine.core.l2_document.css.stylesheet.RuleChanges;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.StyleResolver;
import io.github.bulixengine.core.l2_document.css.animation.StyleAnimator;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitBasis;
import io.github.bulixengine.core.l2_document.css.element_state.ContainerBox;
import io.github.bulixengine.core.l2_document.css.element_state.StateLookup;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import java.util.Map;

/**
 * 要素 1 つの算出スタイルを解く（Engine v3 BX-170）。{@code BoxTreeCompiler} は「この節を解き直すべきか」だけを決め、
 * 解き方はここに閉じる。BX-160 のカスケード（{@link StyleResolver}）をそのまま呼ぶ。
 *
 * <p>ルート要素（{@code html}）の文字の大きさと行の高さ（{@code rem} / {@code rlh} の基準）は、ルート要素を解いたときに
 * この実例が覚える（1 ビューに閉じた状態。プロセス共有はしない）。</p>
 */
public final class StyleSource {
    private final StyleSheet sheet;
    private final StateLookup lookup;
    /** カスケードが読む問い合わせ先: 要素の状態は {@link #lookup}、コンテナ問い合わせはコンパイル中の祖先の列（BX-179）。 */
    private final ContainerScope scope;
    private final Map<String, String> env;
    private final int viewportW, viewportH;
    private final float devicePixelRatio;
    private final io.github.bulixengine.core.l1_base.text.text_types.FontResolver glyphFonts;
    /** 構築した時に掛かっていた規則（{@code @media} の有効・無効。規則の並びの位置の集合で、値で比べる）。 */
    private final java.util.BitSet activeRules;
    private float rootFontSize = UnitBasis.DEFAULT_FONT_SIZE;
    private float rootLineHeight = Style.DEFAULT.inherited.rootLineHeightPx;
    /** 全体を作り直すフレームだけ持つ、作り直す前の要素の算出スタイル（トランジションの始まりの入力。{@link #history}）。 */
    private Map<HtmlNode, Style> history;
    /**
     * 1 回の箱の木の組み立ての間だけ持つ、照合の結果が同じ要素の算出スタイルの共有（BX-289。計画書 §2.3 の L2）: 鍵は
     * {@link SharedStyleKey}（親の {@link Style} {@code ==}・照合の結果 {@link MatchedRules}・寸法の容器 {@code ==}）。
     * 組み立ての外と、組み立ての中でまだ何も解いていない間は null（前のフレームへ持ち越さない。環境・ビューポート・ルートの文字の大きさは
     * 組み立ての間は変わらない）。
     */
    private Map<SharedStyleKey, Style> sharing;
    /** 箱の木の組み立ての中か（{@link #beginPass}・{@link #endPass}。{@link #sharing} は最初に解いた要素で作る）。 */
    private boolean inPass;
    /**
     * 要素を解いた結果（{@link #resolve}）: 算出スタイルと、前のスタイルの無い要素の {@code @starting-style} の始まりのスタイル
     * （BX-318B。無ければ null）。始まりのスタイルは呼び手が {@link #changed} へ渡す（BX-328。以前は直近の要素の 1 枠に覚えて暗黙に渡した）。
     * {@code transitionsInherited} は要素が継ぐプロパティを遷移で動かしているか（{@link StyleAnimator#afterChangeParent}）: 呼び手は子を解き直す
     * （遷移を始めたフレームの今の値は変化の前と同じなので、継ぐ値の変化として子へ届かない。子は親の遷移を除いた値で遷移を始める。BX-329 ④）。
     */
    public record Resolved(Style style, Style starting, boolean transitionsInherited) {}

    /**
     * 共有の鍵（{@link #sharing}）。1 回の組み立ての間だけの記憶なので、その間に変わらない入力は入れない。
     *
     * <p>将来の鍵（BX-355 の算出値の共有）: フレームをまたいで持つなら、環境（{@link #env}）・ビューポートの大きさ・字を測る書体の解決も入れる。根の字の大きさと
     * 根の行の高さは、親のスタイルの継承の群が持つので要らない。</p>
     */
    private record SharedStyleKey(Style parent, MatchedRules matched, ContainerBox container, String language) {
        @Override
        public boolean equals(Object o) {
            return o instanceof SharedStyleKey k && k.parent == parent && k.container == container
                    && java.util.Objects.equals(k.language, language) && k.matched.equals(matched);
        }

        @Override
        public int hashCode() {
            return ((System.identityHashCode(parent) * 31 + matched.hashCode()) * 31 + System.identityHashCode(container)) * 31
                    + java.util.Objects.hashCode(language);
        }
    }

    /** 箱の木の組み立てを始める。 */
    public void beginPass() {
        inPass = true;
        scope.beginPass();
    }

    /** 箱の木の組み立てを終える（{@link #sharing} を捨てる）。 */
    public void endPass() {
        inPass = false;
        sharing = null;
        scope.endPass();
    }

    /**
     * {@code glyphFonts} はビューが字を測る書体の解決（{@code ch}・{@code ex} の基準。BX-308 ②。null ならホストが入れた解決か 0.5em）。
     * 比べる側（ゼロから作る・増分）が同じ書体で解くよう、書体を渡さない口は置かない。
     */
    public StyleSource(StyleSheet sheet, StateLookup lookup, Map<String, String> env, int viewportW, int viewportH,
                       io.github.bulixengine.core.l1_base.text.text_types.FontResolver glyphFonts) {
        this.glyphFonts = glyphFonts;
        this.sheet = sheet;
        this.lookup = lookup != null ? lookup : SelectorMatcher.STATIC_ATTRIBUTES;
        this.scope = new ContainerScope(this.lookup);
        this.env = env != null ? env : Map.of();
        this.viewportW = viewportW;
        this.viewportH = viewportH;
        // 置換要素の画像の候補（srcset）を選ぶ DPR。@media (resolution) と同じシートの環境の値（DPR が変わればビューが解き方を差し替える）
        this.devicePixelRatio = sheet != null && sheet.mediaEnvironment().resolution() > 0f ? sheet.mediaEnvironment().resolution() : 1f;
        this.activeRules = new java.util.BitSet();
        if (sheet != null) {
            var rules = sheet.rules();
            for (int i = 0, n = rules.size(); i < n; i++) if (rules.get(i).mediaActive) activeRules.set(i);
        }
    }

    public StyleSheet sheet() { return sheet; }

    /** 診断: {@code node} に掛かる規則を、今の状態（ホバー・フォーカス・容器）で照らし直す（{@code Inspector}。フレームは読まない。BX-362C）。 */
    public io.github.bulixengine.core.l2_document.css.stylesheet.MatchedRules matchedRules(HtmlNode node) {
        return StyleResolver.matchElement(node, sheet, scope);
    }
    public int viewportW() { return viewportW; }
    public int viewportH() { return viewportH; }
    /** 画像の候補を選ぶ DPR（1 CSS px の画素数。BX-323B ②）。 */
    public float devicePixelRatio() { return devicePixelRatio; }

    /** {@code before} から替わった、掛かる規則（シートと、構築した時の {@code @media} の有効・無効で比べる。{@code RestyleTargets}）。 */
    public RuleChanges changesFrom(StyleSource before) {
        return RuleChanges.between(before.sheet, before.activeRules, sheet, activeRules);
    }

    /** 要素の算出スタイル。{@code parent} は親の {@link Style}（根の直下は {@link Style#DEFAULT}）。 */
    public Style element(HtmlNode node, Style parent) {
        return resolve(node, parent, null, null, true).style();
    }

    /**
     * 要素の算出スタイル。{@code before} は前回の算出スタイル（アニメーションの値を含む。初めてなら null）。トランジションと
     * {@code @keyframes} の値（{@link StyleAnimator}。時刻は {@link InteractionState#animationTimeMs} で注入できる）を目標値に重ねる
     * （計画書 §3.4.2-5。旧 {@code RenderPipeline.animationValues} と同じ規則で、opacity・transform・色は描画の側）。動いている節は
     * 駆動側が毎フレーム {@link #appendAnimating} で台帳へ {@code STYLE} を足す（入口は台帳 1 本）。前のスタイルの無い要素の
     * {@code @starting-style} の始まりのスタイルも返す（呼び手が {@link #changed} へ渡す）。{@code rendered} が偽の要素（閉じた
     * {@code details} の {@code summary} 以外の子。箱を作らない）は補間を始めず、走っている補間を捨てる（BX-329 ④。{@code display: none} と同じ。
     * 以前は描かない間に {@code @starting-style} からの遷移を始め、開いたときには終わっていた・別の時計の時刻で始まって止まった）。
     *
     * <p>{@code prior} は前回の箱のスタイル（無ければ null）。値の同じ群は前回の実体へ寄せる（{@link Style#shareEqualGroups}）。寄せた後の実体を
     * {@link #sharing} に置くので、同じ規則の兄弟は寄せた後も 1 つの実体を分け合い、その子の鍵（親の {@code ==}）も当たる（BX-399A）。</p>
     */
    public Resolved resolve(HtmlNode node, Style parent, Style before, Style prior, boolean rendered) {
        if (before == null && history != null) before = history.get(node);
        Style p = parent != null ? parent : Style.DEFAULT;
        boolean isRoot = isRoot(node);
        float rootFont = isRoot ? UnitBasis.DEFAULT_FONT_SIZE : rootFontSize;
        float rootLh = isRoot ? Style.DEFAULT.inherited.rootLineHeightPx : rootLineHeight;
        MatchedRules matched = StyleResolver.matchElement(node, sheet, scope);
        ContainerBox container = scope.nearestSizeContainer(node.parent()); // cqw などの単位の基準
        String ownLang = io.github.bulixengine.core.l2_document.css.selector_matching.ElementLanguage.own(node);
        // hidden 属性は UA の規則（[hidden] { display: none }）が受け持ち、作者の CSS が上書きできる（BX-325 ⑤。以前はカスケードの後に
        // display: none を強制して作者の値を壊していた）。照合の結果が同じで親・容器・言語が同じ要素は、算出スタイルが同じ（宣言は規則と組の不変の前処理）。ルート要素は rem の基準を決めるので解く
        SharedStyleKey key = inPass && !isRoot && matched.shareable() ? new SharedStyleKey(p, matched, container, ownLang) : null;
        if (key != null && sharing == null) sharing = new java.util.HashMap<>();
        Style shared = key != null ? sharing.get(key) : null;
        ComputedStyle cs = null;
        if (shared == null) {
            io.github.bulixengine.core.l2_document.css.computed_style.StyleTable raw = StyleResolver.cascadeElement(matched, node, p, sheet);
            cs = computed(raw, p, isRoot, rootFont, rootLh, container, ownLang);
        }
        // 前のスタイルが無い（初めて・display: none だった）要素は、@starting-style の規則を加えて解いたスタイルを遷移の始まりにする
        // （CSS Transitions 2 §3.2。BX-318B）。規則が無い・当たらない要素は解き直さない
        Style start = null;
        if (rendered && sheet != null && sheet.usesStartingStyle() && (before == null || before.facts.displayNone) && !node.isPseudoNode()) {
            start = starting(node, matched, p, rootFont, rootLh, container, ownLang);
            if (start != null) before = start;
        }
        StyleAnimator anim = animator();
        if (anim != null && !rendered) anim.forget(node);
        if (anim != null && rendered && sheet != null && !node.isPseudoNode()) {
            double now = ((InteractionState) lookup).animationTimeMs();
            ComputedStyle target = cs != null ? cs : new ComputedStyle(shared);
            // 遷移を始めるかは、親の遷移を除いた値から継いだスタイル（after-change style）で比べる（CSS Transitions 1 §3。BX-329 ④）。親が継ぐ値を
            // 遷移で動かしている間に遷移を宣言した子だけ、親の目標のスタイルのもとで解き直す（動いている量に比例。決定 Y）
            Style parentAfter = DeclaredMotion.transitions(target.typed().visual) ? anim.afterChangeParent(node.parent()) : null;
            if (parentAfter != null) {
                target = computed(StyleResolver.cascadeElement(matched, node, parentAfter, sheet), parentAfter, isRoot, rootFont, rootLh, container, ownLang);
            }
            anim.observe(node, before == null ? null : new ComputedStyle(before), target, sheet.keyframes, now);
            Map<String, String> values = anim.sample(node, now);
            // 文字色が動いている（自分か色を継いだ祖先の遷移・キーフレーム。描画の側のチャネル）間は、currentcolor を使う見える値をその時刻の色で
            // 解く（BX-329 ④。以前は目標の色で解き、枠・影・色の関数は始めから終点の色だった）
            io.github.bulixengine.core.l2_document.css.computed_style.StyleTable animated = null;
            Map<String, String> derived = Map.of();
            io.github.bulixengine.core.l2_document.css.animation.MotionTable.MovingColor moving = anim.tracksColor() && io.github.bulixengine.core.l2_document.css.animation.CurrentColorDependents.mayUse(target.typed())
                    ? anim.movingColor(node, target.typed().inheritedPaint.color, now) : null;
            if (moving != null) {
                animated = StyleResolver.cascadeElement(matched, node, p, sheet);
                derived = io.github.bulixengine.core.l2_document.css.animation.CurrentColorDependents.overrides(animated, moving.colorText());
                if (derived.isEmpty()) moving = null;
            }
            anim.followColor(node, moving, target);
            if (!values.isEmpty() || !derived.isEmpty()) { // 動いている: 目標値の宣言にアニメーションの値を重ねて解き直す（要素の値なので共有しない）
                if (animated == null) animated = StyleResolver.cascadeElement(matched, node, p, sheet);
                derived.forEach(animated::put);
                values.forEach(animated::put);
                cs = computed(animated, p, isRoot, rootFont, rootLh, container, ownLang);
                shared = null;
                key = null;
            }
        }
        boolean inheritedMoving = anim != null && rendered && anim.afterChangeParent(node) != null;
        if (shared != null) { // 共有はルート要素でない
            Style settled = shared.shareEqualGroups(prior);
            if (settled != shared) sharing.put(key, settled); // 値は同じ。前回の実体を分け合う兄弟の続きが、次から同じ実体を受け取る
            return new Resolved(settled, start, inheritedMoving);
        }
        if (isRoot) {
            rootFontSize = cs.fontSizePx();
            rootLineHeight = cs.lineHeightPx();
        }
        Style out = Style.of(cs, p).shareEqualGroups(prior);
        if (key != null) sharing.put(key, out);
        return new Resolved(out, start, inheritedMoving);
    }

    /** カスケードの結果 {@code table}（所有権を渡す）の算出スタイル。{@code rootFont}・{@code rootLh} は {@code rem}・{@code rlh} の基準（ルート要素なら初期値）。 */
    private ComputedStyle computed(io.github.bulixengine.core.l2_document.css.computed_style.StyleTable table, Style parent, boolean isRoot, float rootFont, float rootLh,
                                   ContainerBox container, String ownLang) {
        return StyleResolver.finalizeComputedStyleOwned(table, sheet, env, parent, parent.inherited.fontSize, rootFont, rootLh, viewportW, viewportH,
                container, glyphFonts, ownLang, isRoot);
    }

    /**
     * {@code @starting-style} の規則を加えた照合で解いた要素のスタイル（遷移の始まり）。当たる {@code @starting-style} の規則が無ければ null。
     * 照合の結果 {@code matched}（普段の規則）と同じなら当たっていない。
     */
    private Style starting(HtmlNode node, MatchedRules matched, Style parent, float rootFont, float rootLh, ContainerBox container, String ownLang) {
        MatchedRules withStarting = StyleResolver.matchStartingStyle(node, sheet, scope);
        if (withStarting.equals(matched)) return null;
        io.github.bulixengine.core.l2_document.css.computed_style.StyleTable raw = StyleResolver.cascadeElement(withStarting, node, parent, sheet);
        ComputedStyle cs = computed(raw, parent, isRoot(node), rootFont, rootLh, container, ownLang);
        return cs.facts().displayNone ? null : Style.of(cs, parent);
    }

    /**
     * 前回の箱の木を捨てて全体を作り直すフレームで、作り直す前の要素の算出スタイルを渡す（null で外す）。前回の箱が無いと
     * トランジションの始まり（{@link StyleAnimator#observe} の前の値）が見えず、遷移の途中のフレームが終点へ飛ぶため。
     */
    public void history(Map<HtmlNode, Style> before) {
        this.history = before;
    }

    /**
     * 解き直した節 {@code node}（{@code pseudo} は {@link MotionTable#ELEMENT} ほかの疑似要素の種類）のスタイルが {@code before}（初めて・箱を
     * 作っていなかったなら null）から {@code after}（箱を作らなくなったなら null）に変わったことを、補間の書き手へ渡す（BX-282・BX-329 ⑦: 描画の
     * 側のチャネルの曲線を、再スタイルで動かすプロパティと同じ書き手が同じ時刻 {@link InteractionState#animationTimeMs} に始める）。全体を作り直す
     * フレームは、作り直す前の値（{@link #history}）を旧い値にする。{@code starting} は {@link #resolve} が返した {@code @starting-style} の
     * 始まりのスタイル（無ければ null）。
     */
    public void changed(HtmlNode node, int pseudo, Style before, Style after, Style starting) {
        if (!(lookup instanceof InteractionState is)) return;
        if (before == null && history != null && pseudo == MotionTable.ELEMENT) before = history.get(node);
        // 初めて箱を作る要素は @starting-style のスタイルから補間を始める（BX-318B）
        if (starting != null && after != null && (before == null || before.facts.displayNone)) before = starting;
        is.animator().observeChannels(node, pseudo, before, after, sheet != null ? sheet.keyframes : Map.of(), is.animationTimeMs());
    }

    /**
     * 親の継承する値だけが変わった要素の算出スタイル（BX-243）。前回の算出スタイル {@code prev} の継承しない群を使い、継承する群だけを
     * 新しい親 {@code parent} から作り直す。宣言が親の変化 {@code change} に依る・ルート要素なら null（{@link #element} で全部を解く）。
     */
    public Style reinherit(HtmlNode node, Style prev, Style parent, ParentChange change) {
        if (prev == null || node.parent() == null || node.parent().parent() == null) return null;
        Style re = prev.reinherit(parent, change, rootFontSize, rootLineHeight, io.github.bulixengine.core.l2_document.css.selector_matching.ElementLanguage.own(node));
        return re == null || !(lookup instanceof InteractionState) ? re : reinheritMoving(node, prev, re);
    }

    /** 継ぎ直した {@code re}、または補間のために全部を解くなら null（{@link #movesOnReinherit}。継ぎ直しの道を小さく保つため分けた）。 */
    private Style reinheritMoving(HtmlNode node, Style prev, Style re) {
        StyleAnimator anim = animator();
        return anim != null && (anim.tracksColor() || DeclaredMotion.transitions(prev.visual)) && movesOnReinherit(anim, node, prev, re) ? null : re;
    }

    /**
     * 継ぎ直しでは足りず全部を解く要素か（BX-329 ④。継ぎ直すだけでは補間の持ち手が変化を見ない）: 遷移を宣言し、親が継ぐ値を遷移で動かしている
     * （親の遷移を除いた値で比べる。遷移を始めたフレームは継ぐ値が変わらない）か継ぎ直した値の変化で遷移を始める要素と、文字色が動いている
     * 祖先の色を継ぎ、currentcolor を使う値をその時刻の色で解く要素（どちらも動く要素とその子孫だけ。決定 Y）。
     */
    private boolean movesOnReinherit(StyleAnimator anim, HtmlNode node, Style prev, Style re) {
        if (DeclaredMotion.transitions(prev.visual)) {
            if (anim.afterChangeParent(node.parent()) != null) return true;
            if (re != prev && StyleAnimator.startsOnChange(new ComputedStyle(prev), new ComputedStyle(re))) return true;
        }
        return re != prev && anim.tracksColor() && io.github.bulixengine.core.l2_document.css.animation.CurrentColorDependents.mayUse(re)
                && anim.movingColor(node, re.inheritedPaint.color, ((InteractionState) lookup).animationTimeMs()) != null;
    }

    /**
     * {@code ::before}（{@code after} なら {@code ::after}）の算出スタイル（BX-160 のカスケードをそのまま呼ぶ。継承元は持ち主の要素）と、
     * 前の箱の無い疑似要素の {@code @starting-style} の始まりのスタイル（BX-329 ④。要素の {@link #resolve} と同じ規則。無ければ null）。
     * 箱を作らない（{@code content} が none / normal・{@code display: none}・規則が無い）なら null。
     */
    public Resolved pseudo(HtmlNode owner, Style ownerStyle, boolean after, Style before) {
        if (!styled(owner, after ? PseudoType.AFTER : PseudoType.BEFORE)) return null;
        ComputedStyle cs = GeneratedContentStyles.resolve(owner, after, new ComputedStyle(ownerStyle), pseudoInputs(), Map.of());
        if (cs == null) return null;
        Style start = before == null && sheet.usesStartingStyle() ? startingPseudo(owner, ownerStyle, after) : null;
        StyleAnimator anim = animator();
        if (anim != null) cs = animatePseudo(anim, owner, ownerStyle, after, start != null ? start : before, cs);
        return new Resolved(Style.of(cs, ownerStyle), start, false);
    }

    /**
     * 疑似要素 {@code type} に掛かる規則があり得るか。{@link StyleResolver} も同じ判定をするが、規則の無い文書で箱ごとに解く入力と持ち主の包みを
     * 作らないよう、先に聞く。
     */
    private boolean styled(HtmlNode owner, PseudoType type) {
        return sheet != null && StyleResolver.pseudoRules(owner, type, sheet);
    }

    /** 疑似要素のスタイルを解く入力（要素と同じ規則・基準・書体）。 */
    private GeneratedContentStyles.Inputs pseudoInputs() {
        return new GeneratedContentStyles.Inputs(sheet, scope, env, rootFontSize, rootLineHeight, viewportW, viewportH, glyphFonts);
    }

    /** 前の箱の無い疑似要素の {@code @starting-style} の始まりのスタイル（当たる規則が無ければ null。BX-329 ④）。 */
    private Style startingPseudo(HtmlNode owner, Style ownerStyle, boolean after) {
        ComputedStyle s = GeneratedContentStyles.resolveStarting(owner, after, new ComputedStyle(ownerStyle), pseudoInputs());
        return s != null ? Style.of(s, ownerStyle) : null;
    }

    /**
     * 疑似要素の遷移・キーフレーム（BX-329 ②。要素と同じ持ち手が動かす。以前は要素だけで、::before の width などは終点へ飛んだ）: 補間を
     * 記録し、動いていれば今の値を重ねて解き直した {@code cs}。遷移は持ち主の遷移を除いて継いだスタイルで比べる（BX-329 ④）。
     */
    private ComputedStyle animatePseudo(StyleAnimator anim, HtmlNode owner, Style ownerStyle, boolean after, Style before, ComputedStyle cs) {
        int kind = after ? MotionTable.AFTER : MotionTable.BEFORE;
        double now = ((InteractionState) lookup).animationTimeMs();
        ComputedStyle target = cs;
        Style ownerAfter = DeclaredMotion.transitions(cs.typed().visual) ? anim.afterChangeParent(owner) : null;
        if (ownerAfter != null) {
            ComputedStyle t = GeneratedContentStyles.resolve(owner, after, new ComputedStyle(ownerAfter), pseudoInputs(), Map.of());
            if (t != null) target = t;
        }
        anim.observe(owner, kind, before == null ? null : new ComputedStyle(before), target, sheet.keyframes, now);
        Map<String, String> values = anim.sample(owner, kind, now);
        if (values.isEmpty()) return cs;
        ComputedStyle animated = GeneratedContentStyles.resolve(owner, after, new ComputedStyle(ownerStyle), pseudoInputs(), values);
        return animated != null ? animated : cs;
    }

    /**
     * ブロックコンテナ {@code owner} の {@code ::first-line} のスタイル（継承元は持ち主。規則が無い・何も宣言しないなら null）。1 行目の
     * 文字の節に効くスタイルは {@code FirstLine}（core.l3_layout.layout_fragment）が持ち主との差から作る。
     */
    public Style firstLine(HtmlNode owner, Style ownerStyle) {
        if (!styled(owner, PseudoType.FIRST_LINE)) return null;
        ComputedStyle cs = GeneratedContentStyles.firstLineDeclared(owner, new ComputedStyle(ownerStyle), pseudoInputs());
        return cs == null ? null : Style.of(cs, ownerStyle);
    }

    /**
     * ブロックコンテナ {@code owner} の {@code ::first-letter} のスタイル（継承元は最初の文字を持つ箱のスタイル {@code parentStyle}。規則が無い・
     * 何も宣言しないなら null。BX-345）。
     */
    public Style firstLetter(HtmlNode owner, Style parentStyle) {
        if (!styled(owner, PseudoType.FIRST_LETTER)) return null;
        ComputedStyle cs = GeneratedContentStyles.firstLetterDeclared(owner, new ComputedStyle(parentStyle), pseudoInputs());
        return cs == null ? null : Style.of(cs, parentStyle);
    }

    /** {@code ::first-letter} の規則が文書にあるか（無ければ持ち主ごとに最初の文字を探さない）。 */
    public boolean usesFirstLetter() {
        return sheet != null && sheet.index().hasPseudoRules(PseudoType.FIRST_LETTER);
    }

    /** {@code ::backdrop} のスタイル（継承元は持ち主。規則が無ければ null。描画だけが読む）。 */
    public Style backdrop(HtmlNode owner, Style ownerStyle) {
        if (!styled(owner, PseudoType.BACKDROP)) return null;
        ComputedStyle cs = GeneratedContentStyles.backdropDeclared(owner, new ComputedStyle(ownerStyle), pseudoInputs());
        return cs == null ? null : Style.of(cs, ownerStyle);
    }

    /** マーカー {@code which} の規則が宣言したスタイル（継承元はリスト項目の箱のスタイル {@code itemStyle}。規則が無ければ null。{@code MarkerBoxes}）。 */
    public io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle markerDeclared(HtmlNode owner, BoxNode.Pseudo which, Style itemStyle) {
        PseudoType type = switch (which) {
            case BEFORE_MARKER -> PseudoType.BEFORE_MARKER;
            case AFTER_MARKER -> PseudoType.AFTER_MARKER;
            default -> PseudoType.MARKER;
        };
        if (!styled(owner, type)) return null;
        ComputedStyle item = new ComputedStyle(itemStyle);
        return switch (which) {
            case BEFORE_MARKER -> GeneratedContentStyles.pseudoMarkerDeclared(owner, false, item, pseudoInputs());
            case AFTER_MARKER -> GeneratedContentStyles.pseudoMarkerDeclared(owner, true, item, pseudoInputs());
            default -> GeneratedContentStyles.markerDeclared(owner, item, pseudoInputs());
        };
    }

    /** このビューの変更台帳（状態の参照先がビューの状態でなければ null）。 */
    public io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger ledger() {
        return lookup instanceof InteractionState is ? is.changeLedger() : null;
    }

    /** 文書から外れて戻った部分木 {@code subtree} の補間を捨てる（CSS Transitions 1 §3・CSS Animations 1 §3。戻った要素は前のスタイルの無い要素。BX-386）。 */
    public void forget(HtmlNode subtree) {
        StyleAnimator anim = animator();
        if (anim != null && !anim.idle()) forget(anim, subtree);
    }

    private static void forget(StyleAnimator anim, HtmlNode n) {
        anim.forget(n);
        for (HtmlNode c : n.children()) forget(anim, c);
    }

    private StyleAnimator animator() {
        return lookup instanceof InteractionState is ? is.animator() : null;
    }

    /**
     * 今の時刻で値が変わる（動いている・動き終えた）要素を台帳へ {@code STYLE} として足す（フレームの始め、台帳を凍結する前に駆動側が
     * 呼ぶ。時刻は {@link InteractionState#animationTimeMs}）。
     */
    public void appendAnimating(io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger ledger) {
        StyleAnimator anim = animator();
        if (anim == null) return;
        for (HtmlNode n : anim.advance(((InteractionState) lookup).animationTimeMs())) {
            ledger.append(n, io.github.bulixengine.core.l2_document.dom.dom_types.ChangeKind.STYLE);
        }
    }

    /** コンパイル中の祖先の列（{@code BoxTreeCompiler} が要素を解く間だけ積む。コンテナ問い合わせの相手）。 */
    public ContainerScope scope() {
        return scope;
    }

    /** 文書のルート要素（{@code rem}・{@code rlh} の基準を決める {@code html}）か。 */
    private static boolean isRoot(HtmlNode node) {
        return node.parent() != null && node.parent().parent() == null && node.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.HTML);
    }

    /** 箱の組み立ての途中の {@code <svg>} 要素 {@code node}（算出値 {@code style}）の木が、文書から受け取る値（BX-399B）。 */
    public SvgContext svgContext(HtmlNode node, Style style) {
        return SvgContext.of(style, viewportW, viewportH, scope.nearestSizeContainer(node.parent()), env, glyphFonts);
    }

    /**
     * 参照される {@code <clipPath>}・{@code <mask>} の要素 {@code node} の木が、文書から受け取る値（BX-399B）。箱を作らない要素（SVG の中・
     * {@code display: none} の中）なので、根から順に祖先を解く。
     *
     * <p>LIMITATION(制約): 祖先の遷移・アニメーションの途中の値ではなく、動き終えた後の値。SVG の中の祖先の提示属性は読まない。</p>
     */
    SvgContext svgContext(HtmlNode node) {
        java.util.ArrayDeque<HtmlNode> path = new java.util.ArrayDeque<>();
        for (HtmlNode cur = node; cur.parent() != null; cur = cur.parent()) path.push(cur);
        ContainerScope above = new ContainerScope(lookup);
        Style p = Style.DEFAULT;
        ContainerBox container = ContainerBox.NONE_SIZE;
        float rootFont = p.inherited.rootFontSizePx, rootLh = p.inherited.rootLineHeightPx;
        for (HtmlNode n : path) {
            container = above.nearestSizeContainer(n.parent());
            ComputedStyle cs = computed(StyleResolver.cascadeElement(StyleResolver.matchElement(n, sheet, above), n, p, sheet), p, isRoot(n), rootFont, rootLh,
                    container, io.github.bulixengine.core.l2_document.css.selector_matching.ElementLanguage.own(n));
            if (isRoot(n)) {
                rootFont = cs.fontSizePx();
                rootLh = cs.lineHeightPx();
            }
            p = Style.of(cs, p);
            above.push(n, p);
        }
        return SvgContext.of(p, viewportW, viewportH, container, env, glyphFonts);
    }

    /**
     * コンテナの要素 {@code node} の内容ボックスの寸法（{@code container-type: inline-size} なら高さは NaN）を記録する（レイアウトの後で
     * 駆動側が測って呼ぶ。1 ビューの状態で、旧経路と同じく {@link InteractionState} に置く）。前と違えば true（その部分木を解き直す）。
     */
    public boolean setContainerSize(HtmlNode node, float width, float height) {
        return lookup instanceof InteractionState is && is.setContainerSize(node, width, height);
    }

    /** 固有の大きさを持たないマーカーの画像の一辺（{@link GeneratedContentStyles#markerImageSize}。ビューの書体で測る）。 */
    public float markerImageSize(Style marker) {
        return GeneratedContentStyles.markerImageSize(marker, glyphFonts);
    }

    /** 文字の節のスタイル（親の継承群をそのまま共有する）。 */
    public Style text(Style parent) {
        return Style.forTextChild(parent);
    }

    /** {@link #text(Style)} の、同じ節の前回の値 {@code prev} を使う版（群が前回と同じ参照なら前回の値・導出値を共有する）。 */
    public Style text(Style parent, Style prev) {
        return Style.forTextChild(parent, prev);
    }
}
