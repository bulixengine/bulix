package io.github.bulixengine.core.l2_document.dom;

import java.util.List;
import java.util.Map;

/**
 * ビューの状態の値（{@code View#state()}）: 名前ごとの値と、名前ごとの行の並び。中身の表は持ち主（状態の置き場）のもので、束縛は値を写すたびに今の値を読む。
 */
public record BoundValues(Map<String, String> values, Map<String, List<Map<String, String>>> lists) {
}
