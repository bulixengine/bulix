package com.nishiyu.enderframelib.core.box;

import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.SelectorMatcher;
import com.nishiyu.enderframelib.core.css.MatchedRules;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.StyleResolver;
import com.nishiyu.enderframelib.core.css.StyleAnimator;
import com.nishiyu.enderframelib.core.css.StyleSheet;
import com.nishiyu.enderframelib.core.css.model.ContainerBox;
import com.nishiyu.enderframelib.core.css.model.StateLookup;
import com.nishiyu.enderframelib.core.dom.InteractionState;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;

import java.util.Map;

/**
 * 要素 1 つの算出スタイルを解く（Engine v3 M2a）。{@link BoxTreeCompiler} は「この節を解き直すべきか」だけを決め、
 * 解き方はここに閉じる。M1 のカスケード（{@link StyleResolver}）をそのまま呼ぶ。
 *
 * <p>ルート要素（{@code html}）の文字の大きさと行の高さ（{@code rem} / {@code rlh} の基準）は、ルート要素を解いたときに
 * この実例が覚える（1 ビューに閉じた状態。プロセス共有はしない）。</p>
 */
public final class StyleSource {
    private final StyleSheet sheet;
    private final StateLookup lookup;
    /** カスケードが読む問い合わせ先: 要素の状態は {@link #lookup}、コンテナ問い合わせはコンパイル中の祖先の列（M2b-5）。 */
    private final ContainerScope scope;
    private final Map<String, String> env;
    private final int viewportW, viewportH;
    private final float devicePixelRatio;
    private final com.nishiyu.enderframelib.core.text.model.FontResolver glyphFonts;
    /** 構築した時に掛かっていた規則（{@code @media} の有効・無効。規則の並びの位置の集合で、値で比べる）。 */
    private final java.util.BitSet activeRules;
    private float rootFontSize = ComputedStyle.DEFAULT_FONT_SIZE;
    private float rootLineHeight = Float.NaN;
    /** 全体を作り直すフレームだけ持つ、作り直す前の要素の算出スタイル（トランジションの始まりの入力。{@link #history}）。 */
    private Map<HtmlNode, Style> history;
    /**
     * 1 回の箱の木の組み立ての間だけ持つ、照合の結果が同じ要素の算出スタイルの共有（M3f-4。計画書 §2.3 の L2）: 鍵は
     * {@link SharedStyleKey}（親の {@link Style} {@code ==}・照合の結果 {@link MatchedRules}・寸法の容器 {@code ==}）。
     * 組み立ての外と、組み立ての中でまだ何も解いていない間は null（前のフレームへ持ち越さない。環境・ビューポート・ルートの文字の大きさは
     * 組み立ての間は変わらない）。
     */
    private Map<SharedStyleKey, Style> sharing;
    /** 箱の木の組み立ての中か（{@link #beginPass}・{@link #endPass}。{@link #sharing} は最初に解いた要素で作る）。 */
    private boolean inPass;
    /**
     * 要素を解いた結果（{@link #resolve}）: 算出スタイルと、前のスタイルの無い要素の {@code @starting-style} の始まりのスタイル
     * （M7-3b。無ければ null）。始まりのスタイルは呼び手が {@link #changed} へ渡す（M7-6。以前は直近の要素の 1 枠に覚えて暗黙に渡した）。
     */
    public record Resolved(Style style, Style starting) {}

    /** 共有の鍵（{@link #sharing}）。 */
    private record SharedStyleKey(Style parent, MatchedRules matched, ContainerBox container) {
        @Override
        public boolean equals(Object o) {
            return o instanceof SharedStyleKey k && k.parent == parent && k.container == container && k.matched.equals(matched);
        }

