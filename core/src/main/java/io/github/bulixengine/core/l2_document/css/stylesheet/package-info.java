/**
 * シートを解析して規則の並びにし、要素に当たる規則と、変化で作り直す範囲を引く。
 *
 * <p><b>入口</b>: {@link CssParser}・{@link StyleSheet}・{@link RuleIndex}・{@link InvalidationSets}。<b>次に読む</b>: {@code l2_document.css.stylesheet.declaration_block}・{@code l2_document.css}。</p>
 */
package io.github.bulixengine.core.l2_document.css.stylesheet;
