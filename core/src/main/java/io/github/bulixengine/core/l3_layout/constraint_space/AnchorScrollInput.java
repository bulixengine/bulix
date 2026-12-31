package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

/**
 * スクロールコンテナの中のアンカーに合わせて置いた流れの外の箱の、スクロールへの追従の入力（CSS Anchor Positioning 1 §3.3・§6.5。
 * 計画書 §3.2 の G8）。レイアウトの出力で、{@code PlacedFragment#follow} が持つ。矩形と軸は組んだ流れの書字方向 {@code writingMode} の
 * 論理の枠で、物理へは描画の出口が写す（シーンの {@code AnchorScroll}。BX-330 ⑤: 以前はレイアウトが物理の枠へ写して出した）。
 *
 * <ul>
 *   <li>{@code scrollers}: 参照したアンカーの上の（包含ブロックより下の）スクロールコンテナ全て。覚えたスクロール量はこれらの今の量を写す。</li>
 *   <li>{@code followed}: 既定のアンカー（{@code position-anchor}・暗黙のアンカー）の上のスクロールコンテナ。</li>
 *   <li>{@code inline} / {@code block}: その論理の軸でずらすか（選んだ候補がその軸で {@code anchor()} か {@code position-area} を使う）。</li>
 *   <li>{@code usedX} / {@code usedY}: レイアウトに使った覚えたスクロール量の和（スクロール量は物理の入力）。</li>
 *   <li>{@code marginBox} / {@code cb}: 選んだ候補の余白の箱と包含ブロック {x, y, w, h}（包含ブロックの border-box 基準の論理の枠）。</li>
 * </ul>
 */
public record AnchorScrollInput(HtmlNode[] scrollers, HtmlNode[] followed, boolean inline, boolean block, float usedX, float usedY,
                           float[] marginBox, float[] cb, int writingMode, boolean retries) {
}
