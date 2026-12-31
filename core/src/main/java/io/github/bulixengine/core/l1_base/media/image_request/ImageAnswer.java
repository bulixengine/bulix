package io.github.bulixengine.core.l1_base.media.image_request;

import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * 要求した画像の、結果の読み口（BX-397）。{@code result} は、まだ分からなければ null を返し、どのスレッドから呼んでもよい。
 *
 * @param fromHost ホストの画像の出所が答えた（か、取り寄せている途中の）画像か。ホストの中身が替わったら聞き直す
 */
public record ImageAnswer(Supplier<ImageResult> result, boolean fromHost) {

    /** エンジンが自分で読む画像。 */
    public static ImageAnswer of(Supplier<ImageResult> result) {
        return new ImageAnswer(result, false);
    }

    /** もう決まった結果。 */
    public static ImageAnswer settled(ImageResult result) {
        return of(() -> result);
    }

    @Nullable
    public ImageResult get() {
        return result.get();
    }
}
