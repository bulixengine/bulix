package com.nishiyu.enderframelib.core.dom.node;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * 書き換えても再スタイルだけで済む属性の分類は {@link DomUtils#restylesOnly} の 1 か所（M6a-7 B3。以前は DOM を直接書き換える入口
 * {@code DomEdits} とバインディングの再計算 {@code ReactiveDomBinder} が同じ表を 1 つずつ持っていた）。名前の大文字・小文字は区別しない。
 * 箱の木の形や置換の中身を変え得る属性（{@code id}・{@code src}・{@code type}・{@code open}）とゲージの {@code value} は含めない
 * （ゲージの描画だけの分類は {@code DomEdits} が別に持つ）。
 */
class RestylesOnlyAttributeTest {

    @Test
    void onlyCascadeInputsRestyleWithoutRelayout() {
        for (String n : new String[]{"style", "class", "hidden", "CLASS", "Hidden", "STYLE"}) {
            assertTrue(DomUtils.restylesOnly(n), n);
        }
        for (String n : new String[]{"id", "src", "type", "open", "value", "data-class", "classname", "", "styles"}) {
            assertFalse(DomUtils.restylesOnly(n), n);
        }
        assertFalse(DomUtils.restylesOnly(null), "名前の無い変更（子の並び・文字）は再スタイルだけで済まない");
    }
}
