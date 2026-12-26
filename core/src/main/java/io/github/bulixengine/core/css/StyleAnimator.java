package io.github.bulixengine.core.css;

import io.github.bulixengine.core.css.MotionTable.Channel;
import io.github.bulixengine.core.css.MotionTable.Element;
import io.github.bulixengine.core.css.MotionTable.KeyframeRun;
import io.github.bulixengine.core.css.MotionTable.MovingColor;
import io.github.bulixengine.core.css.MotionTable.Stop;
import io.github.bulixengine.core.css.MotionTable.Transition;
import io.github.bulixengine.core.dom.node.HtmlNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 算出スタイルの値を時間で動かす（CSS Transitions / Animations）、ビューにただ 1 つの<b>書き手</b>（補間の持ち手は 1 つ。M9-4 ⑦）。
 * {@link PropertyRegistry} で {@code animatable} と宣言されたプロパティのうち、描画の側のチャネル（{@link PropertyRegistry#motionChannel}。
 * 宣言の表の {@code .channel}）を持たないものは再スタイルで動かし（{@link #observe}）、チャネル（不透明度・変形・文字色・背景色）は同じ始動の
 * 時点に節ごとの不変の曲線（{@link MotionCurve}）を作って表に載せる（{@link #observeChannels}。描画・当たり判定・CSSOM がそれぞれの時刻で
 * 引く。同じ値を再スタイルで二重に動かさない）。
 *
 * <p>動く値は「アニメーションの起源」としてカスケードの結果に重ねる。再スタイルが {@link #sample} の値を生の宣言に足して算出し直すので、
 * レイアウトに効くプロパティ（{@code width}・{@code margin}・{@code font-size} など）が動けば再スタイルの比較が再レイアウトを要求し、色や角丸の
 * ような描画だけに効くものは描き直しだけで済む。</p>
 *
 * <p><b>不変の補間表</b>（M9-4 ③ の 1）: 状態は {@link MotionTable}（要素・疑似要素ごとの遷移とキーフレーム。端は型付きの {@link MotionValue}）。
 * 書き手はフレームの間の変更を下書きの表に積み（最初の変更で公開中の表を 1 度だけ写す）、{@link #commit} で新しい表として公開する
 * （{@link #published} はどのスレッドから読んでもよい）。読み手（{@link #sample}・{@link #isRunning} ほか）は下書きを含む今の表を読む。以前は
 * 節ごとの可変の状態を {@code synchronized} の下で書き換え、外から読める形が無かった。書き手の口は論理のスレッドの 1 本からだけ呼ぶ。</p>
 *
 * <p>時刻は呼び出し側が渡す。実時間に依らないので、テストはフレームごとの値を決定的に比べられる。</p>
 */
public final class StyleAnimator {

    /** 公開した表（{@link #commit} が替える。どのスレッドから読んでもよい）。 */
    private volatile MotionTable published = MotionTable.EMPTY;
    /**
     * このフレームの変更を積む下書き（再スタイルで動かすプロパティの表の組と、描画の側のチャネルの曲線の表。変更の無い方は null）と、それを
     * 読む表（書き手だけが読む。公開しない）。
     */
    private Map<HtmlNode, Element>[] draft;
    private IntKeyedTable<Channel> draftChannels;
    private MotionTable draftView;
    /** 文字色の遷移・キーフレームを持つ要素があるか（{@link #tracksColor}。{@link #observe} が立て、{@link #advance} が数え直す）。 */
    private boolean tracksColor;
    /** 観測 1 回の作業域（動くものが無かった観測で表の項を作らない。B9）。 */
    private final Work work = new Work();
    /**
     * 保留の開始（M9-4 ⑦。Web Animations 1 の pending: 開始時刻は次のフレームの時刻に決める）: フレームの外の組み立て（文書を読み込んだ・
     * 大きさを替えた）の間か（{@link #pendingStarts}）と、その間に始めた補間（再スタイルで動かすプロパティの項・描画の側のチャネルの鍵）と
     * 始めた時刻。{@link #advance} が次のフレームの時刻に始めたものへ替えて空にする。
     */
    private boolean pending;
    private final List<PendingStart> pendingElements = new ArrayList<>();
    private final IntKeyedTable<PendingCurve> pendingChannels = new IntKeyedTable<>();

    /** 保留の開始の 1 件（節 {@code node} の疑似要素 {@code pseudo} の項を時刻 {@code at} に書いた。書く前の項は {@code prior}。無ければ null）。 */
    private record PendingStart(HtmlNode node, int pseudo, double at, Element prior) { }

    /** チャネルの曲線の保留の開始の 1 件（時刻 {@code at} に書いた。保留の間の最初に書く前の曲線は {@code prior}。無ければ null）。 */
    private record PendingCurve(double at, MotionCurve prior) { }

    /**
     * 1 回の観測で節の補間を組み直す作業域（書き手だけが使う。使い回すので、遷移の変わらない観測は遷移の列を作らない）。遷移はプロパティごとに
     * 1 本で、数は宣言したプロパティの数（数本）なので並びを順に引く。
     */
    private static final class Work {
        final ArrayList<Transition> transitions = new ArrayList<>();
        /** 遷移の並びを替えたか（替えていなければ前の項の不変の列をそのまま使う）。 */
        boolean transitionsChanged;
        /** 前の目標と今の目標で値の違うプロパティがあったか（無く、ほかも変わらなければ表の項を替えない）。 */
        boolean styleChanged;
        KeyframeRun animation;
        Transition colorTransition;
        HtmlNode colorSource;

        Work load(Element e) {
            transitions.clear();
            transitionsChanged = false;
            styleChanged = false;
            animation = null;
            colorTransition = null;
            colorSource = null;
            if (e != null) {
                transitions.addAll(e.transitions());
                animation = e.animation();
                colorTransition = e.colorTransition();
                colorSource = e.colorSource();
            }
            return this;
        }

        int indexOf(String property) {
            for (int i = 0; i < transitions.size(); i++) if (transitions.get(i).property().equals(property)) return i;
            return -1;
        }

        Transition get(String property) {
            int i = indexOf(property);
            return i < 0 ? null : transitions.get(i);
        }

        void put(Transition t) {
            int i = indexOf(t.property());
            if (i < 0) transitions.add(t);
            else transitions.set(i, t);
            transitionsChanged = true;
        }

        void remove(String property) {
            int i = indexOf(property);
            if (i < 0) return;
            transitions.remove(i);
            transitionsChanged = true;
        }

        boolean empty() {
            return transitions.isEmpty() && animation == null && colorTransition == null && colorSource == null;
        }

        Element freeze(HtmlNode node, ComputedStyle target, Element existing) {
            List<Transition> ts = existing != null && !transitionsChanged ? existing.transitions()
                    : transitions.isEmpty() ? List.of() : List.copyOf(transitions);
            return new Element(target, ts, animation, colorTransition, colorSource, false,
                    existing != null && existing.colorSettledReported(), node.isConnected());
        }
    }

    // ------------------------------------------------------------------ 表

    /** 今の表（下書きがあればそれ。書き手のスレッドだけが読む）。 */
    private MotionTable current() {
        return draftView != null ? draftView : published;
    }

    /**
     * 下書きを含む今の表（論理のスレッドだけが読む。フレームの組み立ての途中で、始めたばかりの補間の重ねの文脈を引く。後の変更で中身が変わり
     * うるので持ち続けない。持つなら {@link #commit} の表）。
     */
    public MotionTable table() {
        return current();
    }

    /** 種類 {@code pseudo} の下書きの表（無ければ公開中の表を写して始める）。 */
    private Map<HtmlNode, Element> edit(int pseudo) {
        if (draft == null) {
            draft = MotionTable.copyTables(published);
            draftView = view();
        }
        return MotionTable.writable(draft, pseudo);
    }

    /** 描画の側のチャネルの曲線の下書きの表（無ければ公開中の表を写して始める）。 */
    private IntKeyedTable<Channel> editChannels() {
        if (draftChannels == null) {
            draftChannels = MotionTable.copyChannels(published);
            draftView = view();
        }
        return draftChannels;
    }

    /** 下書きを読む表（下書きの無い部分は公開中の表のまま）。 */
    private MotionTable view() {
        return MotionTable.draft(draft != null ? draft : published.tables(), draftChannels, published);
    }

    /**
     * このフレームの変更を新しい不変の表にして公開し、それを返す（変更が無ければ公開中の表）。論理のスレッドがフレームを確定するときに呼ぶ
     * （{@link #advance} もフレームの初めに呼ぶ）。
     */
    public MotionTable commit() {
        if (draftView != null) {
            boolean colors = published.tracksColor();
            if (draft != null) {
                colors = false;
                if (!draft[MotionTable.ELEMENT].isEmpty()) for (Element e : draft[MotionTable.ELEMENT].values()) colors |= e.tracksColor();
            }
            MotionTable next = MotionTable.publish(draft != null ? draft : published.tables(), draftChannels, published, colors);
            published = next.isEmpty() ? MotionTable.EMPTY : next;
            draft = null;
            draftChannels = null;
            draftView = null;
        }
        return published;
    }

    /** 直近に公開した表（{@link #commit}。どのスレッドから読んでもよい）。 */
    public MotionTable published() {
        return published;
    }

    /** 文字色の遷移・キーフレームを持つ要素があるか（{@code currentcolor} を解く子孫を継ぎ直しでなく全部を解く。M9-4 ④）。 */
    public boolean tracksColor() {
        return tracksColor;
    }

    // ------------------------------------------------------------------ 観測

    /**
     * 要素のスタイルを再計算した結果を見て、トランジションとアニメーションを始める・取り替える・止める。
     * 再スタイルのたびに、要素の目標値（アニメーションを重ねる前の算出スタイル）で呼ぶ。
     *
     * @param before この再スタイルの前の算出スタイル（アニメーションの値を含む）。初めて算出するなら null
     * @param target 変化の後のスタイル（CSS Transitions 1 §3 の after-change style: アニメーションの値を重ねず、親が遷移で動かしている継ぐ値は
     *               親の遷移を除いた値から継ぐ。{@link #afterChangeParent}）
     */
    public void observe(HtmlNode node, ComputedStyle before, ComputedStyle target, Map<String, Keyframes> keyframes, double now) {
        observe(node, MotionTable.ELEMENT, before, target, keyframes, now);
    }

    /** {@link #observe} の、疑似要素 {@code pseudo}（{@link MotionTable#ELEMENT} ほかの種類。{@code node} は持ち主の要素）の版。 */
    public void observe(HtmlNode node, int pseudo, ComputedStyle before, ComputedStyle target, Map<String, Keyframes> keyframes, double now) {
        VisualStyle r = target.typed().visual;
        boolean begins = AnimationTiming.declares(r) || (TransitionStarts.mayRun(r) && before != null);
        MotionTable table = current();
        if (!begins && table.size() == 0) return;
        Element existing = table.get(node, pseudo);
        if (existing == null && !begins) return;

        ComputedStyle changeFrom = existing != null && existing.target() != null ? existing.target() : before;
        Work w = work.load(existing);
        if (changeFrom != null && changeFrom != target) startTransitions(w, changeFrom, target, now);
        updateAnimation(w, target, keyframes, now);
        if (existing != null && !w.styleChanged && !w.transitionsChanged && w.animation == existing.animation()
                && w.colorTransition == existing.colorTransition() && w.colorSource == existing.colorSource() && !existing.settledReported()) {
            return; // 目標の値も補間も変わらない（動いている要素の毎フレームの解き直し）: 表の項を替えない（前の目標は同じ値）
        }

        if (w.empty()) {
            if (existing != null) edit(pseudo).remove(node);
        } else {
            Element e = w.freeze(node, target, existing);
            edit(pseudo).put(node, e);
            if (e.tracksColor()) tracksColor = true;
            if (pending) pendingElements.add(new PendingStart(node, pseudo, now, existing));
        }
    }

    /**
     * 解き直した節 {@code node}（{@code pseudo} は疑似要素の種類。{@code node} は持ち主の要素）のスタイルが {@code before}（初めて・箱を作って
     * いなかったなら null。{@code @starting-style} の始まりを含む）から {@code after}（箱を作らなくなったなら null）へ変わったのを見て、描画の側の
     * チャネル（不透明度・変形・文字色・背景色）の曲線を時刻 {@code now} に始める・替える・止める（M9-4 ⑦。{@link #observe} と同じ始動の時点・
     * 同じ時刻）。{@code keyframes} は文書の {@code @keyframes}、{@code rootW}・{@code rootH} はビューポート（変形の {@code vw}・{@code vh}）。
     * 補間する群が同じ実体の変化と、どちらも補間を宣言しない変化は見ない（費用は解き直した節のうち補間を宣言したものの数に比例する）。
     */
    public void observeChannels(HtmlNode node, int pseudo, Style before, Style after, Map<String, Keyframes> keyframes, int rootW, int rootH,
                                double now) {
        if (node == null || !ChannelCurves.mayChange(before, after)) return;
        int key = MotionTable.keyOf(node.paintHandle(), pseudo);
        if (key == 0) return; // 文書の外の節（番号を持たない）は曲線を持たない
        Channel c = channelOf(node, key);
        MotionCurve cur = c != null ? c.curve() : null;
        MotionCurve next = ChannelCurves.next(cur, before, after, keyframes != null ? keyframes : Map.of(), rootW, rootH, now);
        if (next == cur) return;
        if (next == null) {
            editChannels().remove(key);
            return;
        }
        editChannels().put(key, new Channel(node, next, ChannelCurves.keyframesStack(next)));
        if (pending && !pendingChannels.containsKey(key)) pendingChannels.put(key, new PendingCurve(now, cur));
    }

    /**
     * フレームの外の組み立ての間か（M9-4 ⑦。ビューがフレームの外で箱の木を組む間だけ立てる）。立てている間に始めた補間は保留の開始で、次の
     * {@link #advance} がそのフレームの時刻に始めたものに替える（Web Animations 1 §4.4: 開始時刻は次のフレームで決まる。以前は描画の側のチャネル
     * だけが記録を次のフレームで引き取ってそうし、再スタイルで動かすプロパティは組み立ての時計の時刻に始めた）。
     */
    public void pendingStarts(boolean on) {
        pending = on;
    }

    /** 保留の開始を時刻 {@code now} に始めたものに替える（{@link #advance} の初め）。 */
    private void startPending(double now) {
        for (PendingStart p : pendingElements) {
            Element e = current().get(p.node, p.pseudo);
            if (e != null) {
                Element moved = e.rebased(p.at, now, p.prior);
                if (moved != e) edit(p.pseudo).put(p.node, moved);
            }
        }
        pendingElements.clear();
        for (int key : pendingChannels.sortedKeys()) { // 読み込み・大きさの変更の後だけ（毎フレームではない）
            PendingCurve p = pendingChannels.get(key);
            Channel c = current().channel(key);
            if (c == null) continue;
            MotionCurve moved = c.curve().rebased(p.at(), now, p.prior());
            if (moved != c.curve()) editChannels().put(key, new Channel(c.node(), moved, c.keyframesStack()));
        }
        pendingChannels.clear();
    }

    @SuppressWarnings("unchecked")
    private static void startTransitions(Work w, ComputedStyle from, ComputedStyle to, double now) {
        // 値が違うプロパティだけを見る（全プロパティの和集合を作らない）。宣言が無いプロパティは初期値と比べる
        List<TransitionTiming>[] specs = new List[1];
        ComputedStyle.diff(from, to, (property, paintOnly, inherited) -> {
            w.styleChanged = true;
            if (property.equals(CssProperty.COLOR)) { // 文字色は描画の側が動かす。currentcolor を解く始点・終点だけを持つ（M9-4 ④）
                if (specs[0] == null) specs[0] = TransitionStarts.of(to.typed());
                w.colorTransition = colorTransition(w.colorTransition, TransitionStarts.starting(specs[0], property),
                        MotionTable.valueOf(from, property), MotionTable.valueOf(to, property), now);
                return;
            }
            if (!isGenericAnimatable(property)) return;
            String before = MotionTable.valueOf(from, property);
            String after = MotionTable.valueOf(to, property);
            if (Objects.equals(before, after)) return;
            if (specs[0] == null) specs[0] = TransitionStarts.of(to.typed());
            TransitionTiming spec = TransitionStarts.starting(specs[0], property); // 描画の側と同じ 1 か所（M9-4 ①）
            if (spec == null || before == null || after == null) {
                w.remove(property);
                return;
            }
            // 継いだ値の変化も遷移を始める（M9-4 ④）。親の遷移が動かしている値は、呼び手が親の遷移を除いた値から継いだスタイルを渡す
            // （afterChangeParent）。動いている最中に目標が変わったときは、いまの値から始める（途中の値を飛び越えない）。算出値の currentcolor は
            // 語のままなので、補間の端はそれぞれの要素の色で解く（M7-6）
            Transition running = w.get(property);
            String start = running != null ? running.valueAt(now) : MotionTable.withCurrentColor(before, from);
            String end = MotionTable.withCurrentColor(after, to);
            if (Objects.equals(start, end)) {
                w.remove(property);
                return;
            }
            MotionValue s = MotionValue.of(property, start);
            MotionValue e = MotionValue.of(property, end);
            boolean interpolable = MotionValue.interpolable(property, s, e);
            if (!interpolable && CompoundInterpolator.carriesColor(property)) {
                // 片側だけが影の色を省いた組は、省いた色（currentcolor）を両端の要素の色で書いて補間する（M9-4 ③）
                MotionValue s2 = MotionValue.of(property, CompoundInterpolator.withColor(property, start, StyleProperties.currentColorText(from.typed())));
                MotionValue e2 = MotionValue.of(property, CompoundInterpolator.withColor(property, end, StyleProperties.currentColorText(to.typed())));
                if (MotionValue.interpolable(property, s2, e2)) {
                    s = s2;
                    e = e2;
                    interpolable = true;
                }
            }
            if (!interpolable) {
                w.remove(property);
                return;
            }
            w.put(new Transition(property, s, e, now, spec.durationMs(), spec.delayMs(), spec.easing()));
        });
        // 宣言の無いプロパティ（初期値へ向かう遷移。祖先の direction が変わって論理プロパティの写し先が移った margin-left ほか）の
        // 遷移は、要素の次の再スタイルでも捨てない（M8-6）。止めるのは transition-property がもう挙げないときだけ（CSS Transitions 1 §3）
        if (!w.transitions.isEmpty()) {
            if (specs[0] == null) specs[0] = TransitionStarts.of(to.typed());
            List<TransitionTiming> listed = specs[0];
            for (int i = w.transitions.size() - 1; i >= 0; i--) {
                if (TransitionStarts.starting(listed, w.transitions.get(i).property()) == null) {
                    w.transitions.remove(i);
                    w.transitionsChanged = true;
                }
            }
        }
        if (w.colorTransition != null) {
            if (specs[0] == null) specs[0] = TransitionStarts.of(to.typed());
            if (TransitionStarts.starting(specs[0], CssProperty.COLOR) == null) w.colorTransition = null;
        }
    }

    /** 文字色が {@code before} から {@code after} へ変わったときの遷移（{@code spec} が null・補間できないなら null。走っていれば今の色から）。 */
    private static Transition colorTransition(Transition running, TransitionTiming spec, String before, String after, double now) {
        if (spec == null || before == null || after == null) return null;
        String start = running != null && !running.finishedAt(now) ? running.valueAt(now) : before;
        if (Objects.equals(start, after)) return null;
        MotionValue s = MotionValue.of(CssProperty.COLOR, start);
        MotionValue e = MotionValue.of(CssProperty.COLOR, after);
        if (!MotionValue.interpolable(CssProperty.COLOR, s, e)) return null;
        return new Transition(CssProperty.COLOR, s, e, now, spec.durationMs(), spec.delayMs(), spec.easing());
    }

    private static void updateAnimation(Work w, ComputedStyle target, Map<String, Keyframes> keyframes, double now) {
        AnimationTiming timing = AnimationTiming.of(target.typed().visual, keyframes::containsKey);
        if (timing == null) {
            w.animation = null;
            return;
        }
        Keyframes source = keyframes.get(timing.name());
        KeyframeRun current = w.animation;
        if (current != null && current.source() == source && current.timing().name().equals(timing.name())) {
            // 同じ名前のまま。長さなどの指定の変更は反映するが、開始時刻は変えない。止めたら止めた時刻を覚え、動かしたら止めていた分だけ
            // 開始を後ろへずらす（CSS Animations 1 §3.10）
            double start = current.startMs();
            double pausedAt = current.pausedAt();
            if (timing.paused() && !current.paused()) pausedAt = now;
            else if (!timing.paused() && current.paused()) {
                start += now - current.pausedAt();
                pausedAt = Double.NEGATIVE_INFINITY;
            }
            if (!timing.equals(current.timing()) || start != current.startMs() || pausedAt != current.pausedAt()) {
                w.animation = KeyframeRun.of(timing, start, pausedAt, current.stops(), source);
            }
            return;
        }
        Map<String, List<Stop>> stops = stopsOf(source);
        w.animation = stops.isEmpty() ? null : KeyframeRun.of(timing, now, timing.paused() ? now : Double.NEGATIVE_INFINITY, stops, source);
    }

    /** {@code @keyframes} の段を、論理の側が動かすプロパティごとの割合の昇順の段にする（値は 1 度だけ型付きに読む）。 */
    private static Map<String, List<Stop>> stopsOf(Keyframes source) {
        Map<String, List<Stop>> stops = new LinkedHashMap<>();
        for (KeyframeBlock block : source.blocks()) {
            for (Map.Entry<String, String> declaration : block.declarations().entrySet()) {
                // ショートハンド（border-radius・margin・outline・inset など）はロングハンドへ展開して、1 つずつ補間する
                Map<String, String> longhands = new LinkedHashMap<>();
                expandInto(declaration.getKey(), declaration.getValue().trim(), longhands, 0);
                for (Map.Entry<String, String> longhand : longhands.entrySet()) {
                    String property = longhand.getKey();
                    // 文字色の段は currentcolor を解くためだけに持つ（値は出さない。M9-4 ④）
                    if (!isGenericAnimatable(property) && !DISCRETE_KEYFRAME_PROPERTIES.contains(property) && !property.equals(CssProperty.COLOR)) continue;
                    String text = longhand.getValue().trim();
                    MotionValue typed = UnitText.containsIgnoreCase(text, "currentcolor") ? null : MotionValue.of(property, text);
                    stops.computeIfAbsent(property, k -> new ArrayList<>()).add(new Stop(block.percent(), text, typed, block.easing()));
                }
            }
        }
        if (stops.isEmpty()) return Map.of(); // 描画の側のチャネルだけのキーフレーム（論理の側は持たない）
        for (Map.Entry<String, List<Stop>> e : stops.entrySet()) {
            List<Stop> sorted = e.getValue();
            sorted.sort(Comparator.comparingDouble(Stop::pct));
            // 同じ進行度の段は後の宣言が勝つ（描画の側の曲線と同じ）
            List<Stop> last = new ArrayList<>(sorted.size());
            for (Stop s : sorted) {
                if (!last.isEmpty() && last.getLast().pct() == s.pct()) last.removeLast();
                last.add(s);
            }
            e.setValue(List.copyOf(last));
        }
        return java.util.Collections.unmodifiableMap(stops);
    }

    // ------------------------------------------------------------------ 読み手

    /**
     * 要素に今効いているアニメーションの値（目標値の上書き）。何も動いていなければ空。キーフレームが値を出しているプロパティには遷移の値を
     * 重ねない（{@link Element#sample}）。
     */
    public Map<String, String> sample(HtmlNode node, double now) {
        return sample(node, MotionTable.ELEMENT, now);
    }

    /** {@link #sample} の、疑似要素 {@code pseudo} の版。 */
    public Map<String, String> sample(HtmlNode node, int pseudo, double now) {
        return current().sample(node, pseudo, now);
    }

    /** 時刻とともに値が変わるものが残っているか（次のフレームを要求し続けるか。{@link MotionTable#runningAt}）。 */
    public boolean isRunning(double now) {
        MotionTable table = current();
        return table.size() != 0 && table.runningAt(now);
    }

    /** 要素 {@code node} の子が継ぐ変化の後の親のスタイル（{@link MotionTable#afterChangeParent}）。 */
    public Style afterChangeParent(HtmlNode node) {
        MotionTable table = current();
        return table.size() == 0 ? null : table.afterChangeParent(node);
    }

    /** 要素 {@code node} の、時刻 {@code now} に動いている文字色（{@link MotionTable#movingColor}）。 */
    public MovingColor movingColor(HtmlNode node, int color, double now) {
        MotionTable table = current();
        return table.size() == 0 ? null : table.movingColor(node, color, now);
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

    // ------------------------------------------------------------------ 時刻

    /**
     * 時刻を進める。値が変わった（動いている）要素と、動き終えて最終値に戻す要素を返す。呼び出し側はそれらを再スタイルに回す。前のフレームの
     * 変更を公開してから進め、文書から外れた節の補間は捨てる（CSS Transitions 1 §3・CSS Animations 1 §3: 要素が描かれなくなれば取り消す。
     * 以前は節を弱い参照の表で持ち、外した節を戻すと前の遷移が続いた）。
     */
    public List<HtmlNode> advance(double now) {
        if (!pendingElements.isEmpty() || !pendingChannels.isEmpty()) startPending(now);
        MotionTable table = commit();
        if (table.isEmpty()) { // 何も動いていない（静止フレーム）なら、一覧も反復子も作らずに返す
            tracksColor = false;
            return List.of();
        }
        dropEndedChannels(table, now);
        if (table.size() == 0) {
            tracksColor = false;
            return List.of();
        }
        List<HtmlNode> changed = null;
        for (int kind = 0; kind < 3; kind++) {
            Map<HtmlNode, Element> entries = table.table(kind);
            if (entries.isEmpty()) continue;
            for (HtmlNode node : entries.keySet()) { // 鍵で回る（同一性の表の項の反復は項ごとに包みを作る）
                Element e = entries.get(node);
                if (e.connected() && !node.isConnected()) {
                    edit(kind).remove(node);
                    continue;
                }
                boolean running = false;
                boolean finishedNow = false;
                Transition colorT = e.colorTransition() != null && e.colorTransition().finishedAt(now) ? null : e.colorTransition();
                HtmlNode colorSource = e.colorSource();
                boolean colorSettled = e.colorSettledReported();
                if (colorSource != null) {
                    // currentcolor を解いている要素: 色が変わっている間は毎フレーム、止まった・終わったら 1 度だけ解き直す（M9-4 ④）
                    Element source = table.get(colorSource, MotionTable.ELEMENT);
                    if (source != null && source.colorChanging(now)) {
                        running = true;
                        colorSettled = false;
                    } else if (source == null || source.colorAt(now) == null) {
                        colorSource = null;
                        finishedNow = true;
                    } else if (!colorSettled) {
                        colorSettled = true;
                        finishedNow = true;
                    }
                }
                List<Transition> transitions = e.transitions();
                int finished = 0;
                for (Transition t : transitions) if (t.finishedAt(now)) finished++;
                if (finished > 0) {
                    finishedNow = true;
                    List<Transition> left = new ArrayList<>(transitions.size() - finished);
                    for (Transition t : transitions) if (!t.finishedAt(now)) left.add(t);
                    transitions = List.copyOf(left);
                }
                if (!transitions.isEmpty()) running = true;
                boolean settled = e.settledReported();
                KeyframeRun playing = e.animation();
                if (playing != null && playing.generic()) {
                    if (playing.runningAt(now)) {
                        running = true;
                    } else if (playing.paused()) {
                        // 止めている間は値が変わらない（止めた直後の再スタイルは observe の側が要求した）
                    } else if (!settled) {
                        settled = true;
                        finishedNow = true;
                    }
                }
                Element next = colorT == e.colorTransition() && colorSource == e.colorSource() && colorSettled == e.colorSettledReported()
                        && transitions == e.transitions() && settled == e.settledReported() ? e
                        : new Element(e.target(), transitions, playing, colorT, colorSource, settled, colorSettled, e.connected());
                if (running || finishedNow) {
                    if (changed == null) changed = new ArrayList<>();
                    changed.add(node);
                    if (next != e) edit(kind).put(node, next);
                } else if (next.empty()) {
                    // 解き直さない要素の空になった状態（文字色の遷移の記録だけが終わった）は捨てる。解き直す要素は observe が目標と比べてから捨てる
                    edit(kind).remove(node);
                } else if (next != e) {
                    edit(kind).put(node, next);
                }
            }
        }
        boolean colors = false;
        Map<HtmlNode, Element> elements = current().table(MotionTable.ELEMENT);
        if (!elements.isEmpty()) for (Element e : elements.values()) colors |= e.tracksColor();
        tracksColor = colors;
        return changed == null ? List.of() : changed;
    }

    /**
     * 描画の側のチャネルの曲線のうち、終わった遷移だけの曲線（キーフレームを持たない）と、文書から外れた・番号の替わった節の曲線を捨てる
     * （CSS Transitions 1 §3・CSS Animations 1 §3。走っている曲線の数に比例する）。
     */
    private void dropEndedChannels(MotionTable table, double now) { // table は公開した表（詰めた列を持つ）
        for (int i = 0, n = table.channelCount(); i < n; i++) {
            int key = table.channelKeyAt(i);
            Channel c = table.channelAt(i);
            if (!c.attached(key) || (!c.curve().activeAt(now) && c.curve().animation() == null)) editChannels().remove(key);
        }
    }

    // ------------------------------------------------------------------ そのほかの変更

    /**
     * 要素 {@code node} が {@code currentcolor} を動いている文字色 {@code moving}（null なら解いていない）で解いたことを記録する。解いている間は
     * {@link #advance} が毎フレーム要素を返し、色が止まったら 1 度だけ返す（M9-4 ④）。{@code target} は補間を重ねない目標のスタイル。
     */
    public void followColor(HtmlNode node, MovingColor moving, ComputedStyle target) {
        MotionTable table = current();
        if (moving == null && table.size() == 0) return;
        Element e = table.get(node, MotionTable.ELEMENT);
        if (moving == null) {
            if (e != null && e.colorSource() != null) {
                Element next = withColorSource(e, null);
                if (next.empty()) edit(MotionTable.ELEMENT).remove(node);
                else edit(MotionTable.ELEMENT).put(node, next);
            }
            return;
        }
        if (e == null) {
            e = new Element(target, List.of(), null, null, null, false, false, node.isConnected());
        } else if (e.colorSource() == moving.source()) {
            return; // 同じ持ち主の色を追い続ける（表を作り直さない）
        }
        edit(MotionTable.ELEMENT).put(node, withColorSource(e, moving.source()));
    }

    private static Element withColorSource(Element e, HtmlNode source) {
        return new Element(e.target(), e.transitions(), e.animation(), e.colorTransition(), source, e.settledReported(),
                e.colorSettledReported(), e.connected());
    }

    /** 補間を 1 つも持たないか。 */
    public boolean idle() {
        return current().isEmpty();
    }

    /**
     * 描かなくなった要素 {@code node}（要素と疑似要素）の補間を捨てる（閉じた {@code details} の中身。M9-4 ④・文書から外れて戻った要素。M6a-11）。
     * 次に描くときは前のスタイルの無い要素として {@code @starting-style} から始める。
     */
    public void forget(HtmlNode node) {
        MotionTable table = current();
        if (table.isEmpty()) return;
        for (int kind = 0; kind < 3; kind++) {
            if (table.get(node, kind) != null) edit(kind).remove(node);
            int key = MotionTable.keyOf(node.paintHandle(), kind);
            if (key != 0 && channelOf(node, key) != null) editChannels().remove(key);
        }
    }

    /** 節 {@code node} の鍵 {@code key} の曲線（無ければ null。番号が再利用された前の節の曲線は、次の {@link #advance} が捨てるまで残る）。 */
    private Channel channelOf(HtmlNode node, int key) {
        Channel c = current().channel(key);
        return c != null && c.node() == node ? c : null;
    }

    /** 全ての補間を捨て、空の表を公開する。 */
    public void clear() {
        draft = null;
        draftChannels = null;
        draftView = null;
        pendingElements.clear();
        pendingChannels.clear();
        published = MotionTable.EMPTY;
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
}
