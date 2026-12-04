package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.api.event.Event;
import com.nishiyu.enderframelib.core.dom.InteractionState;
import com.nishiyu.enderframelib.core.dom.node.DomUtils;
import com.nishiyu.enderframelib.core.dom.node.ElementTraits;
import com.nishiyu.enderframelib.core.dom.node.EventForwardDeclaration;
import com.nishiyu.enderframelib.core.dom.node.HtmlDocument;
import com.nishiyu.enderframelib.core.dom.node.HtmlElement;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.node.NodeType;

import java.util.Locale;
import java.util.Objects;

/**
 * 1 つのビューの DOM の変更を無効化へ写す規則と、ホスト・入力が DOM（属性・中身・style・欄の値・ホバー / 押下 / フォーカス）を直接書く口
 * （M4-4a で {@code UiView} から分けた部品。{@link EngineView#edits()}）。
 * どの経路（クライアントのスクリプト・サーバーの変異・バインディング・入力）から変えても同じ無効化になるよう、属性なら対話状態
 * （checked / open など）もここで合わせる。
 */
public final class DomEdits {
    private final EngineView view;
    private final InteractionState interaction;

    DomEdits(EngineView view, InteractionState interaction) {
        this.view = view;
        this.interaction = interaction;
    }

    /**
     * 生きている文書の変更の知らせを結ぶ。見た目の属性（style / class / hidden）・描画だけの属性・文字なら再スタイルから、
     * 子の並び・その他の属性なら再レイアウトから始める（どちらも台帳から読む）。
     */
    void attach(HtmlDocument live, ViewHost host) {
        live.setDomChangeListener((node, attributeName) -> {
            if (attributeName != null) syncAttribute(node, attributeName, node.hasAttribute(attributeName));
            if (attributeName != null && (isPresentationalAttribute(attributeName) || isPaintOnlyAttribute(node, attributeName))) {
                view.requestRestyle(); // 描画だけの属性・文字の変更は、台帳から restyleAndUpdate が読む（K5b L1）
            } else if (attributeName == null && node.nodeType == NodeType.TEXT) {
                view.requestRestyle();
            } else {
                view.requestRender();
            }
        });
        // :target の規則が掛かる要素は、ターゲットが変わると見た目が変わる（子孫・兄弟の規則にも及ぶので全体を解き直す）
        live.setTargetChangeListener((before, after) -> {
            interaction.invalidateAll();
            view.requestRestyle();
        });
        live.setInlineActionSink(new HtmlDocument.InlineActionSink() {
            @Override
            public void run(HtmlNode node, Event event, String action) {
                host.runInlineAction(node, event, action);
            }

            @Override
            public void forward(HtmlNode node, Event event, EventForwardDeclaration declaration) {
                host.forwardDeclared(node, event, declaration);
            }
        });
    }

    /** 押下中（:active）の要素を ID で書く（擬似要素は持ち主の要素へ。inert なら外す）。変化があれば再スタイルを要求する。 */
    public void press(String id) {
        HtmlNode node = view.findInteractiveNode(id);
        if (node != null && interaction.isInert(node)) node = null;
        if (interaction.setActiveNode(node)) view.requestRestyle();
    }

    /** ホバー中（:hover）の要素を ID で書く（空なら外す）。変化があれば再スタイルを要求する。 */
    public void hover(String baseId) {
        HtmlNode node = view.findInteractiveNode(baseId);
        if (node != null && interaction.isInert(node)) node = null;
        if (interaction.setHoveredNode(node)) view.requestRestyle();
    }

    /** フォーカス中（:focus / :focus-visible / :focus-within）の要素を ID で書く（inert なら何もしない）。変化があれば再スタイルを要求する。 */
    public void focus(String baseId, boolean focusVisible) {
        HtmlNode target = view.findInteractiveNode(baseId);
        if (target != null && interaction.isInert(target)) return;
        boolean changed = view.rootNode() instanceof HtmlDocument doc // 文書の activeElement は同じ状態から読むので、焦点イベントは文書に任せる
                ? doc.setFocusedElement(target instanceof HtmlElement el ? el : null, focusVisible)
                : interaction.setFocusedNode(target, focusVisible);
        if (changed) view.requestRestyle();
    }

