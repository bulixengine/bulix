package com.nishiyu.enderframelib.core.paint.model;

import java.util.Map;
import java.util.Objects;

/**
 * ホストが自分の描画系で描く場面の要素（{@code ElementProvider} が {@code ReplacedKind.SCENE} で登録した要素。MOD の {@code <mc-scene>}）の
 * 属性の写し（M9-3B ②）。属性の意味はホストだけが知る（エンジンは名前を読まない）。以前はコアの部品の生成器が MOD の属性の名前
 * （{@code data-blocks}・{@code slice-y}・{@code auto-rotate}）を項目の属性の表へ写し直していた。
 *
 * @param attributes 要素の属性（箱の組み立てが写した変更不可の表。挿入順）
 */
public record HostSceneContent(Map<String, String> attributes) implements ItemContent {
    public HostSceneContent {
        Objects.requireNonNull(attributes, "attributes");
    }

    /** 属性 {@code name} の値（無ければ null）。 */
    public String attribute(String name) {
        return attributes.get(name);
    }
}
