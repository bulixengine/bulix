package io.github.bulixengine.spi.element;

import org.jetbrains.annotations.ApiStatus;

/** 属性に結ぶ振る舞いの口（{@link io.github.bulixengine.spi.ExtensionContext#behaviors ExtensionContext#behaviors}）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface AttributeBehaviors {

    /**
     * {@code attribute}（{@code data-} で始まる属性名。小文字へ寄せる）を持つ要素ごとに {@code factory} で振る舞いを作る。属性を付けると
     * 接続、外すと切断、値の変更は {@link ElementBehavior#attributeChanged} で知らせる。
     *
     * @throws IllegalArgumentException {@code data-} で始まらない
     * @throws IllegalStateException    同じ属性を他の拡張（またはこの拡張）が登録済み
     */
    void register(String attribute, BehaviorFactory factory);
}
