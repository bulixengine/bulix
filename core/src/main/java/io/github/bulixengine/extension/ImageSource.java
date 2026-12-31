package io.github.bulixengine.extension;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 画像（{@code <img src>}・{@code background-image}）の出所をホストが差し込む窓口。拡張のスキームの解決（{@link ExtensionResources#register}）と、
 * ビューの差し込み（{@code View.Builder#images}）が使う。ビューの差し込みが {@code null} を返すと、エンジンの既定の解決（{@code data:}・
 * クラスパス、{@code View.Builder#localImages} ならその下のローカルファイル、{@code View.Builder#webImages} なら HTTP）へ回る。
 * 描画のたびに呼ばれうるので、結果は呼び出し側で覚えておくこと。BX-363B で {@code api} から移した。
 */
@FunctionalInterface
@ApiStatus.AvailableSince("2.0")
public interface ImageSource {

    /**
     * {@code src} 属性（または CSS の {@code url()}）の文字列から画像を引く: 復号済みの画素（{@link SurfaceImage}）か、エンジンが復号する
     * ファイルの中身（{@link EncodedImage}。BX-366）。まだ取り寄せていない（非同期の取得の途中）なら {@code null} を返し、届いたら
     * {@code view.invalidate().images()} で知らせる（エンジンは画像を引く要素の固有の大きさを引き直して描き直す）。
     */
    @Nullable
    HostImage load(String src);

    /**
     * {@link #load} が {@code null} を返した {@code src} を、取り寄せている途中か。true の間、{@code <img>} は成否を決めずに待ち（{@code load} も {@code error} も
     * 届かず、{@code complete} は false）、{@code view.invalidate().images()} で知らせたときに聞き直す。既定は false で、答えが無く、エンジンの既定の解決でも
     * 読めなければすぐに {@code error} を送る（後で届けば、{@code load} も送る）。論理の側から呼ぶ。
     */
    @ApiStatus.AvailableSince("2.0")
    default boolean isPending(String src) {
        return false;
    }
}
