package io.github.bulixengine.core.l2_document.dom.event_dispatch;

/**
 * 配送（{@link EventDispatcher}）が、イベントの始まった文書から読むもの: 時刻と、受け手を呼ぶ間のマイクロタスクの列。文書が実装する。
 */
public interface EventHost {
    /** イベントの {@code timeStamp} に入れる時刻（ミリ秒）。 */
    double nowMs();

    /** 受け手を呼ぶ間、入れ子を数える列（受け手があるときだけ聞く。初めて聞かれたときに作ってよい）。 */
    Microtasks microtasks();
}
