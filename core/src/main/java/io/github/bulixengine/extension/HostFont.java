package io.github.bulixengine.extension;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 字形をホストが描く書体（ゲームのビットマップの書体など。{@link ExtensionResources#fonts}）。エンジンは {@link #advance} で測って行を
 * 組み、描くときは文字の片（{@link HostTextRun}）ごとに {@link #draw} を呼んで、返った中身を片の矩形へ貼る（切り抜き・変形・不透明度・
 * 重なりの順はエンジンが合わせる）。
 *
 * <p>寸法は全て素の大きさ（{@code font-size} が {@link #unitsPerEm} の CSS px のとき）の値で、エンジンが {@code font-size} に合わせて
 * 拡げる。{@link #advance} は論理の側（行を組むスレッド）から、{@link #draw} は描画の側から呼ぶ。2 つの側は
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
}
