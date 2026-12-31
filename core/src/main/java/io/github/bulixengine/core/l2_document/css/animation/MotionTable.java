package io.github.bulixengine.core.l2_document.css.animation;

import io.github.bulixengine.core.l2_document.css.keyword_types.EasingFunction;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.StyleProperties;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssProperty;
import io.github.bulixengine.core.l2_document.css.css_syntax.IntKeyedTable;
import io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitText;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ビューの補間（遷移とキーフレーム）の<b>不変の表</b>（BX-329 ③ の 1・⑦）。補間の持ち手はビューにこれ 1 つ。
 *
 * <p>2 つの部分を持つ。<b>再スタイルで動かすプロパティ</b>（描画の側のチャネルを持たないもの）は、要素と疑似要素（{@link #ELEMENT}・
 * {@link #BEFORE}・{@link #AFTER}）ごとに、遷移（プロパティ・両端の型付きの値 {@link MotionValue}・開始時刻・長さ・遅れ・時間関数）と走っている
 * キーフレーム（時間の指定・開始と止めた時刻・プロパティごとの型付きの段）を持つ。<b>描画の側のチャネル</b>（不透明度・変形・文字色・背景色）は、
 * 節の鍵（{@link #keyOf}）ごとの不変の曲線（{@link Channel}・{@link MotionCurve}）を持ち、描画・当たり判定・CSSOM がそれぞれの時刻で引く
 * （property tree の動いている値はこの表から作る）。</p>
 *
 * <p>書き手は {@link StyleAnimator} の 1 つだけで（論理のスレッド）、両方の部分を同じ始動の時点（スタイルの解決の段がスタイルの変化を見た時刻）
 * に書き、フレームの変更をまとめて新しい表にして公開する（{@link StyleAnimator#commit}）。公開した表は後の変更で変わらないので、どのスレッドから
 * 読んでもよい（節は同一性の札としてだけ使い、節の中身は論理のスレッドの外で読まない。{@link #channelsAt}・{@link #stackingAt} は節の番号を
 * 読むので論理のスレッドから呼ぶ）。以前は描画の側のチャネルの曲線を別の持ち手（{@code StyleMotion}）が、スタイルの解決の段の記録
 * （{@code StyleMotionLog}）を次のフレームの初めに引き取って作った（持ち手 2 つ・始める時刻 2 つ）。</p>
 *
 * <p>読み手は時刻を渡して値を引く（{@link #sample}）。表を作り直すのは補間を始める・替える・終える・止めるときと、論理の側が節を解き直して
 * 目標のスタイルが替わったときだけで、費用は動いている節の数に比例する（決定 Y）。</p>
 */
public final class MotionTable {
    /** 疑似要素の種類: 要素そのもの・{@code ::before}・{@code ::after}。 */
    public static final int ELEMENT = 0, BEFORE = 1, AFTER = 2;
    /** 描画の側のチャネルの鍵の、疑似要素の印（持ち主の節の番号に足す。{@link #keyOf}）。 */
    public static final int KEY_BEFORE = 1 << 30, KEY_AFTER = 1 << 29;
    private static final int HANDLE_MASK = KEY_AFTER - 1;

    private static final int[] NO_KEYS = new int[0];
    private static final Channel[] NO_CHANNELS = new Channel[0];

    /** 何も動いていない表。 */
    public static final MotionTable EMPTY = new MotionTable(newTables(), null, NO_KEYS, NO_CHANNELS, false, false);

    /**
     * 要素 {@code handle}（節の番号 {@code HtmlNode#paintHandle}）の疑似要素 {@code pseudo} の鍵（要素は番号、疑似要素は番号に印を足した数。
     * 番号が範囲の外なら 0）。描画の側のチャネルの曲線・property tree の動いている値・走っている補間の重ねの文脈が同じ鍵を使う。
     */
    public static int keyOf(int handle, int pseudo) {
        if (handle <= 0 || handle > HANDLE_MASK) return 0;
        return pseudo == BEFORE ? handle | KEY_BEFORE : pseudo == AFTER ? handle | KEY_AFTER : handle;
    }

    /** 鍵 {@code key} の（疑似要素なら持ち主の）節の番号。 */
    public static int handleOf(int key) {
        return key & HANDLE_MASK;
    }

    /**
     * 描画の側のチャネルの曲線 1 本（BX-329 ⑦）。{@code node} は鍵の（疑似要素なら持ち主の）節（文書から外れた・番号が替わったかを見て、重ねの
     * 文脈の変化を台帳へ届ける）、{@code keyframesStack} はキーフレームが変形か不透明度を宣言しているか（{@link MotionCurve#stacksAt}）。
     */
    public record Channel(HtmlNode node, MotionCurve curve, boolean keyframesStack) {
        /** 節がまだ文書にあり、鍵の番号のままか（論理のスレッドから呼ぶ）。 */
        boolean attached(int key) {
            return node.hasNodeId() && node.paintHandle() == handleOf(key); // 外れた節に番号を振らない
        }
    }

    /**
     * 遷移 1 本（CSS Transitions 1 §3）: 時刻 {@code startMs} に始め、{@code delayMs}（負なら途中から）待ってから {@code durationMs} かけて
     * {@code from} から {@code to} へ動く。
     */
    public record Transition(String property, MotionValue from, MotionValue to, double startMs, int durationMs, int delayMs, EasingFunction easing) {
        /**
         * 時刻 {@code at} に始めた遷移なら時刻 {@code now} に始めたものに替えた遷移（{@link StyleAnimator} の保留の開始。BX-329 ⑦）。前から走って
         * いた遷移（{@code prior} の項にある）は替えない。
         */
        Transition rebased(double at, double now, Element prior) {
            if (startMs != at || at == now || (prior != null && prior.transitions.contains(this)) || (prior != null && equals(prior.colorTransition))) {
                return this;
            }
            return new Transition(property, from, to, now, durationMs, delayMs, easing);
        }

        /** 時刻 {@code now} に終えているか。 */
        public boolean finishedAt(double now) {
            return now >= startMs + delayMs + durationMs;
        }

        /** 時刻 {@code now} の値の字句（始まる前は始点、終えた後は終点。補間できない組は進行度 0.5 で切り替える）。 */
        public String valueAt(double now) {
            if (now < startMs + delayMs) return from.text();
            if (finishedAt(now)) return to.text();
            float raw = (float) (now - startMs - delayMs) / durationMs;
            double eased = easing.apply(raw);
            String mixed = MotionValue.mix(property, from, to, eased);
            return mixed != null ? mixed : (eased < 0.5 ? from.text() : to.text());
        }
    }

    /**
     * キーフレームの 1 段の値（割合 {@code pct}）。{@code value} は字句 {@code text} を段を読んだときに型付きにした値（{@code currentcolor} と
     * {@code var()} は要素の算出の段が解いてある。{@code NamedRules}）。
     */
    public record Stop(float pct, String text, MotionValue value, EasingFunction easing) {}

    /**
     * 走っている {@code @keyframes}（CSS Animations 1）。{@code startMs} は止めていた間の分だけ後ろへずらした開始時刻、{@code pausedAt} は止めた
     * 時刻（動いていれば {@code Double#NEGATIVE_INFINITY}）、{@code stops} はプロパティごとの割合の昇順の段。{@code generic} は文字色のほかに論理の側が
     * 動かすプロパティがあるか（文字色の段だけなら {@code currentcolor} を解くためだけに持ち、時刻を進めても要素を解き直さない。BX-329 ④）。
     */
    public record KeyframeRun(AnimationTiming timing, double startMs, double pausedAt, Map<String, List<Stop>> stops, Keyframes source, boolean generic) {
        /** {@code stops}（写さない。呼び手は後で変えない）から作る。 */
        static KeyframeRun of(AnimationTiming timing, double startMs, double pausedAt, Map<String, List<Stop>> stops, Keyframes source) {
            return new KeyframeRun(timing, startMs, pausedAt, stops, source, stops.size() > (stops.containsKey(CssProperty.COLOR) ? 1 : 0));
        }

        /** {@code animation-play-state: paused} で止めているか。 */
        public boolean paused() {
            return pausedAt != Double.NEGATIVE_INFINITY;
        }

        /**
         * 時刻 {@code at} に始めたなら時刻 {@code now} に始めたものに替えたもの（止めた時刻も同じだけずらす。保留の開始。BX-329 ⑦）。前から走って
         * いたもの（{@code prior} と同じ名前・同じ開始時刻）は替えない。
         */
        KeyframeRun rebased(double at, double now, KeyframeRun prior) {
            if (startMs != at || at == now || prior != null && prior.startMs == startMs && prior.timing.name().equals(timing.name())) return this;
            return new KeyframeRun(timing, now, paused() ? pausedAt + (now - at) : pausedAt, stops, source, generic);
        }

        /** 時刻 {@code now} の経過（止めている間は止めた時刻の経過）。 */
        public double elapsed(double now) {
            return (paused() ? pausedAt : now) - startMs;
        }

        /** 時刻 {@code now} に値が時間とともに変わるか（止めている間は変わらない）。 */
        public boolean runningAt(double now) {
            return !paused() && timing.activeAt(now - startMs);
        }
    }

    /**
     * 1 つの節（か疑似要素）の補間。{@code target} は直近の再スタイルで算出した目標のスタイル（補間の値を重ねる前。次の遷移の「変化の前」の出所）。
     * {@code colorTransition} は文字色の遷移（文字色は描画の側のチャネルが動かすので値は出さず、{@code currentcolor} を解くための始点・終点・時間
     * だけ。BX-329 ④）、{@code colorSource} は {@code currentcolor} を使う値を動いている文字色で解いている要素なら、その色の持ち主の節。
     * {@code settledReported}・{@code colorSettledReported} は動き終えた・色が止まった後の 1 回の解き直しを求めたか、{@code connected} は
     * 記録したときに節が文書にあったか（文書から外れたら補間を捨てる）。
     */
    public record Element(ComputedStyle target, List<Transition> transitions, KeyframeRun animation, Transition colorTransition,
                          HtmlNode colorSource, boolean settledReported, boolean colorSettledReported, boolean connected) {

        /**
         * 時刻 {@code at} に始めた遷移・キーフレームを時刻 {@code now} に始めたものに替えた項（{@link StyleAnimator} の保留の開始。BX-329 ⑦）。
         * 保留の間の前の項 {@code prior}（無ければ null）から走っていたものは替えない。
         */
        Element rebased(double at, double now, Element prior) {
            if (at == now) return this;
            List<Transition> ts = transitions.isEmpty() ? transitions : transitions.stream().map(t -> t.rebased(at, now, prior)).toList();
            return new Element(target, ts, animation != null ? animation.rebased(at, now, prior != null ? prior.animation : null) : null,
                    colorTransition != null ? colorTransition.rebased(at, now, prior) : null, colorSource, settledReported, colorSettledReported,
                    connected);
        }

        /** 何も持たないか（遷移もキーフレームも文字色の記録も無い）。 */
        public boolean empty() {
            return transitions.isEmpty() && animation == null && colorTransition == null && colorSource == null;
        }

        /** 文字色の遷移・キーフレームを持つか。 */
        public boolean tracksColor() {
            return colorTransition != null || (animation != null && animation.stops.containsKey(CssProperty.COLOR));
        }

        /** プロパティ {@code property} の遷移（無ければ null）。 */
        public Transition transition(String property) {
            for (Transition t : transitions) if (t.property.equals(property)) return t;
            return null;
        }

        /** 時刻 {@code now} の文字色（キーフレームが遷移に勝つ）。動いていなければ null。 */
        Integer colorAt(double now) {
            KeyframeRun p = animation;
            if (p != null) {
                List<Stop> stops = p.stops.get(CssProperty.COLOR);
                float pct = stops == null ? Float.NaN : p.timing.progressPct(p.elapsed(now));
                if (!Float.isNaN(pct)) {
                    String v = valueAtPct(CssProperty.COLOR, stops, pct, p.timing.easing(), target);
                    if (v != null && ColorParser.isColor(v)) return ColorParser.parseColor(v);
                }
            }
            Transition t = colorTransition;
            if (t != null && !t.finishedAt(now)) {
                String v = t.valueAt(now);
                if (ColorParser.isColor(v)) return ColorParser.parseColor(v);
            }
            return null;
        }

        /** 時刻 {@code now} に文字色が時間とともに変わっているか（{@link #colorAt} が値を持っても、止めた・保っている間は偽）。 */
        boolean colorChanging(double now) {
            KeyframeRun p = animation;
            if (p != null && p.stops.containsKey(CssProperty.COLOR) && p.runningAt(now)) return true;
            return colorTransition != null && !colorTransition.finishedAt(now);
        }

        /**
         * 時刻 {@code now} に目標値へ重ねる値（プロパティ → 値の字句。何も出さなければ空）。キーフレームが値を出しているプロパティには遷移の値を
         * 重ねない（CSS Transitions 1 §3。描画の側の曲線と同じ順。BX-329 ②）。文字色は描画の側が動かすので出さない。
         */
        public Map<String, String> sample(double now) {
            if (transitions.isEmpty() && (animation == null || !animation.generic)) return Map.of();
            Map<String, String> out = new LinkedHashMap<>();
            KeyframeRun playing = animation;
            if (playing != null) {
                float pct = playing.timing.progressPct(playing.elapsed(now));
                if (!Float.isNaN(pct)) {
                    for (Map.Entry<String, List<Stop>> stops : playing.stops.entrySet()) {
                        if (stops.getKey().equals(CssProperty.COLOR)) continue; // 文字色は描画の側
                        String value = valueAtPct(stops.getKey(), stops.getValue(), pct, playing.timing.easing(), target);
                        if (value != null) out.put(stops.getKey(), value);
                    }
                }
            }
            for (Transition t : transitions) {
                if (t.finishedAt(now) || out.containsKey(t.property)) continue;
                out.put(t.property, t.valueAt(now));
            }
            return out;
        }
    }

    /** 動いている文字色（{@link #movingColor}）。{@code colorText} は {@code currentcolor} に代える字句、{@code source} は色の持ち主の節。 */
    public record MovingColor(int argb, String colorText, HtmlNode source) {}

    /** 表の 1 項（{@link #forEach}）を受ける。 */
    @FunctionalInterface
    public interface Visitor {
        void visit(HtmlNode node, int pseudo, Element motion);
    }

    /** 疑似要素の種類ごとの、節 → 補間（同一性で引く）。公開した後は変えない。 */
    private final Map<HtmlNode, Element>[] tables;
    /**
     * 書き手の下書きの曲線の表（鍵 {@link #keyOf} → 曲線。書き手が後で変える）。下書きの表で曲線を変えたときだけ持ち、公開した表と、曲線を
     * 変えていない下書きの表は null（詰めた列 {@link #channelKeys} を読む）。BX-365G で fastutil の表を {@link IntKeyedTable} へ替えた
     * （JDK の表は鍵を箱に詰め、hover で遷移を始めるフレームの確保が増えた）。
     */
    private final IntKeyedTable<Channel> draftChannels;
    /**
     * 描画の側のチャネルの曲線を鍵の昇順に詰めた列（決定 O・P。毎フレーム回る走査が反復子を作らず、並べ替えも要らない。1 つの鍵は
     * {@code Arrays#binarySearch} で引く）。公開した表は作るときに 1 度だけ詰め、後で変えない（曲線を変えていない下書きの表は公開した表の列を
     * そのまま共有する）。{@link #draftChannels} を持つ下書きの表は null（読むたびに詰める）。
     */
    private final int[] channelKeys;
    private final Channel[] channelValues;
    private final boolean tracksColor;
    /** 書き手の下書きを読む表か（中身が後の変更で変わる。{@link #draft}）。 */
    private final boolean draft;

    /**
     * 書き手の下書きを読む表（{@link StyleAnimator}。中身が後の変更で変わる）。{@code channels} が null なら曲線は {@code published} のまま。
     */
    static MotionTable draft(Map<HtmlNode, Element>[] tables, IntKeyedTable<Channel> channels, MotionTable published) {
        return channels != null ? new MotionTable(tables, channels, null, null, false, true)
                : new MotionTable(tables, null, published.channelKeys, published.channelValues, false, true);
    }

    /**
     * 公開する不変の表（{@link StyleAnimator#commit}）。{@code channels} が null なら曲線は {@code published} の詰めた列を共有し、そうでなければ
     * ここで 1 度だけ鍵の昇順に詰める（下書きの表は後で書き手が変えるので持たない）。
     */
    static MotionTable publish(Map<HtmlNode, Element>[] tables, IntKeyedTable<Channel> channels, MotionTable published, boolean tracksColor) {
        if (channels == null) return new MotionTable(tables, null, published.channelKeys, published.channelValues, tracksColor, false);
        int[] keys = channels.sortedKeys();
        return new MotionTable(tables, null, keys, valuesOf(channels, keys), tracksColor, false);
    }

    private MotionTable(Map<HtmlNode, Element>[] tables, IntKeyedTable<Channel> draftChannels, int[] channelKeys, Channel[] channelValues,
                        boolean tracksColor, boolean draft) {
        this.tables = tables;
        this.draftChannels = draftChannels;
        this.channelKeys = channelKeys;
        this.channelValues = channelValues;
        this.tracksColor = tracksColor;
        this.draft = draft;
    }

    private static Channel[] valuesOf(IntKeyedTable<Channel> channels, int[] keys) {
        if (keys.length == 0) return NO_CHANNELS;
        Channel[] out = new Channel[keys.length];
        for (int i = 0; i < keys.length; i++) out[i] = channels.get(keys[i]);
        return out;
    }

    /** 鍵の昇順の鍵の列（詰めた列。曲線を変えた下書きの表はこの呼び出しで詰める）。 */
    private int[] keys() {
        return draftChannels == null ? channelKeys : draftChannels.sortedKeys();
    }

    /** {@link #keys} の順の曲線の列。 */
    private Channel[] values(int[] keys) {
        return draftChannels == null ? channelValues : valuesOf(draftChannels, keys);
    }

    /**
     * 書き手の下書きを読む表か（{@link StyleAnimator#table}。同じ実体のまま中身が変わるので、実体を鍵に答えを覚えない）。公開した表
     * （{@link StyleAnimator#commit}）は偽。
     */
    public boolean draft() {
        return draft;
    }

    /** 空の表の組（疑似要素の種類ごと。どれも JDK の共有の空の表 {@code Map.of()}。書き手は書く前に {@link #writable} で作る）。 */
    @SuppressWarnings("unchecked")
    static Map<HtmlNode, Element>[] newTables() {
        return new Map[] {Map.of(), Map.of(), Map.of()};
    }

    /** 書き手が新しい表を作るための組（中身のある種類だけを写す。空の種類は書くときに {@link #writable} で作る）。 */
    static Map<HtmlNode, Element>[] copyTables(MotionTable from) {
        Map<HtmlNode, Element>[] out = newTables();
        for (int k = 0; k < out.length; k++) if (!from.tables[k].isEmpty()) out[k] = new IdentityHashMap<>(from.tables[k]);
        return out;
    }

    /** 組 {@code tables} の種類 {@code k} を書ける表にして返す（共有の空の表なら新しく作る）。 */
    static Map<HtmlNode, Element> writable(Map<HtmlNode, Element>[] tables, int k) {
        if (!(tables[k] instanceof IdentityHashMap)) tables[k] = new IdentityHashMap<>(4);
        return tables[k];
    }

    /** 書き手が新しい表を作るための、描画の側のチャネルの曲線の写し（無ければ空の表）。 */
    static IntKeyedTable<Channel> copyChannels(MotionTable from) {
        int[] keys = from.keys();
        Channel[] values = from.values(keys);
        IntKeyedTable<Channel> out = new IntKeyedTable<>(keys.length);
        for (int i = 0; i < keys.length; i++) out.put(keys[i], values[i]); // 詰めた列から写す（反復子を作らない）
        return out;
    }

    /** 疑似要素の種類ごとの表の組（書き手が下書きの表を組むときに読む。変えない）。 */
    Map<HtmlNode, Element>[] tables() {
        return tables;
    }

    /** 種類 {@code pseudo} の表（書き手が読む。変えない）。 */
    Map<HtmlNode, Element> table(int pseudo) {
        return tables[pseudo];
    }

    /**
     * 公開した表の、鍵の昇順で {@code i} 番目の曲線の鍵（{@code i < }{@link #channelCount}。書き手の {@link StyleAnimator#advance} が終わった・
     * 外れた曲線を捨てるときに回る。下書きの表では使わない）。
     */
    int channelKeyAt(int i) {
        return channelKeys[i];
    }

    /** {@link #channelKeyAt} の鍵の曲線。 */
    Channel channelAt(int i) {
        return channelValues[i];
    }

    /** 節 {@code node} の疑似要素 {@code pseudo}（{@link #ELEMENT}・{@link #BEFORE}・{@link #AFTER}）の補間（無ければ null）。 */
    public Element get(HtmlNode node, int pseudo) {
        return tables[pseudo].isEmpty() ? null : tables[pseudo].get(node);
    }

    /** 何も持たないか（再スタイルで動かすプロパティの補間も、描画の側のチャネルの曲線も無い）。 */
    public boolean isEmpty() {
        return size() == 0 && channelCount() == 0;
    }

    /** 再スタイルで動かすプロパティの補間を持つ節と疑似要素の数（描画の側のチャネルの曲線は {@link #channelCount}）。 */
    public int size() {
        return tables[0].size() + tables[1].size() + tables[2].size();
    }

    // ------------------------------------------------------------------ 描画の側のチャネル（BX-329 ⑦）

    /** 描画の側のチャネルの曲線の数（終わってもキーフレームの宣言が残る節を含む）。 */
    public int channelCount() {
        return draftChannels != null ? draftChannels.size() : channelKeys.length;
    }

    /** 鍵 {@code key} の描画の側のチャネルの曲線（無ければ null。公開した表は詰めた列を二分探索で引く）。 */
    public Channel channel(int key) {
        if (draftChannels != null) return draftChannels.isEmpty() ? null : draftChannels.get(key);
        int i = channelKeys.length == 0 ? -1 : Arrays.binarySearch(channelKeys, key);
        return i >= 0 ? channelValues[i] : null;
    }

    /** 時刻 {@code now} に動いている描画の側のチャネルの曲線があるか（遅延の間を含む。ホストが次のフレームを描くかを決める）。 */
    public boolean channelsActiveAt(double now) {
        if (channelCount() == 0) return false;
        for (Channel c : values(keys())) if (c.curve.activeAt(now)) return true;
        return false;
    }

    /**
     * 時刻 {@code now} に値を出す描画の側のチャネルの曲線（動いている〈遅延の間を含む〉か、終わった・止めた値に止まる）を、鍵の昇順で
     * {@code keys}・{@code curves}（長さは {@link #channelCount} 以上）の先頭へ書き、数を返す。文書から外れた・番号の替わった節は飛ばす
     * （論理のスレッドから呼ぶ。property tree の動いている値を作る）。
     */
    public int channelsAt(double now, int[] keys, MotionCurve[] curves) {
        if (channelCount() == 0) return 0;
        int[] all = keys();
        Channel[] values = values(all);
        int n = 0;
        for (int i = 0; i < all.length; i++) { // 鍵の昇順のまま書く
            Channel c = values[i];
            if ((c.curve.activeAt(now) || c.curve.holdsAfterEnd()) && c.attached(all[i])) {
                keys[n] = all[i];
                curves[n++] = c.curve;
            }
        }
        return n;
    }

    /** {@link #channelsAt} の答えが {@code now} の後に変わりうる最初の時刻（曲線のいちばん早い止まる時刻。無ければ {@code Double#POSITIVE_INFINITY}）。 */
    public double channelsChangeAfter(double now) {
        double next = Double.POSITIVE_INFINITY;
        if (channelCount() == 0) return next;
        for (Channel c : values(keys())) {
            double u = c.curve.until();
            if (u > now && u < next) next = u;
        }
        return next;
    }

    /**
     * 時刻 {@code now} の走っている補間の重ねの文脈（BX-306。{@code transform}・{@code opacity} を動かす補間が current か in effect の節。
     * {@link MotionCurve#stacksAt}）の鍵を昇順で {@code keys}、その（疑似要素なら持ち主の）節を {@code nodes}（長さは {@link #channelCount}
     * 以上）の先頭へ書き、数を返す（論理のスレッドから呼ぶ）。
     */
    public int stackingAt(double now, int[] keys, HtmlNode[] nodes) {
        if (channelCount() == 0) return 0;
        int[] all = keys();
        Channel[] values = values(all);
        int n = 0;
        for (int i = 0; i < all.length; i++) { // 鍵の昇順のまま書く
            Channel c = values[i];
            if (c.curve.stacksAt(now, c.keyframesStack) && c.attached(all[i])) {
                keys[n] = all[i];
                nodes[n++] = c.node;
            }
        }
        return n;
    }

    /** {@link #stackingAt} の答えが {@code now} の後に変わりうる最初の時刻（無ければ {@code Double#POSITIVE_INFINITY}）。 */
    public double stackingChangeAfter(double now) {
        double next = Double.POSITIVE_INFINITY;
        if (channelCount() == 0) return next;
        for (Channel c : values(keys())) next = Math.min(next, c.curve.stackingChangeAfter(now));
        return next;
    }

    // ------------------------------------------------------------------ 再スタイルで動かすプロパティ

    /** 文字色の遷移・キーフレームを持つ要素があるか。 */
    public boolean tracksColor() {
        return tracksColor;
    }

    /** 全ての項を種類の順に渡す。 */
    public void forEach(Visitor visitor) {
        for (int k = 0; k < tables.length; k++) for (Map.Entry<HtmlNode, Element> e : tables[k].entrySet()) visitor.visit(e.getKey(), k, e.getValue());
    }

    /**
     * 時刻とともに値が変わるもの（遷移が残っている・論理の側が動かすキーフレームが走っている・{@code currentcolor} を解いている文字色が
     * 変わっている）があるか（次のフレームを要求し続けるか）。
     */
    public boolean runningAt(double now) {
        for (Map<HtmlNode, Element> entries : tables) {
            if (entries.isEmpty()) continue; // 空の表は反復しない（共有の空の表の値の反復は包みを作る。静止フレームの確保 0）
            if (runningAt(entries, now)) return true;
        }
        return false;
    }

    private boolean runningAt(Map<HtmlNode, Element> entries, double now) {
        for (Element e : entries.values()) {
            if (!e.transitions.isEmpty()) return true;
            KeyframeRun playing = e.animation;
            if (playing != null && playing.generic && playing.runningAt(now)) return true;
            if (e.colorSource != null) {
                Element source = get(e.colorSource, ELEMENT);
                if (source != null && source.colorChanging(now)) return true;
            }
        }
        return false;
    }

    /** 節 {@code node} の疑似要素 {@code pseudo} に時刻 {@code now} で重ねる値（{@link Element#sample}。何も動いていなければ空）。 */
    public Map<String, String> sample(HtmlNode node, int pseudo, double now) {
        Element e = get(node, pseudo);
        return e == null ? Map.of() : e.sample(now);
    }

    /**
     * 要素 {@code node} の子が変化の後のスタイル（after-change style）を継ぐ親のスタイル: {@code node} が継ぐプロパティを遷移で動かしていれば、
     * 遷移の値を重ねない {@code node} の目標のスタイル。そうでなければ null（キーフレームの値は after-change style に含むので、キーフレームが
     * 動かしている間も null。CSS Transitions 1 §3。BX-329 ④）。
     */
    public Style afterChangeParent(HtmlNode node) {
        if (node == null) return null;
        Element e = get(node, ELEMENT);
        if (e == null || e.target == null || e.animation != null) return null;
        for (Transition t : e.transitions) {
            if (PropertyRegistry.isInherited(t.property)) return e.target.typed();
        }
        return null;
    }

    /**
     * 要素 {@code node}（算出値の文字色 {@code color}。補間を重ねない目標の色）の、時刻 {@code now} に動いている文字色（BX-329 ④）: 自分の文字色の
     * 遷移・キーフレームか、色を継いだ最も近い祖先のもの（目標の色が {@code color} と同じ祖先。描画の側の文字が継ぐ規則と同じ「同じ色なら継ぐ」）。
     * 動いていなければ null。
     */
    public MovingColor movingColor(HtmlNode node, int color, double now) {
        Map<HtmlNode, Element> entries = tables[ELEMENT];
        if (entries.isEmpty()) return null;
        for (HtmlNode n = node; n != null; n = n.parent()) {
            Element e = entries.get(n);
            if (e == null || e.target == null) continue;
            if (e.target.typed().inheritedPaint.color != color) return null; // 色を継いでいない
            if (!e.tracksColor()) continue;
            Integer at = e.colorAt(now);
            return at == null ? null : new MovingColor(at, ColorParser.format(at), n);
        }
        return null;
    }

    /**
     * 割合 {@code pct} のキーフレームの値。0% / 100% の段が無ければ要素自身の（補間を重ねる前の）値がその端。キーフレームと要素の値の
     * {@code currentcolor} は要素の色で補間する（BX-328）。省いた影の色は要素の色（BX-329 ③）。
     */
    static String valueAtPct(String property, List<Stop> stops, float pct, EasingFunction easing, ComputedStyle target) {
        // 段の時刻ちょうどは、その段から始まる区間。100% は最後の区間の終わり（描画の側の曲線と同じ）
        Stop previous = null;
        Stop next = null;
        for (int i = 0, n = stops.size(); i < n && next == null; i++) {
            Stop stop = stops.get(i);
            if (stop.pct <= pct && stop.pct < 100f) previous = stop;
            else next = stop;
        }
        String base = target != null ? valueOf(target, property) : PropertyRegistry.initialValue(property);
        if (target != null && (previous == null || next == null)) base = withCurrentColor(base, target); // 段の値は要素の色で解いてある
        String from = previous != null ? previous.text : base;
        String to = next != null ? next.text : base;
        if (from == null || to == null) return null;
        MotionValue a = previous != null ? previous.value : MotionValue.of(property, from);
        MotionValue b = next != null ? next.value : MotionValue.of(property, to);
        if (target != null && CompoundInterpolator.carriesColor(property) && !MotionValue.interpolable(property, a, b)) {
            String color = StyleProperties.currentColorText(target.typed());
            from = CompoundInterpolator.withColor(property, from, color);
            to = CompoundInterpolator.withColor(property, to, color);
            a = MotionValue.of(property, from);
            b = MotionValue.of(property, to);
        }
        float fromPct = previous != null ? previous.pct : 0f;
        float toPct = next != null ? next.pct : 100f;
        double eased = MotionCurve.eased(fromPct, toPct, pct, previous != null ? previous.easing : null, easing);
        String mixed = MotionValue.mix(property, a, b, eased);
        return mixed != null ? mixed : (eased < 0.5 ? from : to);
    }

    /** 算出スタイルの値。宣言が無ければ初期値。 */
    static String valueOf(ComputedStyle style, String property) {
        String value = style.get(property);
        return value != null ? value : PropertyRegistry.initialValue(property);
    }

    /** 値 {@code value} の素の {@code currentcolor} を要素 {@code style} の色で解いた字句（補間の端。{@code color} 自身は除く）。 */
    static String withCurrentColor(String value, ComputedStyle style) {
        if (value == null || !UnitText.containsIgnoreCase(value, "currentcolor")) return value;
        return UnitText.replaceCurrentColor(value, StyleProperties.currentColorText(style.typed()));
    }
}
