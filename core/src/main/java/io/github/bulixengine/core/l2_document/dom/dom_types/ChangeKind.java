package io.github.bulixengine.core.l2_document.dom.dom_types;

/**
 * 変更台帳（{@code ChangeLedger}）の変更の種別。台帳の読み手（{@code core.l5_host}・{@code core.l2_document.box_tree}）が使うのでトップレベルに置く。
 * {@link #STYLE_SUBTREE} は要素とその子孫の全てを解き直す再スタイル（無効化セットの {@code DESCENDANTS}: 祖先の {@code :hover} を読む
 * {@code .list:hover .item} など。子孫の継承値が変わらなくても子孫自身に掛かる規則が変わる）。
 * {@link #ANCHOR} はアンカーの再計算点で、流れの外の要素の覚えたスクロール量が変わった（計画書 §3.2 の G8。スタイルは解き直さず、
 * 箱だけを作り直す）。{@link #MOTION} は走っている {@code transform}・{@code opacity} の補間の重ねの文脈の出入り（BX-306。補間が
 * 始まった・終わった節。スタイルは解き直さず、箱だけを作り直す。{@code StackingMotion}）。{@link #REPLACED} は置換要素の外の入力
 * （画像の取得と復号が済んで固有の大きさが分かった。BX-290・決定 BZ）が変わった節で、スタイルは解き直さず箱だけを作り直す。
 * {@link #RETURNED} は文書から外れて戻った部分木の根で、前の箱を使わず、初めて入った部分木と同じに組む（外れていた間の変更は台帳に載らない。BX-386）。
 */
public enum ChangeKind { TEXT, CHILDREN, ATTR, STYLE, SCROLL, STYLE_SUBTREE, ANCHOR, MOTION, REPLACED, RETURNED }
