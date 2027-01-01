package io.github.bulixengine.spi.font;

import io.github.bulixengine.spi.element.HostDrawing;
import io.github.bulixengine.spi.image.SurfaceImage;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 字形をホストが描く書体（ゲームのビットマップの書体など。{@link io.github.bulixengine.spi.ExtensionResources#fonts ExtensionResources#fonts}）。エンジンは {@link #advance} で測って行を
 * 組み、描くときは文字の片（{@link HostTextRun}）ごとに {@link #draw} を呼んで、返った中身を片の矩形へ貼る（切り抜き・変形・不透明度・
 * 重なりの順はエンジンが合わせる）。
 *
 * <p>寸法は全て素の大きさ（{@code font-size} が {@link #unitsPerEm} の CSS px のとき）の値で、エンジンが {@code font-size} に合わせて
 * 拡げる。{@link #advance} と {@link #rasterize} は論理の側（行を組むスレッド）から、{@link #draw} は描画の側から呼ぶ。2 つの側は
 * 別のスレッドでありえ（{@code workerThread}・描画のスレッドを分けたホスト）、同じ書体を幾つものビューに登録すれば {@link #advance} どうしも
 * 同時に呼ばれるので、実装はスレッドの間で安全にする（不変の表を引くだけにするのが簡単）。同じ文字列と太さには同じ幅を返すこと
 * （エンジンは測った幅を覚える。書体の中身を替えたら {@code view.invalidate().fonts()} で知らせる）。</p>
 */
@ApiStatus.AvailableSince("2.0")
public interface HostFont {

    /** 1em に当たる素の大きさ（CSS px。正の値）。 */
    float unitsPerEm();

    /** 素の大きさのベースラインの上の高さ（CSS px）。 */
    float ascent();

    /** 素の大きさのベースラインの下の深さ（CSS px）。 */
    float descent();

    /** 文字列 {@code text} の素の大きさの送り幅（CSS px。{@code bold} は太字）。 */
    float advance(String text, boolean bold);

    /**
     * 文字の片を描く（何も描かなければ null）。重い中身は同じ片（{@link HostTextRun} が等しい）の間は覚えたものを返す。例外を投げたら、
     * そのフレームはその片を描かない。
     */
    @Nullable HostDrawing draw(HostTextRun run);

    /**
     * {@code canvas} の {@code fillText}・{@code strokeText} の文字を、画素で返す（何も描かなければ null）。{@code canvas} は呼んだその場で画素へ描くので、
     * {@link #draw} と違って論理の側（{@link #advance} と同じスレッド）から呼び、GPU のテクスチャは返せない。片は {@link #draw} と同じ値で、
     * 飾り（影・下線・取り消し線）は無い。塗りがグラデーションかパターンなら {@link HostTextRun#color} は不透明の黒で、返した画素の不透明度だけを使う。
     *
     * <p>既定の実装は {@link UnsupportedOperationException} を投げる。例外を投げた書体の文字は {@code canvas} に描かれず、書体ごとに最初の 1 度だけ
     * {@code ErrorReport.Source#RENDERER} で知らせる（文書の文字は {@link #draw} で描くので影響しない）。</p>
     */
    @ApiStatus.AvailableSince("2.0")
    default @Nullable SurfaceImage rasterize(HostTextRun run) {
        throw new UnsupportedOperationException("この書体は canvas に描けない（HostFont#rasterize を実装する）: " + run.family());
    }
}
