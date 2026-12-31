package io.github.bulixengine.core.l2_document.css.animation;

import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;

import io.github.bulixengine.core.l2_document.css.at_rule_types.KeyframeBlock;
import io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes;
import io.github.bulixengine.core.l2_document.css.at_rule_types.MotionList;
import io.github.bulixengine.core.l2_document.css.computed_style.DeclaredMotion;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.VisualStyle;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.TransformList;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.TransitionTiming;
import java.util.List;
import java.util.Map;

/**
 * 描画の側のチャネル（不透明度・変形・文字色・背景色）の次の曲線を、スタイルの変化から決める純な関数（BX-329 ⑦。書き手 {@link StyleAnimator} が
 * 再スタイルで動かすプロパティの補間と同じ始動の時点に呼ぶ）。
 *
 * <p><b>始まりはスタイルの変化</b>（CSS Transitions 1 の「スタイルの変化の時点」）: スタイルの解決の段が節を解き直して新旧の {@link Style} が
 * 変わったときだけ呼ばれ、費用は解き直した節のうち補間を宣言したものの数に比例する（シーンの大きさ・見えているかによらない）。遷移を始めるか・
 * どの組で動かすかは論理の側の他のプロパティと同じ 1 か所（{@link TransitionStarts}）が決める。以前は描画のパッケージの別の持ち手
 * （{@code StyleMotion}）が、記録（{@code StyleMotionLog}）を次のフレームの初めに引き取って同じことをした。</p>
 */
final class ChannelCurves {
    private ChannelCurves() { }

    /** 補間を宣言しているか（遷移・キーフレーム）。 */
    static boolean declares(Style s) {
        if (s == null) return false;
        VisualStyle v = s.visual;
        return DeclaredMotion.transitions(v) || v.animationName != null;
    }

    /**
     * スタイルが {@code before}（初めて・表示されていなかったなら null）から {@code after}（箱を作らなくなったなら null）へ変わったときに、描画の
     * 側のチャネルが補間しうるか（補間する群が別の実体で、どちらかが補間を宣言している）。偽なら曲線は替わらない。
     */
    static boolean mayChange(Style before, Style after) {
        if (before == after) return false;
        if (before != null && after != null && before.visual == after.visual && before.inheritedPaint == after.inheritedPaint) return false;
        return declares(before) || declares(after);
    }

    /**
     * スタイル {@code style} の {@code animation-name} が今指す {@code @keyframes}（在る名前のうち最後のもの）が、曲線 {@code cur}（無ければ null）の
     * 動かしているものと同じか（BX-370: シートの {@code @keyframes} だけが替わると、スタイルは同じ実体のまま）。
     */
    static boolean sameKeyframes(MotionCurve cur, Style style, Map<String, Keyframes> keyframes) {
        MotionList names = style.visual.animationName;
        Keyframes source = null;
        for (int i = names.size() - 1; i >= 0 && source == null; i--) {
            String name = MotionList.name(names, i);
            if (name != null) source = keyframes.get(name);
        }
        return source == (cur != null ? cur.animationSource() : null);
    }

