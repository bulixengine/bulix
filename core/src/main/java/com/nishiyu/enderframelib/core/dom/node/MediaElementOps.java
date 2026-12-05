package com.nishiyu.enderframelib.core.dom.node;

import com.nishiyu.enderframelib.core.media.MediaControls;

/**
 * {@code Element} の再生の操作（HTMLMediaElement の {@code play}・{@code pause}・{@code currentTime}・{@code playbackRate} ほか。
 * 計画書 §3.8 M6i ⑤）。状態はビューの {@link MediaControls}（{@link DocumentState#media}）に {@code src} を鍵に置き、ホストが描く拍に
 * 再生へ写す。{@code video}・{@code audio} でない要素・{@code src} の無い要素・ビューに付いていない文書では何もしない。
 */
final class MediaElementOps {
    private MediaElementOps() {}

    /** 要素の操作の欄。{@code create} が false なら、まだ無ければ null。 */
    private static MediaControls.Entry entry(HtmlElement el, boolean create) {
        if (!ElementTraits.isMediaPlayer(el.tag)) return null;
        String src = el.getAttribute("src");
        if (src == null || src.isEmpty()) return null;
        DocumentState state = el.getOwnerDocument() instanceof HtmlDocument doc ? doc.interactionState() : null;
        MediaControls media = state == null ? null : state.media();
        if (media == null) return null;
        return create ? media.entry(src) : media.find(src);
    }

    static void play(HtmlElement el) {
        MediaControls.Entry e = entry(el, true);
        if (e == null) return;
        if (e.ended()) e.seek(0); // 終わった再生は頭から
        e.setPaused(false);
    }

    static void pause(HtmlElement el) {
        MediaControls.Entry e = entry(el, true);
        if (e != null) e.setPaused(true);
    }

    static boolean isPaused(HtmlElement el) {
        if (!ElementTraits.isMediaPlayer(el.tag)) return true;
        MediaControls.Entry e = entry(el, false);
        return e != null && e.paused();
    }

    static double currentTime(HtmlElement el) {
        MediaControls.Entry e = entry(el, false);
        return e == null ? 0 : e.positionMicros() / 1e6;
    }

    static void setCurrentTime(HtmlElement el, double seconds) {
        MediaControls.Entry e = entry(el, true);
        if (e == null || Double.isNaN(seconds)) return;
        e.seek(Double.isInfinite(seconds) ? (seconds > 0 ? Long.MAX_VALUE / 2 : 0) : Math.round(Math.max(0, seconds) * 1e6));
    }

    static double duration(HtmlElement el) {
        MediaControls.Entry e = entry(el, false);
        return e == null || e.durationMicros() < 0 ? Double.NaN : e.durationMicros() / 1e6;
    }

    static double playbackRate(HtmlElement el) {
        MediaControls.Entry e = entry(el, false);
        return e == null ? 1 : e.speed();
    }

    static void setPlaybackRate(HtmlElement el, double rate) {
        if (!(rate > 0) || Double.isInfinite(rate)) return;
        MediaControls.Entry e = entry(el, true);
        if (e != null) e.setSpeed(rate);
    }

    static boolean isEnded(HtmlElement el) {
        MediaControls.Entry e = entry(el, false);
        return e != null && e.ended();
    }
}
