package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l1_base.text.text_types.WhiteSpace;

import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.InlineItems;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import java.util.List;

/**
 * IFC の内容を 1 回辿って {@link InlineItems} を作る（BX-308 ②。Chrome の {@code InlineItemsBuilder} に当たる）。木を辿る規則はここ 1 か所:
 * 文字の節は {@link InlineItems#TEXT}、{@code display: contents} は項目を作らず中身を続け、流れの外の箱・float・行を割る箱・{@code <br>}・
 * {@code <wbr>}・原子の順に見分け、残りのインライン要素は開始と終了の対で中身を包む。状態を持たない（並べる先は作る途中の列）。
 */
public final class InlineItemsBuilder {
    private InlineItemsBuilder() { }

    /** {@code kids} を内容に持つ容器（{@code white-space} が {@code containerWs}）の項目の列。 */
    public static InlineItems build(List<BoxNode> kids, WhiteSpace containerWs) {
        InlineItems items = new InlineItems(kids.size() + 2, containerWs); // 文字だけの段落が多い（足りなければ列が倍にする）
        for (int i = 0, c = kids.size(); i < c; i++) add(items, kids.get(i), containerWs); // 添字で辿る（反復子を作らない）
        return items;
    }

    private static void add(InlineItems items, BoxNode k, WhiteSpace parentWs) {
        switch (k.kind) {
            case NONE -> { }
            case TEXT -> items.append(InlineItems.TEXT, k, parentWs);
            case CONTENTS -> { // 箱を作らない: 中身を親の続きとして並べる
                WhiteSpace inner = k.style.facts.whiteSpace;
                for (int i = 0, c = k.flow.size(); i < c; i++) add(items, k.flow.get(i), inner);
            }
            default -> {
                if (k.outOfFlowPositioned()) items.append(InlineItems.OOF, k, parentWs);
                else if (FloatSpace.isFloat(k)) items.append(InlineItems.FLOAT, k, parentWs);
                else if (InlineItems.splits(k)) items.append(InlineItems.SPLIT, k, parentWs);
                else if (InlineFlow.isBreak(k)) items.append(InlineItems.BREAK, k, parentWs);
                else if (InlineFlow.isWordBreakOpportunity(k)) items.append(InlineItems.WBR, k, parentWs);
                else if (k.kind.atomicInline()) items.append(InlineItems.ATOM, k, parentWs);
                else {
                    int open = items.append(InlineItems.OPEN, k, parentWs);
                    WhiteSpace inner = k.style.facts.whiteSpace;
                    for (int i = 0, c = k.flow.size(); i < c; i++) add(items, k.flow.get(i), inner);
                    items.pair(open, items.append(InlineItems.CLOSE, k, parentWs));
                }
            }
        }
    }
}
