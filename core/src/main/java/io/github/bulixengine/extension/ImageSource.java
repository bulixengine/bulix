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
@ApiStatus.AvailableSince("1.0")
public interface ImageSource {

    /** {@code src} 属性（または CSS の {@code url()}）の文字列から画像を引く。 */
    @Nullable
    SurfaceImage load(String src);
}
