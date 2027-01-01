package io.github.bulixengine.core.l2_document.dom.resource_loading;

import io.github.bulixengine.api.html.MediaError;
import io.github.bulixengine.core.l1_base.media.MediaOutcome;
import io.github.bulixengine.core.l1_base.media.MediaPlayback;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.node_tree.DocumentLink;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeSlot;
import org.jetbrains.annotations.Nullable;

/**
 * {@code Element} の再生の操作（HTMLMediaElement の {@code play}・{@code pause}・{@code currentTime}・{@code playbackRate} ほか。
 * 計画書 §3.8 BX-216 ⑤）。状態は要素が今の {@code src} ごとに持つ {@link MediaPlayback}（BX-367B。以前はビューの表に {@code src} を鍵に置き、
 * 同じ URL の要素が操作を分け合った）で、箱を作るときにその参照が描画へ渡り、ホストが描く拍に再生へ写す。{@code src} が替われば新しい
 * 状態（止めていない・頭・等速）から始め、古い {@code src} の再生はホストが閉じる。{@code video}・{@code audio} でない要素・{@code src} の
 * 無い要素では何もしない。
 */
public final class MediaElementOps {
    /** 今の {@code src} の再生の操作と様子（BX-367B）。 */
    private static final NodeSlot<MediaPlayback> PLAYBACK = NodeSlot.lasting();
    /** その再生が開くのを待っている・知らせ終えた印（BX-397。{@link #shown}）。 */
    private static final NodeSlot<Opening> OPENING = NodeSlot.lasting();

    private MediaElementOps() {}

    /** 要素の今の {@code src} の再生の状態。{@code create} が false なら、まだ無ければ（{@code src} が替わった後を含む）null。 */
    static MediaPlayback playback(HtmlNode el, boolean create) {
        if (!el.definition().mediaPlayer()) return null;
        String src = el.getAttribute("src");
        if (src == null || src.isEmpty()) return null;
        MediaPlayback p = PLAYBACK.get(el);
        if (p != null && p.src().equals(src)) return p;
        if (!create) return null;
        MediaPlayback made = new MediaPlayback(src, el);
        PLAYBACK.set(el, made);
        return made;
    }

    /** 箱を作る要素の再生の状態（無ければ null）。開く名前は、初めて箱を作るときに文書のビューへ聞く（BX-404）。まだ成否の分からない再生は、結果を待つ列に載せる（開くのは描かれた再生だけ。BX-397）。 */
    public static MediaPlayback shown(HtmlNode el) {
        if (!el.definition().mediaPlayer()) return null;
        MediaPlayback p = playback(el, true);
        if (p == null && "".equals(el.getAttribute("src"))) { // 空の指定は、開けないとすぐに決まる（HTML §4.8.11.5）。再生は無い
            MediaPlayback none = PLAYBACK.get(el);
            if (none == null || !none.src().isEmpty()) PLAYBACK.set(el, none = new MediaPlayback("", el));
            none.finish(new MediaOutcome(MediaError.MEDIA_ERR_SRC_NOT_SUPPORTED, "src が空"));
            await(el, none);
        } else if (p != null) {
            DocumentContext doc = p.named() ? null : DocumentContext.connected(el);
            if (doc != null) p.name(doc.owner().mediaName(p.src()));
            await(el, p);
        }
        return p;
    }

    private static void await(HtmlNode el, MediaPlayback p) {
        Opening now = OPENING.get(el);
        if (now != null && now.playback == p) return; // もう待っているか、知らせ終えた
        DocumentContext doc = DocumentContext.connected(el);
        if (doc == null) return;
        Opening next = new Opening(el, p);
        OPENING.set(el, next);
        ResourceLoads.of(doc).await(next);
    }

    /** 開くのを待っている（知らせ終えたら {@link #told}）再生。木から外した要素の再生はホストが閉じるので待たない（戻せば、箱を作るときにまた待つ）。 */
    static final class Opening extends ResourceLoads.Load {
        final MediaPlayback playback;
        private boolean told;

        private Opening(HtmlNode el, MediaPlayback playback) {
            super(el);
            this.playback = playback;
        }

        @Override boolean current() { return PLAYBACK.get(target) == playback && DocumentLink.connected(target) != null; }

        @Override boolean ready() { return playback.outcome() != null; }

        @Override
        String settle() {
            told = true;
            return playback.failed() ? "error" : "loadeddata";
        }

        @Override
        void release() {
            if (OPENING.get(target) == this) OPENING.remove(target);
        }
    }

    /** {@code src} を書いた（{@code set}）か消した。失敗した再生は、同じ値を書いても開き直す。消しただけでは、失敗の理由が残る（Chrome と同じ）。 */
    public static void sourceWritten(HtmlNode el, boolean set) {
        if (!set || !el.definition().mediaPlayer()) return;
        MediaPlayback p = PLAYBACK.get(el);
        if (p != null && p.failed()) PLAYBACK.remove(el);
    }

    /** 今の {@code src} が再生できなかった理由（知らせた後だけ。無ければ null）。 */
    @Nullable
    public static MediaError error(HtmlNode el) {
        Opening o = OPENING.get(el);
        MediaPlayback p = o != null && o.told ? o.playback : null;
        String src = el.getAttribute("src");
        if (p == null || p != PLAYBACK.get(el) || !p.failed() || src != null && !p.src().equals(src)) return null;
        return new Failure(p.outcome().code(), p.outcome().message());
    }

    private record Failure(int code, String message) implements MediaError {
        @Override public int getCode() { return code; }

        @Override public String getMessage() { return message; }
    }

    public static void play(HtmlNode el) {
        MediaPlayback e = playback(el, true);
        if (e == null) return;
        if (e.ended()) e.seek(0); // 終わった再生は頭から
        e.setPaused(false);
    }

    public static void pause(HtmlNode el) {
        MediaPlayback e = playback(el, true);
        if (e != null) e.setPaused(true);
    }

    public static boolean isPaused(HtmlNode el) {
        if (!el.definition().mediaPlayer()) return true;
        MediaPlayback e = playback(el, false);
        return e != null && e.paused();
    }

    public static double currentTime(HtmlNode el) {
        MediaPlayback e = playback(el, false);
        return e == null ? 0 : e.positionMicros() / 1e6;
    }

    public static void seek(HtmlNode el, double seconds) {
        MediaPlayback e = playback(el, true);
        if (e == null || Double.isNaN(seconds)) return;
        e.seek(Double.isInfinite(seconds) ? (seconds > 0 ? Long.MAX_VALUE / 2 : 0) : Math.round(Math.max(0, seconds) * 1e6));
    }

    public static double duration(HtmlNode el) {
        MediaPlayback e = playback(el, false);
        return e == null || e.durationMicros() < 0 ? Double.NaN : e.durationMicros() / 1e6;
    }

    public static double playbackRate(HtmlNode el) {
        MediaPlayback e = playback(el, false);
        return e == null ? 1 : e.speed();
    }

    public static void changeRate(HtmlNode el, double rate) {
        if (!(rate > 0) || Double.isInfinite(rate)) return;
        MediaPlayback e = playback(el, true);
        if (e != null) e.setSpeed(rate);
    }

    public static boolean isEnded(HtmlNode el) {
        MediaPlayback e = playback(el, false);
        return e != null && e.ended();
    }
}