        @Override
        public int hashCode() {
            return (System.identityHashCode(parent) * 31 + matched.hashCode()) * 31 + System.identityHashCode(container);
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
     * {@code glyphFonts} はビューが字を測る書体の解決（{@code ch}・{@code ex} の基準。M8-6 ②。null ならホストが入れた解決か 0.5em）。
     * 比べる側（ゼロから作る・増分）が同じ書体で解くよう、書体を渡さない口は置かない。
     */
    public StyleSource(StyleSheet sheet, StateLookup lookup, Map<String, String> env, int viewportW, int viewportH,
                       com.nishiyu.enderframelib.core.text.model.FontResolver glyphFonts) {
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
    public int viewportW() { return viewportW; }
    public int viewportH() { return viewportH; }
    /** 画像の候補を選ぶ DPR（1 CSS px の画素数。M9-3B ②）。 */
    public float devicePixelRatio() { return devicePixelRatio; }

    /**
     * {@code other} と同じ規則の集合を掛けるか（同じシートで、構築した時の {@code @media} の有効・無効が同じ）。ビューポートの大きさだけが
     * 変わったときに、全ての要素を解き直すか（規則が替わった）、ビューポートに依る要素だけを解き直すかを決める（{@link BoxTreeCompiler}）。
     */
    public boolean sameRules(StyleSource other) {
        return other != null && other.sheet == sheet && other.activeRules.equals(activeRules);
    }

    /** 要素の算出スタイル。{@code parent} は親の {@link Style}（根の直下は {@link Style#DEFAULT}）。 */
    public Style element(HtmlNode node, Style parent) {
        return resolve(node, parent, null).style();
    }

    /**
     * 要素の算出スタイル。{@code before} は前回の算出スタイル（アニメーションの値を含む。初めてなら null）。トランジションと
     * {@code @keyframes} の値（{@link StyleAnimator}。時刻は {@link InteractionState#animationTimeMs} で注入できる）を目標値に重ねる
     * （計画書 §3.4.2-5。旧 {@code RenderPipeline.animationValues} と同じ規則で、opacity・transform・色は描画の側）。動いている節は
     * 駆動側が毎フレーム {@link #appendAnimating} で台帳へ {@code STYLE} を足す（入口は台帳 1 本）。前のスタイルの無い要素の
     * {@code @starting-style} の始まりのスタイルも返す（呼び手が {@link #changed} へ渡す）。
     */
    public Resolved resolve(HtmlNode node, Style parent, Style before) {
        if (before == null && history != null) before = history.get(node);
        Style p = parent != null ? parent : Style.DEFAULT;
        boolean isRoot = node.parent() != null && node.parent().parent() == null && node.is(com.nishiyu.enderframelib.core.dom.element.ElementRole.HTML);
        float rootFont = isRoot ? ComputedStyle.DEFAULT_FONT_SIZE : rootFontSize;
        float rootLh = isRoot ? Float.NaN : rootLineHeight;
        MatchedRules matched = StyleResolver.matchElement(node, sheet, scope);
        ContainerBox container = scope.nearestSizeContainer(node.parent()); // cqw などの単位の基準
        // hidden 属性は UA の規則（[hidden] { display: none }）が受け持ち、作者の CSS が上書きできる（M8-4 ⑤。以前はカスケードの後に
        // display: none を強制して作者の値を壊していた）。照合の結果が同じで親・容器が同じ要素は、算出スタイルが同じ（宣言は規則と組の不変の前処理）。ルート要素は rem の基準を決めるので解く
        SharedStyleKey key = inPass && !isRoot && matched.shareable() ? new SharedStyleKey(p, matched, container) : null;
        if (key != null && sharing == null) sharing = new java.util.HashMap<>();
        Style shared = key != null ? sharing.get(key) : null;
        ComputedStyle cs = null;
        if (shared == null) {
            com.nishiyu.enderframelib.core.css.StyleTable raw = StyleResolver.cascadeElement(matched, node, p, sheet);
            cs = StyleResolver.finalizeComputedStyleOwned(raw, sheet, env, p, p.inherited.fontSize,
                    rootFont, rootLh, viewportW, viewportH, container, glyphFonts);
        }
        // 前のスタイルが無い（初めて・display: none だった）要素は、@starting-style の規則を加えて解いたスタイルを遷移の始まりにする
        // （CSS Transitions 2 §3.2。M7-3b）。規則が無い・当たらない要素は解き直さない
        Style start = null;
        if (sheet != null && sheet.usesStartingStyle() && (before == null || before.facts.displayNone) && !node.isPseudoNode()) {
            start = starting(node, matched, p, rootFont, rootLh, container);
            if (start != null) before = start;
        }
        StyleAnimator anim = animator();
        if (anim != null && sheet != null && !node.isPseudoNode()) {
            long now = ((InteractionState) lookup).animationTimeMs();
            anim.observe(node, before == null ? null : new ComputedStyle(before), cs != null ? cs : new ComputedStyle(shared), p, sheet.keyframes, now);
            Map<String, String> values = anim.sample(node, now);
            if (!values.isEmpty()) { // 動いている: 目標値の宣言にアニメーションの値を重ねて解き直す（要素の値なので共有しない）
                com.nishiyu.enderframelib.core.css.StyleTable animated = StyleResolver.cascadeElement(matched, node, p, sheet);
                values.forEach(animated::put);
                cs = StyleResolver.finalizeComputedStyleOwned(animated, sheet, env, p, p.inherited.fontSize,
                        rootFont, rootLh, viewportW, viewportH, container, glyphFonts);
                shared = null;
                key = null;
            }
        }
        if (shared != null) return new Resolved(shared, start); // 共有はルート要素でない
        if (isRoot) {
            rootFontSize = cs.fontSizePx();
            rootLineHeight = cs.lineHeightPx();
        }
        Style out = Style.of(cs, p);
        if (key != null) sharing.put(key, out);
        return new Resolved(out, start);
    }

    /**
     * {@code @starting-style} の規則を加えた照合で解いた要素のスタイル（遷移の始まり）。当たる {@code @starting-style} の規則が無ければ null。
     * 照合の結果 {@code matched}（普段の規則）と同じなら当たっていない。
     */
    private Style starting(HtmlNode node, MatchedRules matched, Style parent, float rootFont, float rootLh, ContainerBox container) {
        MatchedRules withStarting = StyleResolver.matchStartingStyle(node, sheet, scope);
        if (withStarting.equals(matched)) return null;
        com.nishiyu.enderframelib.core.css.StyleTable raw = StyleResolver.cascadeElement(withStarting, node, parent, sheet);
        ComputedStyle cs = StyleResolver.finalizeComputedStyleOwned(raw, sheet, env, parent, parent.inherited.fontSize,
                rootFont, rootLh, viewportW, viewportH, container, glyphFonts);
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
     * 解き直した節 {@code node}（{@code pseudo} は {@link com.nishiyu.enderframelib.core.css.StyleMotionLog} の疑似要素の種類）のスタイルが
     * {@code before}（初めて・箱を作っていなかったなら null）から {@code after}（箱を作らなくなったなら null）に変わったことを、補間の始まりの
     * 記録へ渡す（M3d-6）。全体を作り直すフレームは、作り直す前の値（{@link #history}）を旧い値にする。{@code starting} は
     * {@link #resolve} が返した {@code @starting-style} の始まりのスタイル（無ければ null。疑似要素は null）。
     */
    public void changed(HtmlNode node, int pseudo, Style before, Style after, Style starting) {
        if (!(lookup instanceof InteractionState is)) return;
        if (before == null && history != null && pseudo == com.nishiyu.enderframelib.core.css.StyleMotionLog.ELEMENT) before = history.get(node);
        // 初めて箱を作る要素は @starting-style のスタイルから補間を始める（M7-3b）
        if (starting != null && after != null && (before == null || before.facts.displayNone)) before = starting;
        is.motionLog().record(node, pseudo, before, after);
    }

    /**
     * 親の継承する値だけが変わった要素の算出スタイル（M5-10）。前回の算出スタイル {@code prev} の継承しない群を使い、継承する群だけを
     * 新しい親 {@code parent} から作り直す。宣言が変わった種類 {@code changed} に依る・ルート要素なら null（{@link #element} で全部を解く）。
     */
    public Style reinherit(HtmlNode node, Style prev, Style parent, int changed) {
        if (prev == null || node.parent() == null || node.parent().parent() == null) return null;
        return prev.reinherit(parent, changed, rootFontSize);
    }

    /**
     * {@code ::before}（{@code after} なら {@code ::after}）の算出スタイル（M1 のカスケードをそのまま呼ぶ。継承元は持ち主の要素）。
     * 箱を作らない（{@code content} が none / normal・{@code display: none}・規則が無い）なら null。
     */
    public Style pseudo(HtmlNode owner, Style ownerStyle, boolean after, Style before) {
        ComputedStyle ownerCs = new ComputedStyle(ownerStyle);
        ComputedStyle cs = com.nishiyu.enderframelib.core.css.GeneratedContentStyles.resolve(owner, after, sheet, scope,
                ownerCs, env, rootFontSize, rootLineHeight, viewportW, viewportH);
        StyleAnimator anim = animator();
        if (cs != null && anim != null && sheet != null) {
            // 疑似要素の遷移・キーフレームも要素と同じ持ち手が動かす（M9-4 ②。以前は要素だけで、::before の width などは終点へ飛んだ）
            int kind = after ? com.nishiyu.enderframelib.core.css.StyleMotionLog.AFTER : com.nishiyu.enderframelib.core.css.StyleMotionLog.BEFORE;
            long now = ((InteractionState) lookup).animationTimeMs();
            anim.observe(owner, kind, before == null ? null : new ComputedStyle(before), cs, ownerStyle, sheet.keyframes, now);
            Map<String, String> values = anim.sample(owner, kind, now);
            if (!values.isEmpty()) {
                ComputedStyle animated = com.nishiyu.enderframelib.core.css.GeneratedContentStyles.resolve(owner, after, sheet, scope,
                        ownerCs, env, rootFontSize, rootLineHeight, viewportW, viewportH, values);
                if (animated != null) cs = animated;
            }
        }
        return cs == null ? null : Style.of(cs, ownerStyle);
    }

    /**
     * ブロックコンテナ {@code owner} の {@code ::first-line} のスタイル（継承元は持ち主。規則が無い・何も宣言しないなら null）。1 行目の
     * 文字の節に効くスタイルは {@code FirstLine}（core.layout.fragment）が持ち主との差から作る。
     */
    public Style firstLine(HtmlNode owner, Style ownerStyle) {
        ComputedStyle cs = com.nishiyu.enderframelib.core.css.GeneratedContentStyles.firstLineDeclared(owner, sheet, scope,
                new ComputedStyle(ownerStyle), env, rootFontSize, rootLineHeight, viewportW, viewportH);
        return cs == null ? null : Style.of(cs, ownerStyle);
    }

    /** {@code ::backdrop} のスタイル（継承元は持ち主。規則が無ければ null。描画だけが読む）。 */
    public Style backdrop(HtmlNode owner, Style ownerStyle) {
        ComputedStyle cs = com.nishiyu.enderframelib.core.css.GeneratedContentStyles.backdropDeclared(owner, sheet, scope,
                new ComputedStyle(ownerStyle), env, rootFontSize, rootLineHeight, viewportW, viewportH);
        return cs == null ? null : Style.of(cs, ownerStyle);
    }

    /** {@code ::marker} の規則が宣言したスタイル（規則が無ければ null。{@link MarkerBoxes}）。 */
    public com.nishiyu.enderframelib.core.css.ComputedStyle markerDeclared(HtmlNode owner, Style ownerStyle) {
        return com.nishiyu.enderframelib.core.css.GeneratedContentStyles.markerDeclared(owner, sheet, scope, new ComputedStyle(ownerStyle),
                env, rootFontSize, rootLineHeight, viewportW, viewportH);
    }

    /** このビューの変更台帳（状態の参照先がビューの状態でなければ null）。 */
    com.nishiyu.enderframelib.core.dom.node.ChangeLedger ledger() {
        return lookup instanceof InteractionState is ? is.changeLedger() : null;
    }

    private StyleAnimator animator() {
        return lookup instanceof InteractionState is ? is.animator() : null;
    }

    /**
     * 今の時刻で値が変わる（動いている・動き終えた）要素を台帳へ {@code STYLE} として足す（フレームの始め、台帳を凍結する前に駆動側が
     * 呼ぶ。時刻は {@link InteractionState#animationTimeMs}）。
     */
    public void appendAnimating(com.nishiyu.enderframelib.core.dom.node.ChangeLedger ledger) {
        StyleAnimator anim = animator();
        if (anim == null) return;
        for (HtmlNode n : anim.advance(((InteractionState) lookup).animationTimeMs())) {
            ledger.append(n, com.nishiyu.enderframelib.core.dom.node.ChangeKind.STYLE);
        }
    }

    /** コンパイル中の祖先の列（{@link BoxTreeCompiler} が要素を解く間だけ積む。コンテナ問い合わせの相手）。 */
    ContainerScope scope() {
        return scope;
    }

    /** シートがコンテナ（{@code container-type}・{@code container-name}）か {@code @container} を使うか。 */
    public boolean usesContainers() {
        return sheet != null && (sheet.declaresContainers() || sheet.usesContainerQueries());
    }

    /**
     * コンテナの要素 {@code node} の内容ボックスの寸法（{@code container-type: inline-size} なら高さは NaN）を記録する（レイアウトの後で
     * 駆動側が測って呼ぶ。1 ビューの状態で、旧経路と同じく {@link InteractionState} に置く）。前と違えば true（その部分木を解き直す）。
     */
    public boolean setContainerSize(HtmlNode node, float width, float height) {
        return lookup instanceof InteractionState is && is.setContainerSize(node, width, height);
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
