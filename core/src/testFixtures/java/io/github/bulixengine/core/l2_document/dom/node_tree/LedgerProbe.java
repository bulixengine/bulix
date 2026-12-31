package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l2_document.dom.document_context.ChangeLedger;

/** 変更台帳 {@link ChangeLedger} の凍結した世代を、節の側から見る試験の道具。 */
public final class LedgerProbe {
    private LedgerProbe() {}

    /** 凍結した世代で、この節自身か子孫に変更があるか。あふれた世代・節を絞れない変更がある世代は常に真。 */
    public static boolean touches(ChangeLedger ledger, HtmlNode node) {
        if (ledger.frozenOverflow()) return true;
        for (int i = 0; i < ledger.frozenSize(); i++) {
            HtmlNode cur = ledger.frozenNode(i);
            if (cur == null) return true;
            for (; cur != null; cur = cur.parent) if (cur == node) return true;
        }
        return false;
    }
}