    /** 属性の有無を対話状態（checked / disabled / indeterminate / open）へ写す。 */
    public void syncAttribute(HtmlNode node, String attrName, boolean present) {
        if (node == null || attrName == null) return;
        switch (attrName.toLowerCase(Locale.ROOT)) {
            case "checked" -> interaction.setChecked(node, present);
            case "disabled" -> interaction.setDisabled(node, present);
            case "indeterminate" -> interaction.setIndeterminate(node, present);
            case "open" -> interaction.setOpen(node, present);
            default -> { }
        }
    }

    /** 要素の属性を書く（{@code value} なら欄の値も）。 */
    public void attribute(String elementId, String attrName, String attrValue, boolean remove) {
        HtmlNode target = view.findNode(elementId);
        if (target == null) return;
        DomUtils.updateAttribute(target, attrName, attrValue, remove);
        if ("value".equalsIgnoreCase(attrName)) value(elementId, remove || attrValue == null ? "" : attrValue);
        syncAttribute(target, attrName, !remove);
        interaction.invalidateNode(target);
        view.requestRender();
    }

    /** 要素の中身を HTML で差し替え、宣言的バインディングを結び直す。 */
    public void innerHtml(String elementId, String html) {
        HtmlNode target = view.findNode(elementId);
        if (target == null) return;
        target.setInnerHTML(html);
        view.host().initializeBindings(target);
        interaction.invalidateNode(target);
        view.requestRender();
    }

    /** 要素のインライン style の 1 つの宣言を書く（再スタイルから始める。left / top だけなら位置の決め直しで済む）。 */
    public void style(String elementId, String prop, String val) {
        HtmlNode target = view.findNode(elementId);
        if (target == null) return;
        target.setStyleProperty(prop, val);
        interaction.invalidateNode(target);
        view.requestRestyle();
    }

    /**
     * 入力欄の値を DOM へ書く（range の {@code 値:表示} は値だけ）。描画は DOM の写し（{@code DomValues}）からシーンで作り直す（M3b-4c-2b-1 で
     * 表示項目の列への書き戻し〔出力のその場書き換え〕を削除した。欄・range・select の表示の文字とプレースホルダは描画が値から決める）。
     */
    public void value(String elementId, String newText) {
        String text = newText != null ? newText : "";
        HtmlNode target = view.findNode(elementId);
        if (target == null) return;
        if ("range".equalsIgnoreCase(target.getAttributeOr("type", "")) && text.contains(":")) text = text.split(":")[0];
        if (Objects.equals(target.getAttribute("value"), text)) return;
        DomUtils.updateAttribute(target, "value", text, false);
        interaction.invalidateNode(target);
        if (isPaintOnlyAttribute(target, "value")) view.requestRestyle();
        else view.requestRender();
    }

    /**
     * 書き換えても、箱の位置・大きさに効かず、その節自身の描画にだけ効く属性か（規則の入力になる場合〔属性セレクタ〕は、再スタイルが見た目の
     * 変化として拾う）。{@code progress} / {@code meter} の {@code value} {@code min} {@code max}: 高さは固定で、描画は属性だけで決まる。
     */
    private static boolean isPaintOnlyAttribute(HtmlNode node, String name) {
        if (node.nodeType != NodeType.ELEMENT || node.tag == null || !ElementTraits.isGauge(node.tag)) return false;
        String n = name.toLowerCase(Locale.ROOT);
        return n.equals("value") || n.equals("min") || n.equals("max");
    }

    /** 書き換えても再スタイルだけで済む属性か（カスケードの入力にしかならない）。 */
    private static boolean isPresentationalAttribute(String name) {
        return "style".equalsIgnoreCase(name) || "class".equalsIgnoreCase(name) || "hidden".equalsIgnoreCase(name);
    }
}