    /**
     * 今の曲線 {@code cur}（無ければ null）の、時刻 {@code now} のスタイルの変化（{@code before} → {@code after}）の後の曲線。曲線が替わらなければ
     * {@code cur} そのもの、補間が無くなれば（箱を作らなくなった・遷移もキーフレームも無い）null。{@code keyframes} は文書の
     * {@code @keyframes}。
     */
    static MotionCurve next(MotionCurve cur, Style before, Style after, Map<String, Keyframes> keyframes, double now) {
        if (after == null) return null; // 箱を作らなくなった: 次に現れたら初めてとして始める
        AnimationTiming timing = AnimationTiming.of(after.visual, keyframes::containsKey);
        Object source = timing != null ? keyframes.get(timing.name()) : null;
        if (source == null) timing = null;
        boolean sameAnim = cur != null ? sameAnimation(cur, timing, source) : timing == null;
        MotionCurve.Values target = valuesOf(after);
        MotionCurve.Values prior = cur != null ? cur.target() : before != null ? valuesOf(before) : null;
        // チャネルごとに、値が変わったか・変化の後の組が掛かるか。組を読むのは、値の変わったチャネルがあるか遷移が走っているときだけ
        // （再スタイルのたびに作り直すスタイルは組の記憶を持たない）
        int changed = 0;
        for (int c = 0; c < 4; c++) if (prior != null && !prior.same(target, c)) changed |= MotionCurve.bit(c);
        TransitionTiming[] specs = null;
        if (changed != 0 || cur != null && cur.transitioning()) {
            List<TransitionTiming> listed = TransitionStarts.of(after);
            if (!listed.isEmpty()) {
                specs = new TransitionTiming[4];
                for (int c = 0; c < 4; c++) specs[c] = TransitionStarts.startingFor(listed, MotionCurve.bit(c), before, after);
            }
        }
        if (sameAnim && changed == 0 && !cancels(cur, specs)) return cur; // 補間する値も、走っている遷移の組も変わっていない
        // 同じ名前の間は、@keyframes の中身が替わっても開始時刻を保つ（BX-370。論理の側の StyleAnimator#updateAnimation と同じ）
        boolean continues = cur != null && timing != null && cur.animation() != null && cur.animation().name().equals(timing.name());
        double animStart = continues ? cur.animStartTime() : now;
        // animation-play-state: 止めたら止めた時刻を覚え、動かしたら止めていた分だけ開始を後ろへずらす（CSS Animations 1 §3.10）
        double pausedAt = continues ? cur.animPausedAt() : MotionCurve.RUNNING;
        if (timing != null && timing.paused() && pausedAt == MotionCurve.RUNNING) pausedAt = now;
        else if (timing != null && !timing.paused() && pausedAt != MotionCurve.RUNNING) {
            animStart += now - pausedAt;
            pausedAt = MotionCurve.RUNNING;
        }
        return MotionCurve.next(cur, prior, target, now, changed, specs, timing, source, animStart, pausedAt);
    }

    /** 曲線 {@code curve} のキーフレーム（{@code @keyframes} の実体）が変形か不透明度を宣言しているか（走っている間は重ねの文脈。BX-306）。 */
    static boolean keyframesStack(MotionCurve curve) {
        if (curve.animation() == null || !(curve.animationSource() instanceof Keyframes kf)) return false;
        for (KeyframeBlock block : kf.blocks()) {
            if ((block.declared() & (AnimationSpec.CH_OPACITY | AnimationSpec.CH_TRANSFORM)) != 0) return true; // 規則を読むときに型付きで数えた
        }
        return false;
    }

    private static boolean sameAnimation(MotionCurve cur, AnimationTiming timing, Object source) {
        AnimationTiming a = cur.animation();
        if (a == null || timing == null) return a == null && timing == null;
        return cur.animationSource() == source && a.equals(timing);
    }

    /** 曲線 {@code cur} の走っている遷移のうち、組 {@code specs} がもう掛からない（{@code transition-property} が挙げない）ものがあるか。 */
    private static boolean cancels(MotionCurve cur, TransitionTiming[] specs) {
        if (cur == null || !cur.transitioning()) return false;
        for (int c = 0; c < 4; c++) if (cur.track(c) != null && (specs == null || specs[c] == null)) return true;
        return false;
    }

    private static boolean hasTransform(VisualStyle v) {
        return !(TransformList.isNone(v.translate) && TransformList.isNone(v.rotate) && TransformList.isNone(v.scale)
                && TransformList.isNone(v.transform));
    }

    /**
     * スタイル {@code s} の補間する算出値。変形は 4 つのプロパティの関数の列（長さは px か {@code %}）のまま持つ（BX-329 ⑤。以前は箱の大きさ 3 通りで解いて平行移動の 1 次式の係数を求め、移動・回転・拡大の数へ潰した）。
     */
    static MotionCurve.Values valuesOf(Style s) {
        VisualStyle v = s.visual;
        TransformValue t = hasTransform(v) ? TransformValue.of(v.translate, v.rotate, v.scale, v.transform) : TransformValue.NONE;
        return new MotionCurve.Values(Style.num(v.opacity, 1f), t, s.inheritedPaint.color, s.backgroundColor());
    }
}
