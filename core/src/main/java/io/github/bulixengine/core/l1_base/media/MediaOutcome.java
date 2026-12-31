package io.github.bulixengine.core.l1_base.media;

/** 動画か音を開いた結果（BX-397）: {@code code} は 0 なら開けた、ほかは {@code MediaError} の値。{@code message} は失敗の説明（無ければ空）。 */
public record MediaOutcome(int code, String message) {
    /** 開けた。 */
    public static final MediaOutcome OPENED = new MediaOutcome(0, "");
}
