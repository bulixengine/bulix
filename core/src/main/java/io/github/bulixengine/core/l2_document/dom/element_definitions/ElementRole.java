package io.github.bulixengine.core.l2_document.dom.element_definitions;

/**
 * アルゴリズムが名前で分ける要素（箱の組み立て・行の組み立て・フォーム・既定の操作・セレクタ・番号付け）。描画と当たり判定が読むのは
 * 文書の根・文字・{@code html}・{@code body}・{@code fieldset}・{@code legend}・{@code option}・画像・メディアだけ。
 */
public enum ElementRole {
    NONE, DOCUMENT, TEXT, HTML, BODY, FORM, FIELDSET, LEGEND, LABEL, BUTTON, INPUT, SELECT, OPTION, TEXTAREA, DETAILS, SUMMARY,
    BR, WBR, ORDERED_LIST, QUOTE, LINK, AREA, IMG, CANVAS, SVG, VIDEO, AUDIO, IFRAME, PROGRESS, METER, SCENE, SCENE_PANEL, HOST
}
