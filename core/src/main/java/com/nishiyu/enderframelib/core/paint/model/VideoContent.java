package com.nishiyu.enderframelib.core.paint.model;

/**
 * 動画として再生する項目（{@code <video>}・{@code <audio>}・遠くの GIF）の再生の指定（M9-3B ②）。GIF は音の無い繰り返しの動画として扱う。
 *
 * @param loop  最後まで進んだら頭から繰り返すか（{@code loop} 属性。GIF は常に）
 * @param muted 音を出さないか（{@code muted} 属性。GIF は常に）
 */
public record VideoContent(boolean loop, boolean muted) implements ItemContent {
    /** 属性の無い動画。 */
    public static final VideoContent PLAIN = new VideoContent(false, false);
    /** 繰り返し、音を出さない（GIF）。 */
    public static final VideoContent LOOPING_SILENT = new VideoContent(true, true);

    /** {@code loop}・{@code muted} の組の値（同じ組は同じ実体）。 */
    public static VideoContent of(boolean loop, boolean muted) {
        if (loop && muted) return LOOPING_SILENT;
        return loop || muted ? new VideoContent(loop, muted) : PLAIN;
    }
}
