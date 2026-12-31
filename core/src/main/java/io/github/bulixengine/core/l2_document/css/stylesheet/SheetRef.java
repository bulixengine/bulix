package io.github.bulixengine.core.l2_document.css.stylesheet;

import org.jetbrains.annotations.Nullable;

/**
 * 規則がどの CSS の物か（BX-409）。
 *
 * @param name  規則を書いた CSS の名前（頁から見た名前。{@code @import} で読んだ規則は、読んだ先の CSS）。{@code <style>} と Java からの CSS は null
 * @param index 文書の CSS の並び（{@code core.l5_host.document_loading.Document#sheets}）の何枚目か。{@code @import} で読んだ規則は、読んだ側の番号
 */
public record SheetRef(@Nullable String name, int index) { }
