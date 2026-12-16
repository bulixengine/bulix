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

        Playing(AnimationTiming timing, long startMs, long pausedAt, Map<String, List<Stop>> stops, Keyframes source) {
            this.timing = timing;
            this.startMs = startMs;
            this.pausedAt = pausedAt;
            this.stops = stops;
            this.source = source;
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

    private boolean anyEntries() {
        return !tables[0].isEmpty() || !tables[1].isEmpty() || !tables[2].isEmpty();
    }

    /**
     * 要素のスタイルを再計算した結果を見て、トランジションとアニメーションを始める・取り替える・止める。
     * 再スタイルのたびに、要素の目標値（アニメーションを重ねる前の算出スタイル）で呼ぶ。
     *
     * @param before      この再スタイルの前の算出スタイル（アニメーションの値を含む）。初めて算出するなら null
     * @param parentStyle 親の算出値（継承による変化をトランジションにしないために見る）
     */
    public void observe(HtmlNode node, ComputedStyle before, ComputedStyle target, Style parentStyle,
                        Map<String, Keyframes> keyframes, long now) {
        observe(node, StyleMotionLog.ELEMENT, before, target, parentStyle, keyframes, now);
    }

    /** {@link #observe} の、疑似要素 {@code pseudo}（{@link StyleMotionLog} の種類。{@code node} は持ち主の要素）の版。 */
    public void observe(HtmlNode node, int pseudo, ComputedStyle before, ComputedStyle target, Style parentStyle,
                        Map<String, Keyframes> keyframes, long now) {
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
                startTransitions(entry, changeFrom, target, parentStyle, now);
            }
            updateAnimation(entry, target, keyframes, now);

            if (entry.transitions.isEmpty() && entry.animation == null) {
                if (existing != null) {
                    entries.remove(node);
                    hasEntries = anyEntries();
                }
            } else {
                entry.target = target;
                entry.settledReported = false;
                if (existing == null) { entries.put(node, entry); spare = null; }
                hasEntries = true;
            }
        }
    }

    private void startTransitions(Entry entry, ComputedStyle from, ComputedStyle to, Style parentStyle, long now) {
        // 値が違うプロパティだけを見る（全プロパティの和集合を作らない）。宣言が無いプロパティは初期値と比べる
        List<TransitionTiming>[] specs = new List[1];
        ComputedStyle.diff(from, to, (property, paintOnly, inherited) -> {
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
            // 親から継承した値が動いているだけなら、子のトランジションにはしない（親のものが子へ流れる）
            if (PropertyRegistry.isInherited(property) && parentStyle != null && after.equals(parentStyle.cssProperty(property))) {
                entry.transitions.remove(property);
                return;
            }
            // 動いている最中に目標が変わったときは、いまの値から始める（途中の値を飛び越えない）。算出値の currentcolor は語のままなので、
            // 補間の端はそれぞれの要素の色で解く（M7-6。以前は宣言の無い枠線の色からの遷移が補間されず終点へ飛んでいた）
            String start = running != null ? running.valueAt(property, now) : withCurrentColor(before, from);
            String end = withCurrentColor(after, to);
            if (Objects.equals(start, end) || ValueInterpolator.interpolate(property, start, end, 0.5) == null) {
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
                    if (!isGenericAnimatable(longhand.getKey()) && !DISCRETE_KEYFRAME_PROPERTIES.contains(longhand.getKey())) continue;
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
            if (entry == null) return Map.of();
            Map<String, String> out = new LinkedHashMap<>();
            Playing playing = entry.animation;
            if (playing != null) {
                float pct = playing.timing.progressPct(playing.elapsed(now));
                if (!Float.isNaN(pct)) {
                    for (Map.Entry<String, List<Stop>> stops : playing.stops.entrySet()) {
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
        for (Map<HtmlNode, Entry> entries : tables) for (Map.Entry<HtmlNode, Entry> e : entries.entrySet()) {
            Entry entry = e.getValue();
            boolean running = false;
            boolean finishedNow = false;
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
            if (playing != null) {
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
            }
        }
        return changed == null ? List.of() : changed;
    }

    /** 時刻とともに値が変わるものが残っているか（次のフレームを要求し続けるか）。 */
    public synchronized boolean isRunning(long now) {
        if (!hasEntries) return false;
        for (Map<HtmlNode, Entry> entries : tables) for (Entry entry : entries.values()) {
            if (!entry.transitions.isEmpty()) return true;
            Playing playing = entry.animation;
            if (playing != null && playing.runningAt(now)) return true;
        }
        return false;
    }

    public synchronized void clear() {
        for (Map<HtmlNode, Entry> entries : tables) entries.clear();
        hasEntries = false;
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
