package io.github.bulixengine.extension;

import java.util.Map;
import org.jetbrains.annotations.ApiStatus;

/**
 * 描き手（{@link ElementRenderer}）へ描画の側から渡す、要素 1 つの描く枠。値は全て論理の側が確定したもので、DOM・エンジンの内部の型は
 * 含まない。
 *
 * @param element       要素の番号（文書の中で変わらない。描き手が要素ごとの中身を覚える鍵）
 * @param id            要素の作者の {@code id}（箱を作るときに写したもの。無ければ空）。描き手が利用者の状態〈場面のカメラなど〉と結ぶ鍵。M6f-7F
 * @param contentWidth  内容の矩形の幅（CSS px）
 * @param contentHeight 内容の矩形の高さ（CSS px）
 * @param pixelWidth    求める画素の幅（内容の矩形にデバイスの拡大〈DPR・変形〉を掛けたもの。1 以上）
 * @param pixelHeight   求める画素の高さ
 * @param version       内容の版: 要素の属性が変わったか、ホストが {@code view.invalidate().paint(handle)} で知らせるたびに増える。
 *                      同じ版の間は前に返した中身を返してよい
 * @param attributes    要素の属性（箱を作るときに写したもの。名前は小文字。変更不可。{@code id}・{@code class}・{@code style} は含まない:
 *                      見た目は CSS が決める）
 */
@ApiStatus.AvailableSince("2.0")
public record HostDrawSlot(long element, String id, float contentWidth, float contentHeight, int pixelWidth, int pixelHeight, long version,
                           Map<String, String> attributes) {
}
