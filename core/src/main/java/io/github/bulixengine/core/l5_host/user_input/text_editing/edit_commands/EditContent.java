package io.github.bulixengine.core.l5_host.user_input.text_editing.edit_commands;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditParagraph;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditParagraph.Item;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditBlock.Place;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText.Cut;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.api.dom.Comment;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * 平文の範囲を変換の文字で置き換えると、文書から無くなる物の中身（BX-395）。選んでいた物を後で消してよいかは、選んだ時と今のこれが同じかで決める。
 *
 * <p>何が無くなるかは、ここでは決めない: {@link EditDelete} の下見が外すと答えた節だけを読む。比べる範囲と消す範囲を別々に決めると、その差に頁の書いた物が落ちる。
 * 変換は確定でも取り消しでも終わるので、文字が入る時（始めの文字の節は残る）と空になる時（それを包む要素も外れる）の、両方の下見を合わせる。</p>
 *
 * <p>見た目（{@code class} と {@code style}・文字を包む要素の種類）は中身ではない。頁は、選んだ文字を強調で包み、選んだ物に印の付いた見た目を付ける。</p>
 *
 * @param text   平文（改行しない空白は、普通の空白と同じ）
 * @param things 平文の文字では見分けの付かない節（1 つの物・描かれない節）の、中身の全体
 * @param around 文字と一緒に無くなる、文字を包む要素（見た目でない属性のあるもの）の、種類と属性
 */
public record EditContent(String text, List<String> things, List<List<String>> around) {
    public static final EditContent NONE = new EditContent("", List.of(), List.of());

    /** 平文 {@code now} の範囲 {@code cut} を文字で置き換えると無くなる物（範囲が無ければ null）。 */
    @Nullable
    public static EditContent of(EditText now, @Nullable Cut cut) {
        if (cut == null) return null;
        EditContent out = new EditContent(plain(now.text(cut.from(), cut.to())), new ArrayList<>(0), new ArrayList<>(0));
        Set<HtmlNode> shown = shown(now, cut), seen = nodes();
        int kept = now.sameText(cut.from(), cut.to());
        for (int from : kept > cut.from() ? new int[] {kept, cut.from()} : new int[] {kept}) {
            EditDelete.Removed gone = EditDelete.removed(now, cut, from);
            for (HtmlNode n : gone.whole()) out.read(n, shown, gone.moved(), seen);
            for (HtmlNode n : gone.emptied()) if (seen.add(n)) out.wrapper(n);
        }
        return out;
    }

    /** 改行しない空白は普通の空白と同じに見る（頁が書き直すと入れ替わる）。 */
    public static String plain(String s) {
        return s.replace('\u00A0', ' ');
    }

    private static Set<HtmlNode> nodes() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }

    /** 範囲の文字を出した節と、範囲の文字と物を囲む要素。 */
    private static Set<HtmlNode> shown(EditText now, Cut cut) {
        Set<HtmlNode> out = nodes();
        for (int k = cut.from(), end; k < cut.to(); k = end) {
            Place p = now.place(k);
            Item it = p.line().item(p.at());
            end = Math.max(k + 1, p.base() + p.line().runEnd(p.at()));
            if (it == null) continue;
            for (HtmlNode n = it.isObject() ? it.node().parent() : it.node(); n != now.host() && out.add(n); ) n = n.parent();
        }
        return out;
    }

    /** 外す節 {@code n} の中身を、まだ読んでいなければ足す。{@code moved} の節は文書に残る。 */
    private void read(HtmlNode n, Set<HtmlNode> shown, List<HtmlNode> moved, Set<HtmlNode> seen) {
        if (moved.contains(n) || EditParagraph.blank(n)) return;
        boolean wraps = shown.contains(n);
        if (seen.add(n)) {
            if (wraps) wrapper(n);
            else whole(n, things);
        }
        if (wraps) for (HtmlNode c : n.children()) read(c, shown, moved, seen);
    }

    private void wrapper(HtmlNode n) {
        List<String> data = named(n);
        if (data.size() > 1) around.add(data);
    }

    private static List<String> named(HtmlNode n) {
        List<String> out = new ArrayList<>();
        out.add('<' + n.tag);
        out.addAll(data(n));
        return out;
    }

    /** 文字を包む要素 {@code n} が、今の属性のまま、この中に数えられているか（見た目だけの要素は、いつも）。 */
    public boolean covers(HtmlNode n) {
        List<String> data = named(n);
        return data.size() == 1 || around.contains(data);
    }

    /** 節 {@code n} の全体を {@code out} へ足す（どの語も、始めの 1 文字で種類が分かる）。 */
    private static void whole(HtmlNode n, List<String> out) {
        if (n instanceof HtmlText t) out.add('\'' + t.getData());
        else out.addAll(named(n));
        for (HtmlNode c : n.children()) whole(c, out);
        out.add(">");
    }

    /**
     * 要素 {@code n} の、見た目でない属性（部品の値・印・選んだ選択肢も、このエンジンでは属性にある）。注釈なら、その文字。文字の節の属性は、エンジンが内部で使う
     * {@code id} だけなので見ない（{@code textContent} の作る節だけが持つ）。
     */
    public static List<String> data(HtmlNode n) {
        if (n instanceof HtmlText) return List.of();
        List<String> out = new ArrayList<>(0);
        if (n instanceof Comment c) out.add('@' + c.getData());
        for (int i = 0, count = n.attributeCount(); i < count; i++) {
            String name = n.attributeName(i);
            if (!name.equals("class") && !name.equals("style")) out.add('@' + name + '=' + n.attributeValue(i));
        }
        return out;
    }
}
