package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.model.KeyframeBlock;
import com.nishiyu.enderframelib.core.css.model.Keyframes;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.css.model.EasingFunction;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * 算出スタイルの値を時間で動かす（CSS Transitions / Animations）。{@link PropertyRegistry} で {@code animatable} と
 * 宣言されたプロパティのうち、描画の側のチャネル（{@link PropertyRegistry#motionChannel}。宣言の表の {@code .channel}）を持たないものすべてが
 * 対象（描画の側が {@code MotionCurve} で補間するものをここで二重に動かさない。描くときに引くので再スタイルが要らない）。
 *
 * <p>動く値は「アニメーションの起源」としてカスケードの結果に重ねる。再スタイルが {@link #sample} の値を生の宣言に足して
 * 算出し直すので、レイアウトに効くプロパティ（{@code width}・{@code margin}・{@code font-size} など）が動けば
 * 再スタイルの比較が再レイアウトを要求し、色や角丸のような描画だけに効くものは描き直しだけで済む。
 * 無効化の種別はプロパティの宣言（{@link PropertyRegistry.Property#invalidation()}）がすでに持っている。</p>
 *
 * <p>時刻は呼び出し側が渡す。実時間に依らないので、テストはフレームごとの値を決定的に比べられる。</p>
 */
public final class StyleAnimator {

    /** 要素ごとの状態。動いているものが無くなれば次の {@link #observe} で捨てる。 */
    /** 動くものが無かった観測で捨てずに取っておく空の状態（再スタイルのたびに作らない。B9）。{@code this} の同期の中でだけ触る。 */
    private Entry spare;

    private static final class Entry {
        /** 直近の再スタイルで算出した目標値（アニメーションの値を重ねる前）。トランジションの「変化前」の出所。 */
        ComputedStyle target;
        final Map<String, Transition> transitions = new LinkedHashMap<>();
        Playing animation;
        /** 動き終えた直後の 1 回、最終値を反映する再スタイルを要求したか。 */
        boolean settledReported;
        /**
         * 文字色の遷移（M9-4 ④）。文字色は描画の側のチャネルが動かすので、論理の側は値を出さず再スタイルも求めない。{@code currentcolor} を使う
         * 値（{@link CurrentColorDependents}）をこの要素・色を継ぐ子孫で解くための始点・終点・時間だけを持つ。
         */
        Transition colorTransition;
        /** {@code currentcolor} を使う値を、動いている文字色（自分か祖先の {@link #colorAt}）で解いている要素なら、その色の持ち主。 */
        Entry colorSource;
        /** 持ち主の文字色が時間で変わらなくなった（止めた・最後の値を保つ）後の 1 回の解き直しを求めたか。 */
        boolean colorSettledReported;
        /** {@link #advance} が捨てる印。 */
        boolean discard;

        boolean empty() {
            return transitions.isEmpty() && animation == null && colorTransition == null && colorSource == null;
        }
    }

    /** 動いている文字色（{@link #movingColor}）。{@code colorText} は {@code currentcolor} に代える字句。 */
    public record MovingColor(int argb, String colorText, Object source) {}

    /** 時刻 {@code now} の要素 {@code e} の文字色（キーフレームが遷移に勝つ）。動いていなければ null。 */
    private static Integer colorAt(Entry e, long now) {
        Playing p = e.animation;
        if (p != null) {
            List<Stop> stops = p.stops.get(CssProperty.COLOR);
            float pct = stops == null ? Float.NaN : p.timing.progressPct(p.elapsed(now));
            if (!Float.isNaN(pct)) {
                String v = valueAtPct(CssProperty.COLOR, stops, pct, p.timing.easing(), e.target);
                if (v != null && ColorParser.isColor(v)) return ColorParser.parseColor(v);
            }
        }
        Transition t = e.colorTransition;
        if (t != null && !t.finishedAt(now)) {
            String v = t.valueAt(CssProperty.COLOR, now);
            if (v != null && ColorParser.isColor(v)) return ColorParser.parseColor(v);
        }
        return null;
    }

    /** 時刻 {@code now} に要素 {@code e} の文字色が時間とともに変わっているか（{@link #colorAt} が値を持っても、止めた・保っている間は偽）。 */
    private static boolean colorChanging(Entry e, long now) {
        Playing p = e.animation;
        if (p != null && p.stops.containsKey(CssProperty.COLOR) && p.runningAt(now)) return true;
        return e.colorTransition != null && !e.colorTransition.finishedAt(now);
    }

    private record Transition(String from, String to, long startMs, int durationMs, int delayMs, String easing) {
        boolean finishedAt(long now) {
            return now >= startMs + delayMs + durationMs;
        }

        String valueAt(String property, long now) {
            if (now < startMs + delayMs) return from;
            if (finishedAt(now)) return to;
            float raw = (float) (now - startMs - delayMs) / durationMs;
            double eased = EasingFunction.apply(raw, easing);
            String mixed = ValueInterpolator.interpolate(property, from, to, eased);
            return mixed != null ? mixed : (eased < 0.5 ? from : to);
        }
    }

    private record Stop(float pct, String value) {}

    private static final class Playing {
        final AnimationTiming timing;
        /** 開始時刻（止めていた間の分だけ後ろへずらした時刻）。 */
        final long startMs;
        /** 止めた時刻（{@code animation-play-state: paused}）。動いていれば {@link Long#MIN_VALUE}。 */
        final long pausedAt;
        final Map<String, List<Stop>> stops;
        final Keyframes source;
        /**
         * 文字色のほかに論理の側が動かすプロパティがあるか。文字色の段（{@code currentcolor} を解くためだけに持つ。M9-4 ④）だけなら、時刻を進めても
         * 要素を解き直さない（文字色は描画の側のチャネルが動かす）。
         */
        final boolean generic;

        Playing(AnimationTiming timing, long startMs, long pausedAt, Map<String, List<Stop>> stops, Keyframes source) {
            this.timing = timing;
            this.startMs = startMs;
            this.pausedAt = pausedAt;
            this.stops = stops;
            this.source = source;
            this.generic = stops.size() > (stops.containsKey(CssProperty.COLOR) ? 1 : 0);
        }

        boolean paused() {
            return pausedAt != Long.MIN_VALUE;
        }

        /** 時刻 {@code now} の経過（止めている間は止めた時刻の経過）。 */
        long elapsed(long now) {
            return (paused() ? pausedAt : now) - startMs;
        }

        /** 時刻 {@code now} に値が時間とともに変わるか（止めている間は変わらない）。 */
        boolean runningAt(long now) {
            return !paused() && timing.activeAt(now - startMs);
        }
    }

    /**
     * 節ごとの状態。疑似要素の種類（{@link StyleMotionLog#ELEMENT}・{@code BEFORE}・{@code AFTER}）ごとに別の表を持つ（M9-4 ②。以前は要素
     * だけで、{@code ::before} の {@code width} などの遷移・キーフレームが動かなかった。描画の側の曲線は疑似要素も持つ）。
     */
    @SuppressWarnings("unchecked")
    private final Map<HtmlNode, Entry>[] tables = new Map[] {new WeakHashMap<>(), new WeakHashMap<>(), new WeakHashMap<>()};
    private volatile boolean hasEntries;
    /** 文字色の遷移・キーフレームを持つ要素があるか（{@link #tracksColor}。{@link #observe} が立て、{@link #advance} が数え直す）。 */
    private volatile boolean tracksColor;

    /** 文字色の遷移・キーフレームを持つ要素があるか（{@code currentcolor} を解く子孫を継ぎ直しでなく全部を解く。M9-4 ④）。 */
    public boolean tracksColor() {
        return tracksColor;
    }

    private static boolean tracksColor(Entry e) {
        return e.colorTransition != null || (e.animation != null && e.animation.stops.containsKey(CssProperty.COLOR));
    }

    private boolean anyEntries() {
        return !tables[0].isEmpty() || !tables[1].isEmpty() || !tables[2].isEmpty();
    }

    /**
     * 要素のスタイルを再計算した結果を見て、トランジションとアニメーションを始める・取り替える・止める。
     * 再スタイルのたびに、要素の目標値（アニメーションを重ねる前の算出スタイル）で呼ぶ。
     *
     * @param before この再スタイルの前の算出スタイル（アニメーションの値を含む）。初めて算出するなら null
     * @param target 変化の後のスタイル（CSS Transitions 1 §3 の after-change style: アニメーションの値を重ねず、親が遷移で動かしている継ぐ値は
     *               親の遷移を除いた値から継ぐ。{@link #afterChangeParent}）
     */
    public void observe(HtmlNode node, ComputedStyle before, ComputedStyle target, Map<String, Keyframes> keyframes, long now) {
        observe(node, StyleMotionLog.ELEMENT, before, target, keyframes, now);
    }

    /** {@link #observe} の、疑似要素 {@code pseudo}（{@link StyleMotionLog} の種類。{@code node} は持ち主の要素）の版。 */
    public void observe(HtmlNode node, int pseudo, ComputedStyle before, ComputedStyle target, Map<String, Keyframes> keyframes, long now) {
        VisualStyle r = target.typed().visual;
        boolean hasTransitionSpec = hasValue(r.transition) || hasValue(r.transitionDuration);
        boolean hasAnimationSpec = hasValue(r.animation) || hasValue(r.animationName);
        if (!hasEntries && !hasAnimationSpec && !(hasTransitionSpec && before != null)) return;

        synchronized (this) {
            Map<HtmlNode, Entry> entries = tables[pseudo];
            Entry existing = entries.get(node);
            if (existing == null && !hasAnimationSpec && !(hasTransitionSpec && before != null)) return;

            ComputedStyle changeFrom = existing != null && existing.target != null ? existing.target : before;
            Entry entry = existing != null ? existing : (spare != null ? spare : (spare = new Entry()));

            if (changeFrom != null && changeFrom != target) {
                startTransitions(entry, changeFrom, target, now);
            }
            updateAnimation(entry, target, keyframes, now);

            if (entry.empty()) {
                if (existing != null) {
                    entries.remove(node);
                    hasEntries = anyEntries();
                }
            } else {
                entry.target = target;
                entry.settledReported = false;
                if (tracksColor(entry)) tracksColor = true;
                if (existing == null) { entries.put(node, entry); spare = null; }
                hasEntries = true;
            }
        }
    }

    private void startTransitions(Entry entry, ComputedStyle from, ComputedStyle to, long now) {
        // 値が違うプロパティだけを見る（全プロパティの和集合を作らない）。宣言が無いプロパティは初期値と比べる
        List<TransitionTiming>[] specs = new List[1];
        ComputedStyle.diff(from, to, (property, paintOnly, inherited) -> {
            if (property.equals(CssProperty.COLOR)) { // 文字色は描画の側が動かす。currentcolor を解く始点・終点だけを持つ（M9-4 ④）
                if (specs[0] == null) specs[0] = TransitionStarts.of(to.typed());
                entry.colorTransition = colorTransition(entry.colorTransition, TransitionStarts.starting(specs[0], property),
                        valueOf(from, property), valueOf(to, property), now);
                return;
            }
            if (!isGenericAnimatable(property)) return;
            String before = valueOf(from, property);
            String after = valueOf(to, property);
            Transition running = entry.transitions.get(property);
            if (Objects.equals(before, after)) return;
            if (specs[0] == null) specs[0] = TransitionStarts.of(to.typed());
            TransitionTiming spec = TransitionStarts.starting(specs[0], property); // 描画の側と同じ 1 か所（M9-4 ①）
            if (spec == null || before == null || after == null) {
                entry.transitions.remove(property);
                return;
            }
            // 継いだ値の変化も遷移を始める（M9-4 ④。以前は「変化の後の値が親と同じなら始めない」と推定し、親の変更で継いだ子と、親と同じ値を
            // 明示した子の遷移を落とした）。親の遷移が動かしている値は、呼び手が親の遷移を除いた値から継いだスタイルを渡す（afterChangeParent）
            // 動いている最中に目標が変わったときは、いまの値から始める（途中の値を飛び越えない）。算出値の currentcolor は語のままなので、
            // 補間の端はそれぞれの要素の色で解く（M7-6。以前は宣言の無い枠線の色からの遷移が補間されず終点へ飛んでいた）
            String start = running != null ? running.valueAt(property, now) : withCurrentColor(before, from);
            String end = withCurrentColor(after, to);
            boolean interpolable = !Objects.equals(start, end) && ValueInterpolator.interpolate(property, start, end, 0.5) != null;
            if (!interpolable && !Objects.equals(start, end) && CompoundInterpolator.carriesColor(property)) {
                // 片側だけが影の色を省いた組は、省いた色（currentcolor）を両端の要素の色で書いて補間する（M9-4 ③）
                String s2 = CompoundInterpolator.withColor(property, start, StyleProperties.currentColorText(from.typed()));
                String e2 = CompoundInterpolator.withColor(property, end, StyleProperties.currentColorText(to.typed()));
                if (ValueInterpolator.interpolate(property, s2, e2, 0.5) != null) {
                    start = s2;
                    end = e2;
                    interpolable = true;
                }
            }
            if (!interpolable) {
                entry.transitions.remove(property);
                return;
            }
            entry.transitions.put(property, new Transition(start, end, now, spec.durationMs(), spec.delayMs(), spec.easing()));
        });
        // 宣言の無いプロパティ（初期値へ向かう遷移。祖先の direction が変わって論理プロパティの写し先が移った margin-left ほか）の
        // 遷移は、要素の次の再スタイルでも捨てない（M8-6。以前は前後のどちらにも宣言が無いと捨て、終点へ飛んでいた）。止めるのは
        // transition-property がもう挙げないときだけ（CSS Transitions 1 §3）
        if (!entry.transitions.isEmpty()) {
            if (specs[0] == null) specs[0] = TransitionStarts.of(to.typed());
            List<TransitionTiming> listed = specs[0];
            entry.transitions.keySet().removeIf(p -> TransitionStarts.starting(listed, p) == null);
        }
        if (entry.colorTransition != null) {
            if (specs[0] == null) specs[0] = TransitionStarts.of(to.typed());
            if (TransitionStarts.starting(specs[0], CssProperty.COLOR) == null) entry.colorTransition = null;
        }
    }

    /** 文字色が {@code before} から {@code after} へ変わったときの遷移（{@code spec} が null・補間できないなら null。走っていれば今の色から）。 */
    private static Transition colorTransition(Transition running, TransitionTiming spec, String before, String after, long now) {
        if (spec == null || before == null || after == null) return null;
        String start = running != null && !running.finishedAt(now) ? running.valueAt(CssProperty.COLOR, now) : before;
        if (Objects.equals(start, after) || ValueInterpolator.interpolate(CssProperty.COLOR, start, after, 0.5) == null) return null;
        return new Transition(start, after, now, spec.durationMs(), spec.delayMs(), spec.easing());
    }

    private void updateAnimation(Entry entry, ComputedStyle target, Map<String, Keyframes> keyframes, long now) {
        AnimationTiming timing = AnimationParser.parse(target, keyframes::containsKey);
        if (timing == null) {
            entry.animation = null;
            return;
        }
        Keyframes source = keyframes.get(timing.name());
        Playing current = entry.animation;
        if (current != null && current.source == source && current.timing.name().equals(timing.name())) {
            // 同じ名前のまま。長さなどの指定の変更は反映するが、開始時刻は変えない。止めたら止めた時刻を覚え、動かしたら止めていた分だけ
            // 開始を後ろへずらす（CSS Animations 1 §3.10）
            long start = current.startMs;
            long pausedAt = current.pausedAt;
            if (timing.paused() && !current.paused()) pausedAt = now;
            else if (!timing.paused() && current.paused()) {
                start += now - current.pausedAt;
                pausedAt = Long.MIN_VALUE;
            }
            entry.animation = new Playing(timing, start, pausedAt, current.stops, source);
            return;
        }
        Map<String, List<Stop>> stops = stopsOf(source);
        entry.animation = stops.isEmpty() ? null : new Playing(timing, now, timing.paused() ? now : Long.MIN_VALUE, stops, source);
    }

    private static Map<String, List<Stop>> stopsOf(Keyframes source) {
        Map<String, List<Stop>> stops = new LinkedHashMap<>();
        for (KeyframeBlock block : source.blocks()) {
            for (Map.Entry<String, String> declaration : block.declarations().entrySet()) {
                // ショートハンド（border-radius・margin・outline・inset など）はロングハンドへ展開して、1 つずつ補間する
                Map<String, String> longhands = new LinkedHashMap<>();
                expandInto(declaration.getKey(), declaration.getValue().trim(), longhands, 0);
                for (Map.Entry<String, String> longhand : longhands.entrySet()) {
                    // 文字色の段は currentcolor を解くためだけに持つ（値は出さない。M9-4 ④）
                    if (!isGenericAnimatable(longhand.getKey()) && !DISCRETE_KEYFRAME_PROPERTIES.contains(longhand.getKey())
                            && !longhand.getKey().equals(CssProperty.COLOR)) continue;
                    stops.computeIfAbsent(longhand.getKey(), k -> new ArrayList<>()).add(new Stop(block.percent(), longhand.getValue().trim()));
                }
            }
        }
        for (List<Stop> list : stops.values()) list.sort(Comparator.comparingDouble(Stop::pct));
        return stops;
    }

    /**
     * 要素に今効いているアニメーションの値（目標値の上書き）。何も動いていなければ空。
     * キーフレームが値を出しているプロパティには遷移の値を重ねない（CSS Transitions 1 §3「そのプロパティが CSS Animation を受けていない間だけ
     * カスケードに足す」。描画の側の曲線と同じ順。M9-4 ②: 以前は遷移がキーフレームの上に重なった）。
     */
    public Map<String, String> sample(HtmlNode node, long now) {
        return sample(node, StyleMotionLog.ELEMENT, now);
    }

    /** {@link #sample} の、疑似要素 {@code pseudo} の版。 */
    public Map<String, String> sample(HtmlNode node, int pseudo, long now) {
        if (!hasEntries) return Map.of();
        synchronized (this) {
            Entry entry = tables[pseudo].get(node);
            if (entry == null || (entry.transitions.isEmpty() && (entry.animation == null || !entry.animation.generic))) return Map.of();
            Map<String, String> out = new LinkedHashMap<>();
            Playing playing = entry.animation;
            if (playing != null) {
                float pct = playing.timing.progressPct(playing.elapsed(now));
                if (!Float.isNaN(pct)) {
                    for (Map.Entry<String, List<Stop>> stops : playing.stops.entrySet()) {
                        if (stops.getKey().equals(CssProperty.COLOR)) continue; // 文字色は描画の側
                        String value = valueAtPct(stops.getKey(), stops.getValue(), pct, playing.timing.easing(), entry.target);
                        if (value != null) out.put(stops.getKey(), value);
                    }
                }
            }
            for (Map.Entry<String, Transition> t : entry.transitions.entrySet()) {
                if (t.getValue().finishedAt(now) || out.containsKey(t.getKey())) continue;
                out.put(t.getKey(), t.getValue().valueAt(t.getKey(), now));
            }
            return out;
        }
    }

    private static String valueAtPct(String property, List<Stop> stops, float pct, String easing, ComputedStyle target) {
        Stop previous = null;
        Stop next = null;
        for (Stop stop : stops) {
            if (stop.pct() <= pct) previous = stop;
            if (stop.pct() >= pct) {
                next = stop;
                break;
            }
        }
        // 0% / 100% が無ければ、要素自身の（アニメーションを重ねる前の）値がその端
        String base = target != null ? valueOf(target, property) : PropertyRegistry.initialValue(property);
        String from = previous != null ? previous.value() : base;
        String to = next != null ? next.value() : base;
        if (target != null) { // キーフレームと要素の値の currentcolor は要素の色で補間する（M7-6）
            from = withCurrentColor(from, target);
            to = withCurrentColor(to, target);
        }
        if (target != null && from != null && to != null && CompoundInterpolator.carriesColor(property)
                && ValueInterpolator.interpolate(property, from, to, 0.5) == null) {
            String color = StyleProperties.currentColorText(target.typed()); // 省いた影の色は要素の色（M9-4 ③）
            from = CompoundInterpolator.withColor(property, from, color);
            to = CompoundInterpolator.withColor(property, to, color);
        }
        float fromPct = previous != null ? previous.pct() : 0f;
        float toPct = next != null ? next.pct() : 100f;
        if (from == null || to == null) return null;
        float span = toPct - fromPct;
        float raw = span > 0f ? Math.clamp((pct - fromPct) / span, 0f, 1f) : 0f;
        double eased = EasingFunction.apply(raw, easing);
        String mixed = ValueInterpolator.interpolate(property, from, to, eased);
        return mixed != null ? mixed : (eased < 0.5 ? from : to);
    }

    /**
     * 時刻を進める。値が変わった（動いている）要素と、動き終えて最終値に戻す要素を返す。呼び出し側はそれらを再スタイルに回す。
     */
    public synchronized List<HtmlNode> advance(long now) {
        // 何も動いていない（静止フレーム）なら、一覧も反復子も作らずに返す
        if (!anyEntries()) return List.of();
        List<HtmlNode> changed = null;
        boolean emptied = false;
        for (Map<HtmlNode, Entry> entries : tables) for (Map.Entry<HtmlNode, Entry> e : entries.entrySet()) {
            Entry entry = e.getValue();
            boolean running = false;
            boolean finishedNow = false;
            if (entry.colorTransition != null && entry.colorTransition.finishedAt(now)) entry.colorTransition = null;
            if (entry.colorSource != null) {
                // currentcolor を解いている要素: 色が変わっている間は毎フレーム、止まった・終わったら 1 度だけ解き直す（M9-4 ④）
                if (colorChanging(entry.colorSource, now)) {
                    running = true;
                    entry.colorSettledReported = false;
                } else if (colorAt(entry.colorSource, now) == null) {
                    entry.colorSource = null;
                    finishedNow = true;
                } else if (!entry.colorSettledReported) {
                    entry.colorSettledReported = true;
                    finishedNow = true;
                }
            }
            var iterator = entry.transitions.entrySet().iterator();
            while (iterator.hasNext()) {
                Transition t = iterator.next().getValue();
                if (t.finishedAt(now)) {
                    iterator.remove();
                    finishedNow = true;
                } else {
                    running = true;
                }
            }
            Playing playing = entry.animation;
            if (playing != null && playing.generic) {
                if (playing.runningAt(now)) {
                    running = true;
                } else if (playing.paused()) {
                    // 止めている間は値が変わらない（止めた直後の再スタイルは observe の側が要求した）
                } else if (!entry.settledReported) {
                    entry.settledReported = true;
                    finishedNow = true;
                }
            }
            if (running || finishedNow) {
                if (changed == null) changed = new ArrayList<>();
                changed.add(e.getKey());
            } else if (entry.empty()) {
                // 解き直さない要素の空になった状態（文字色の遷移の記録だけが終わった）は捨てる。解き直す要素は observe が目標と比べてから捨てる
                entry.discard = true;
                emptied = true;
            }
        }
        if (emptied) {
            for (Map<HtmlNode, Entry> entries : tables) entries.values().removeIf(en -> en.discard);
            hasEntries = anyEntries();
        }
        boolean colors = false;
        for (Entry entry : tables[StyleMotionLog.ELEMENT].values()) colors |= tracksColor(entry);
        tracksColor = colors;
        return changed == null ? List.of() : changed;
    }

    /** 時刻とともに値が変わるものが残っているか（次のフレームを要求し続けるか）。 */
    public synchronized boolean isRunning(long now) {
        if (!hasEntries) return false;
        for (Map<HtmlNode, Entry> entries : tables) for (Entry entry : entries.values()) {
            if (!entry.transitions.isEmpty()) return true;
            Playing playing = entry.animation;
            if (playing != null && playing.generic && playing.runningAt(now)) return true;
            if (entry.colorSource != null && colorChanging(entry.colorSource, now)) return true;
        }
        return false;
    }

    /**
     * スタイルが {@code from} から {@code to} へ変わったとき、{@code to} の {@code transition} の組が遷移を始めるプロパティ（論理の側のプロパティ
     * と文字色）があるか（{@link TransitionStarts} と同じ照合。継ぎ直しの近道を通してよいかを決める。M9-4 ④）。
     */
    public static boolean startsOnChange(ComputedStyle from, ComputedStyle to) {
        List<TransitionTiming> specs = TransitionStarts.of(to.typed());
        if (specs.isEmpty()) return false;
        boolean[] starts = {false};
        ComputedStyle.diff(from, to, (property, paintOnly, inherited) -> {
            if (starts[0] || !(property.equals(CssProperty.COLOR) || isGenericAnimatable(property))) return;
            if (TransitionStarts.starting(specs, property) != null) starts[0] = true;
        });
        return starts[0];
    }

    /**
     * 要素 {@code node} の子が変化の後のスタイル（after-change style）を継ぐ親のスタイル: {@code node} が継ぐプロパティを遷移で動かしていれば、
     * 遷移の値を重ねない {@code node} の目標のスタイル。そうでなければ null（子は {@code node} の今のスタイルから継ぐ。キーフレームの値は
     * after-change style に含むので、キーフレームが動かしている間も null。CSS Transitions 1 §3。M9-4 ④）。
     */
    public Style afterChangeParent(HtmlNode node) {
        if (!hasEntries || node == null) return null;
        synchronized (this) {
            Entry entry = tables[StyleMotionLog.ELEMENT].get(node);
            if (entry == null || entry.target == null || entry.animation != null) return null;
            for (String property : entry.transitions.keySet()) {
                if (PropertyRegistry.isInherited(property)) return entry.target.typed();
            }
            return null;
        }
    }

    /**
     * 要素 {@code node}（算出値の文字色 {@code color}。補間を重ねない目標の色）の、時刻 {@code now} に動いている文字色（M9-4 ④）: 自分の文字色の
     * 遷移・キーフレームか、色を継いだ最も近い祖先のもの（目標の色が {@code color} と同じ祖先。描画の側の文字が継ぐ規則
     * {@code ItemComposer#ancestorTextColorAnimation} と同じ「同じ色なら継ぐ」）。動いていなければ null。
     */
    public MovingColor movingColor(HtmlNode node, int color, long now) {
        if (!hasEntries) return null;
        synchronized (this) {
            Map<HtmlNode, Entry> entries = tables[StyleMotionLog.ELEMENT];
            if (entries.isEmpty()) return null;
            for (HtmlNode n = node; n != null; n = n.parent()) {
                Entry e = entries.get(n);
                if (e == null || e.target == null) continue;
                if (e.target.typed().inheritedPaint.color != color) return null; // 色を継いでいない
                if (e.colorTransition == null && (e.animation == null || !e.animation.stops.containsKey(CssProperty.COLOR))) continue;
                Integer at = colorAt(e, now);
                return at == null ? null : new MovingColor(at, ColorParser.format(at), e);
            }
            return null;
        }
    }

    /**
     * 要素 {@code node} が {@code currentcolor} を動いている文字色 {@code moving}（null なら解いていない）で解いたことを記録する。解いている間は
     * {@link #advance} が毎フレーム要素を返し、色が止まったら 1 度だけ返す（M9-4 ④）。{@code target} は補間を重ねない目標のスタイル。
     */
    public void followColor(HtmlNode node, MovingColor moving, ComputedStyle target) {
        if (moving == null && !hasEntries) return;
        synchronized (this) {
            Map<HtmlNode, Entry> entries = tables[StyleMotionLog.ELEMENT];
            Entry e = entries.get(node);
            if (moving == null) {
                if (e != null && e.colorSource != null) {
                    e.colorSource = null;
                    if (e.empty()) entries.remove(node);
                    hasEntries = anyEntries();
                }
                return;
            }
            if (e == null) {
                e = new Entry();
                e.target = target;
                entries.put(node, e);
            }
            e.colorSource = (Entry) moving.source();
            hasEntries = true;
        }
    }

    /**
     * 描かなくなった要素 {@code node}（要素と疑似要素）の補間を捨てる（閉じた {@code details} の中身。M9-4 ④）。次に描くときは前のスタイルの
     * 無い要素として {@code @starting-style} から始める。
     */
    public void forget(HtmlNode node) {
        if (!hasEntries) return;
        synchronized (this) {
            for (Map<HtmlNode, Entry> entries : tables) entries.remove(node);
            hasEntries = anyEntries();
        }
    }

    public synchronized void clear() {
        for (Map<HtmlNode, Entry> entries : tables) entries.clear();
        hasEntries = false;
        tracksColor = false;
    }

    // ------------------------------------------------------------------

    /**
     * 補間はできないが、{@code @keyframes} に書かれたら 50% で切り替わる（離散的に動く）プロパティ。
     * {@code outline: 0 solid} → {@code outline: 6px solid} のように、ショートハンドが運ぶスタイルのキーワードも要る。
     */
    private static final Set<String> DISCRETE_KEYFRAME_PROPERTIES = Set.of(
            "outline-style", "border-top-style", "border-right-style", "border-bottom-style", "border-left-style", "visibility");

    /** ショートハンドを、ロングハンドまで再帰的に展開して {@code out} に入れる。ロングハンド・未知のプロパティはそのまま。 */
    static void expandInto(String property, String value, Map<String, String> out, int depth) {
        PropertyRegistry.Property declared = PropertyRegistry.get(property);
        if (declared == null || !declared.isShorthand() || declared.expander() == null || depth > 4) {
            out.put(property, value);
            return;
        }
        expandInto(declared, ParsedValue.parse(value), out, depth); // 字句を 1 回だけ読み、入れ子は読んだ値で分ける
    }

    private static void expandInto(PropertyRegistry.Property declared, ParsedValue value, Map<String, String> out, int depth) {
        for (Map.Entry<String, ParsedValue> part : declared.expander().apply(value).entrySet()) {
            if (part.getValue() == null) continue;
            PropertyRegistry.Property inner = PropertyRegistry.get(part.getKey());
            if (inner == null || !inner.isShorthand() || inner.expander() == null || depth + 1 > 4) out.put(part.getKey(), part.getValue().text());
            else expandInto(inner, part.getValue(), out, depth + 1);
        }
    }

    private static boolean isGenericAnimatable(String property) {
        PropertyRegistry.Property declared = PropertyRegistry.get(property);
        return declared != null && declared.animatable() && !declared.isShorthand() && PropertyRegistry.motionChannel(property) == 0;
    }

    /** 算出スタイルの値。宣言が無ければ初期値。 */
    private static String valueOf(ComputedStyle style, String property) {
        String value = style.get(property);
        return value != null ? value : PropertyRegistry.initialValue(property);
    }

    /** 値 {@code value} の素の {@code currentcolor} を要素 {@code style} の色で解いた字句（補間の端。{@code color} 自身は除く）。 */
    private static String withCurrentColor(String value, ComputedStyle style) {
        if (value == null || !UnitText.containsIgnoreCase(value, "currentcolor")) return value;
        return UnitText.replaceCurrentColor(value, StyleProperties.currentColorText(style.typed()));
    }

    private static boolean hasValue(String value) {
        return value != null && !value.isBlank() && !value.trim().equalsIgnoreCase("none");
    }
}
