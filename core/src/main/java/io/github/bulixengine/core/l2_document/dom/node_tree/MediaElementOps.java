package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l1_base.media.MediaOutcome;
import io.github.bulixengine.core.l1_base.media.MediaPlayback;
import io.github.bulixengine.web.MediaError;
import org.jetbrains.annotations.Nullable;

/**
 * {@code Element} の再生の操作（HTMLMediaElement の {@code play}・{@code pause}・{@code currentTime}・{@code playbackRate} ほか。
 * 計画書 §3.8 BX-216 ⑤）。状態は要素が今の {@code src} ごとに持つ {@link MediaPlayback}（BX-367B。以前はビューの表に {@code src} を鍵に置き、
 * 同じ URL の要素が操作を分け合った）で、箱を作るときにその参照が描画へ渡り、ホストが描く拍に再生へ写す。{@code src} が替われば新しい
 * 状態（止めていない・頭・等速）から始め、古い {@code src} の再生はホストが閉じる。{@code video}・{@code audio} でない要素・{@code src} の
 * 無い要素では何もしない。
 */
final class MediaElementOps {
    private MediaElementOps() {}

    /** 要素の今の {@code src} の再生の状態。{@code create} が false なら、まだ無ければ（{@code src} が替わった後を含む）null。 */
    static MediaPlayback playback(HtmlElement el, boolean create) {
        if (!el.definition().mediaPlayer()) return null;
        String src = el.getAttribute("src");
        if (src == null || src.isEmpty()) return null;
        NodeRare r = create ? el.rare() : el.rare;
        if (r == null) return null;
        MediaPlayback p = r.media;
        if (p != null && p.src().equals(src)) return p;
        if (!create) return null;
        return r.media = new MediaPlayback(src, el);
    }

    /** 箱を作る要素の再生の状態（無ければ null）。開く名前は、初めて箱を作るときに文書のビューへ聞く（BX-404）。まだ成否の分からない再生は、結果を待つ列に載せる（開くのは描かれた再生だけ。BX-397）。 */
    static MediaPlayback shown(HtmlElement el) {
        if (!el.definition().mediaPlayer()) return null;
        MediaPlayback p = playback(el, true);
        if (p == null && "".equals(el.getAttribute("src"))) { // 空の指定は、開けないとすぐに決まる（HTML §4.8.11.5）。再生は無い
            MediaPlayback none = el.rare().media;
            if (none == null || !none.src().isEmpty()) el.rare().media = none = new MediaPlayback("", el);
            none.finish(new MediaOutcome(MediaError.MEDIA_ERR_SRC_NOT_SUPPORTED, "src が空"));
            await(el, none);
        } else if (p != null) {
            HtmlDocument doc = p.named() ? null : DocumentLink.connected(el);
            if (doc != null) p.name(doc.owner().mediaName(p.src()));
            await(el, p);
        }
        return p;
    }

    private static void await(HtmlElement el, MediaPlayback p) {
        NodeRare r = el.rare();
        if (r.opening != null && r.opening.playback == p) return; // もう待っているか、知らせ終えた
        HtmlDocument doc = DocumentLink.connected(el);
        if (doc != null) doc.loads().await(r.opening = new Opening(el, p));
    }

    /** 開くのを待っている（知らせ終えたら {@link #told}）再生。木から外した要素の再生はホストが閉じるので待たない（戻せば、箱を作るときにまた待つ）。 */
    static final class Opening extends ResourceLoads.Load {
        final MediaPlayback playback;
        private boolean told;

        private Opening(HtmlElement el, MediaPlayback playback) {
            super(el);
            this.playback = playback;
        }

        @Override boolean current() { return target.rare.media == playback && DocumentLink.connected(target) != null; }

        @Override boolean ready() { return playback.outcome() != null; }

        @Override
        String settle() {
            told = true;
            return playback.failed() ? "error" : "loadeddata";
        }

        @Override
        void release() {
            if (target.rare.opening == this) target.rare.opening = null;
        }
    }

    /** {@code src} を書いた（{@code set}）か消した。失敗した再生は、同じ値を書いても開き直す。消しただけでは、失敗の理由が残る（Chrome と同じ）。 */
    static void sourceWritten(HtmlElement el, boolean set) {
        if (!set || !el.definition().mediaPlayer()) return;
        NodeRare r = el.rare;
        if (r != null && r.media != null && r.media.failed()) r.media = null;
    }

    /** 今の {@code src} が再生できなかった理由（知らせた後だけ。無ければ null）。 */
    @Nullable
    static MediaError error(HtmlElement el) {
        Opening o = el.rare != null ? el.rare.opening : null;
        MediaPlayback p = o != null && o.told ? o.playback : null;
        String src = el.getAttribute("src");
        if (p == null || p != el.rare.media || !p.failed() || src != null && !p.src().equals(src)) return null;
        return new Failure(p.outcome().code(), p.outcome().message());
    }

    private record Failure(int code, String message) implements MediaError {
        @Override public int getCode() { return code; }

        @Override public String getMessage() { return message; }
    }

    static void play(HtmlElement el) {
        MediaPlayback e = playback(el, true);
        if (e == null) return;
        if (e.ended()) e.seek(0); // 終わった再生は頭から
        e.setPaused(false);
    }

    static void pause(HtmlElement el) {
        MediaPlayback e = playback(el, true);
        if (e != null) e.setPaused(true);
    }

    static boolean isPaused(HtmlElement el) {
        if (!el.definition().mediaPlayer()) return true;
        MediaPlayback e = playback(el, false);
        return e != null && e.paused();
    }

    static double currentTime(HtmlElement el) {
        MediaPlayback e = playback(el, false);
        return e == null ? 0 : e.positionMicros() / 1e6;
    }

    static void setCurrentTime(HtmlElement el, double seconds) {
        MediaPlayback e = playback(el, true);
        if (e == null || Double.isNaN(seconds)) return;
        e.seek(Double.isInfinite(seconds) ? (seconds > 0 ? Long.MAX_VALUE / 2 : 0) : Math.round(Math.max(0, seconds) * 1e6));
    }

    static double duration(HtmlElement el) {
        MediaPlayback e = playback(el, false);
        return e == null || e.durationMicros() < 0 ? Double.NaN : e.durationMicros() / 1e6;
    }

    static double playbackRate(HtmlElement el) {
        MediaPlayback e = playback(el, false);
        return e == null ? 1 : e.speed();
    }

    static void setPlaybackRate(HtmlElement el, double rate) {
        if (!(rate > 0) || Double.isInfinite(rate)) return;
        MediaPlayback e = playback(el, true);
        if (e != null) e.setSpeed(rate);
    }

    static boolean isEnded(HtmlElement el) {
        MediaPlayback e = playback(el, false);
        return e != null && e.ended();
    }
}
