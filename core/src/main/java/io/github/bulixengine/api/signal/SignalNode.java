package io.github.bulixengine.api.signal;

import java.util.Arrays;

/**
 * 依存の表の節（書ける値・導いた値）。値の版と、自分を読む者（導いた値・効果）の一覧を持つ。一覧は配列で、知らせる間に増減しても
 * 写しを回すので壊れない。
 */
abstract class SignalNode<T> {

    private static final Dependent[] NONE = new Dependent[0];

    T value;
    /** 値が変わるたびに 1 進む（読む側は見た版と比べて計算し直すか決める）。 */
    int version;
    private Dependent[] subscribers = NONE;
    private int subscriberCount;

    /** 元に追いつく（導いた値だけが計算し直す）。 */
    abstract void refresh();

    /** 最初の購読者が付いた（導いた値は元を購読し始める）。 */
    void firstSubscriber() {}

    /** 最後の購読者が外れた（導いた値は元の購読を外す）。 */
    void lastSubscriberGone() {}

    final int currentVersion() {
        refresh();
        return version;
    }

    final void subscribe(Dependent d) {
        if (subscriberCount == subscribers.length) subscribers = Arrays.copyOf(subscribers, Math.max(2, subscriberCount * 2));
        subscribers[subscriberCount++] = d;
        if (subscriberCount == 1) firstSubscriber();
    }

    final void unsubscribe(Dependent d) {
        for (int i = 0; i < subscriberCount; i++) {
            if (subscribers[i] != d) continue;
            System.arraycopy(subscribers, i + 1, subscribers, i, subscriberCount - i - 1);
            subscribers[--subscriberCount] = null;
            if (subscriberCount == 0) {
                subscribers = NONE;
                lastSubscriberGone();
            }
            return;
        }
    }

    /** 自分を読む者へ「元が変わった」と伝える（導いた値は先へ伝え、効果は流れの終わりに動くよう並ぶ）。 */
    final void markSubscribers(Propagation p) {
        if (subscriberCount == 0) return;
        Dependent[] snapshot = Arrays.copyOf(subscribers, subscriberCount);
        for (Dependent d : snapshot) d.mark(p);
    }

    /** 購読者の数（試験が購読の積もりを数える）。 */
    final int subscriberCount() {
        return subscriberCount;
    }

    /** 元の版を読んで {@code seen} と比べ、違えば書き直して true（導いた値・効果が計算し直すか決める）。 */
    static boolean catchUp(SignalNode<?>[] sources, int[] seen) {
        boolean changed = false;
        for (int i = 0; i < sources.length; i++) {
            int v = sources[i].currentVersion();
            if (v != seen[i]) {
                seen[i] = v;
                changed = true;
            }
        }
        return changed;
    }

    static SignalNode<?>[] nodes(Signal<?>[] deps) {
        SignalNode<?>[] out = new SignalNode<?>[deps.length];
        for (int i = 0; i < deps.length; i++) out[i] = node(deps[i]);
        return out;
    }

    /** 公開の値の節（{@link Signal} は sealed で、書ける値は節を持ち、導いた値は節そのもの）。 */
    static SignalNode<?> node(Signal<?> s) {
        return switch (java.util.Objects.requireNonNull(s, "signal")) {
            case WritableSignal<?> w -> w.node;
            case Computed<?> c -> c;
        };
    }

    /** 元の変化を受け取る者（導いた値・効果）。 */
    interface Dependent {
        void mark(Propagation p);
    }
}
