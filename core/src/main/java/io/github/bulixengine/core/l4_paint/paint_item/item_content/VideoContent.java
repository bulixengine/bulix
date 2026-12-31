package io.github.bulixengine.core.l4_paint.paint_item.item_content;

import io.github.bulixengine.core.l1_base.media.MediaPlayback;

/**
 * 動画として再生する項目（{@code <video>}・{@code <audio>}・遠くの GIF）の再生の指定（BX-323B ②）。GIF は音の無い繰り返しの動画として扱う。
 *
 * @param loop     最後まで進んだら頭から繰り返すか（{@code loop} 属性。GIF は常に）
 * @param muted    音を出さないか（{@code muted} 属性。GIF は常に）
 * @param playback 要素の今の {@code src} の再生の状態（箱の写し {@code DomValues#media} の参照。ホストの再生の鍵で、同じ URL の要素どうしを
 *                 分ける。BX-367B）。GIF の画像は null で、ホストは中身の指定（URL）を鍵に 1 本の再生を分け合う（同じ画像のアニメーション）
 */
public record VideoContent(boolean loop, boolean muted, MediaPlayback playback) implements ItemContent {
    /** 属性の無い、要素の再生を持たない動画。 */
    public static final VideoContent PLAIN = new VideoContent(false, false, null);
    /** 繰り返し、音を出さない（GIF）。 */
    public static final VideoContent LOOPING_SILENT = new VideoContent(true, true, null);

    /** 要素の再生を持たない {@code loop}・{@code muted} の組の値（同じ組は同じ実体）。 */
    public static VideoContent of(boolean loop, boolean muted) {
        if (loop && muted) return LOOPING_SILENT;
        return loop || muted ? new VideoContent(loop, muted, null) : PLAIN;
    }

    /** 要素の再生 {@code playback} の値（null なら {@link #of(boolean, boolean)}）。 */
    public static VideoContent of(boolean loop, boolean muted, MediaPlayback playback) {
        return playback == null ? of(loop, muted) : new VideoContent(loop, muted, playback);
    }
}
