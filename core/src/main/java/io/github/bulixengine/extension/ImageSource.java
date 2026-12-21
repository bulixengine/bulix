package io.github.bulixengine.extension;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 画像（{@code <img src>}・{@code background-image}）の出所をホストが差し込む窓口。拡張のスキームの解決（{@link ExtensionResources#register}）と、
 * ビューの差し込み（{@code View.Builder#images}）が使う。ビューの差し込みが {@code null} を返すと、エンジンの既定の解決（{@code data:}・
 * クラスパス、{@code View.Builder#localImages} ならその下のローカルファイル、{@code View.Builder#webImages} なら HTTP）へ回る。
 * 描画のたびに呼ばれうるので、結果は呼び出し側で覚えておくこと。M6f-5B で {@code api} から移した。
 */
@FunctionalInterface
@ApiStatus.AvailableSince("2.0")
public interface ImageSource {

    /**
     * {@code src} 属性（または CSS の {@code url()}）の文字列から画像を引く: 復号済みの画素（{@link SurfaceImage}）か、エンジンが復号する
     * ファイルの中身（{@link EncodedImage}。M6f-7G）。まだ取り寄せていない（非同期の取得の途中）なら {@code null} を返し、届いたら
     * {@code view.invalidate().images()} で知らせる（エンジンは画像を引く要素の固有の大きさを引き直して描き直す）。
     */
    @Nullable
    HostImage load(String src);
}
