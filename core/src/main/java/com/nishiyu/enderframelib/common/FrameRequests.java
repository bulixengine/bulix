package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.common.EngineView.InvalidationLevel;
import com.nishiyu.enderframelib.core.dom.node.ChangeKind;
import com.nishiyu.enderframelib.core.dom.node.ChangeLedger;

/**
 * 1 つのビューの次のフレームの予約（M4-4a で {@code UiView} から分けた部品）: 無効化の段階・位置の決め直し・まだ反映していないリサイズと、
 * 連続したリサイズの間引き・静止フレームの判定。予約は描画キューへ知らせ（{@link ViewHost#invalidated}）、{@link EngineView#flushInvalidation} が
 * 1 回に消化する。予約はどのスレッドからでも来うるので段階は {@code volatile} と同期で持つ。
 */
final class FrameRequests {
    /**
     * 連続したリサイズ中は、直前のレイアウトにかかった時間のこの倍数だけ次のレイアウトを待つ。
     * 1 フレームの大半をレイアウトに取られないよう、待つ間は古いレイアウトのまま描く（大きさが落ち着けば必ず追いつく）。
     */
    private static final long RESIZE_THROTTLE_FACTOR = 2;

    private final ViewHost host;
    private final ChangeLedger ledger;
    private volatile InvalidationLevel level = InvalidationLevel.NONE;
    /** 位置の決め直しが要求されている（同じフレームの再スタイルがレイアウト不要でも、スクロールは反映する）。 */
    private volatile boolean repositionPending;
    /** スクロール以外の理由（レイアウトの問い合わせ・JS のスクロール指定など）でも位置の更新が要求された。 */
    private volatile boolean nonScrollRepositionPending;
    /** まだ反映していないビューポートの大きさ。無ければ -1。 */
    private volatile int pendingW = -1, pendingH = -1;

    FrameRequests(ViewHost host, ChangeLedger ledger) {
        this.host = host;
        this.ledger = ledger;
    }

    InvalidationLevel level() { return level; }

    synchronized void mark(InvalidationLevel l) {
        if (l != null && l.ordinal() > level.ordinal()) level = l;
    }

    synchronized InvalidationLevel consume() {
        InvalidationLevel current = level;
        level = InvalidationLevel.NONE;
        return current;
    }

    /** 段階を上げて描画キューへ知らせる。 */
    void request(InvalidationLevel l) {
        mark(l);
        host.invalidated();
    }

    /** スクロール量だけが変わった（{@code other} ならスクロール以外の理由でも位置が変わる: シーンは作り直す）。 */
    void reposition(boolean other) {
        if (other) nonScrollRepositionPending = true;
        ledger.append(null, ChangeKind.SCROLL);
        repositionPending = true;
        request(InvalidationLevel.REPOSITION);
    }

    /**
     * リサイズを予約する（今の大きさ {@code rootW}×{@code rootH} と同じで予約も無ければ何もしない）。台帳には積まない: 大きさの変化は解き方の
     * 差し替え（{@code V3Frame} の {@code restyleWith}）が視口に依る要素だけを解き直す（M8-14。以前は節の無い変更を台帳へ積み、箱の木が全ての
     * 要素を解き直した）。予約が残る間は {@link #resizePending} がホストを起こす。
     */
    void resize(int width, int height, int rootW, int rootH) {
        if (width <= 0 || height <= 0 || (width == rootW && height == rootH && pendingW < 0)) return;
        pendingW = width;
        pendingH = height;
        host.invalidated();
    }

    /** まだ反映していないリサイズがあるか（間引いている間も、反映するまでフレームが要る）。 */
    boolean resizePending() { return pendingW >= 0; }

    int pendingW() { return pendingW; }

    int pendingH() { return pendingH; }

    /** 予約した大きさ {@code w}×{@code h} を反映した。 */
    void resized(int w, int h) {
        if (pendingW == w && pendingH == h) pendingW = pendingH = -1;
    }

    /**
     * 予約されたリサイズを今のフレームで反映するか。連続したリサイズ中は、直前のレイアウトにかかった時間 {@code lastCostNanos} の
     * {@link #RESIZE_THROTTLE_FACTOR} 倍が過ぎるまで待つ（React のスケジューラが重い更新を後回しにするのと同じ考え方）。待つときは次のフレームで
     * また見るよう描画キューに残す。
     */
    boolean resizeDue(int rootW, int rootH, boolean hasScene, long sinceLastLayoutNanos, long lastCostNanos) {
        if (pendingW < 0) return false;
        if (pendingW == rootW && pendingH == rootH) {
            pendingW = pendingH = -1;
            return false;
        }
        if (hasScene && sinceLastLayoutNanos < lastCostNanos * RESIZE_THROTTLE_FACTOR) {
            host.invalidated();
            return false;
        }
        return true;
    }

    /**
     * 静止フレームか。リサイズ・無効化・凍結した台帳の変化・位置の決め直しのどれも無く、シーンもある（初回の構築ではない）。
     * このとき以降の処理はすべて何もしないので、省いても結果は変わらない。DOM の変化は台帳だけから読む（節の汚れの印は無い。M3f-1）。
     */
    boolean idle(boolean resize, InvalidationLevel l, boolean hasScene) { // 台帳は凍結した後で読む
        return !(resize || l != InvalidationLevel.NONE || !hasScene || repositionPending || nonScrollRepositionPending
                || ledger.frozenOverflow() || ledger.frozenSize() > 0);
    }

    /** スクロール量だけの要求か（他の理由の位置の更新が無く、凍結した台帳がスクロール量の変化だけ）。予約した位置の決め直しは消化する。 */
    boolean takeScrollOnly(InvalidationLevel l) {
        boolean scrollOnly = !nonScrollRepositionPending && l == InvalidationLevel.REPOSITION && onlyScroll();
        repositionPending = nonScrollRepositionPending = false;
        return scrollOnly;
    }

    /** 凍結した台帳がスクロール量の変化だけか（中身の節を動かして済ませられる候補）。 */
    private boolean onlyScroll() {
        if (ledger.frozenOverflow()) return false;
        for (int i = 0, n = ledger.frozenSize(); i < n; i++) {
            if (!ledger.frozenIs(i, ChangeKind.SCROLL)) return false;
        }
        return true;
    }

    /** 文書を捨てた: 予約を全て捨てる。 */
    void clear() {
        level = InvalidationLevel.NONE;
        repositionPending = false;
        pendingW = pendingH = -1;
    }
}
