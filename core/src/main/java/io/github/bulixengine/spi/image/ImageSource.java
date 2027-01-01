package io.github.bulixengine.spi.image;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 画像（{@code <img src>}・{@code background-image}）の出所をホストが差し込む窓口。拡張のスキームの解決（{@link io.github.bulixengine.spi.ExtensionResources#register ExtensionResources#register}）と、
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

    /**
     * ビューが画像 {@code src} を使い終えた。{@link #load} に聞いた名前（{@code null} を返したものも）ごとに、使う所が全て無くなったときに 1 度呼ぶ。取り寄せた中身を手放す・
     * 使っている量を数える口で、手放さなくてもよい。その後でまた {@link #load} に聞いた名前は、使い終えればまた届く。既定は何もしない（書き換えない口だけのビューでは、
     * エンジンは使う所を数えない）。
     *
     * <p><b>使っている</b>とは、次のどれかがあること。画面の外にあっても、{@code visibility: hidden} でも、使っている。</p>
     * <ul>
     *   <li>箱のある要素（とその疑似要素）が、{@code <img>} の選んだ候補・{@code <video>} のポスター・背景・マスク・一覧の印・{@code content}・文書の中の
     *       {@code <svg>} の {@code <image>} として指している。{@code display: none} の要素の背景は、使っていない。</li>
     *   <li>文書の中の {@code <img>} の、今の候補（{@code display: none} でも）。文書の外の {@code <img>} は、{@code load} か {@code error} が届くまで。</li>
     * </ul>
     * <p>動画（{@link io.github.bulixengine.api.View.Builder#mediaNames}）・{@code <canvas>}・3D の画像は、この口に聞かないので、ここにも届かない。</p>
     *
     * <p><b>いつ</b>: 論理の側が、使わなくなったフレームを確定した後。文書を替えたときは、新しい文書も使う画像は届かず、使わないものだけが新しい文書の最初のフレームの後に届く。
     * ビューを閉じると、文書を外した知らせ（{@code onDocumentDetached}）の後に、残りの全てが届く。</p>
     *
     * <p><b>どの順で</b>: 名前ごとに、最後の {@link #load} が返った後に必ず 1 度は呼ぶ。描画を別のスレッドで動かすホストでは、描く側が前の絵のためにもう 1 度 {@link #load} を
     * 呼ぶことがあり、そのときはこれも、もう 1 度届く。投げた例外は {@code View.Builder#onError} へ届き、ほかの画像の知らせは続く。</p>
     *
     * <p><b>量に上限を置くホストへ</b>: 画像を替えた頁では、新しい画像の {@link #load} が、前の画像のこの知らせより先に来る。上限に収まらない画像をその場で断らず、
     * {@link #isPending} を true にして待たせ、次のフレームの後に決めて {@code view.invalidate().images()} で知らせるとよい。</p>
     */
    @ApiStatus.AvailableSince("2.0")
    default void unused(String src) {
    }
}
