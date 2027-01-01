package io.github.bulixengine.api.ui;

import io.github.bulixengine.api.dom.Element;

/**
 * 値を購読する指定。購読は描いている範囲が持つので、範囲の外（{@link Prop#apply} を直に呼ぶ）では使えない。要素ごとの覚え（前に付けたクラスの名前
 * など）は {@link #apply(Element, Scope)} の中で作り、同じ指定を幾つの要素に掛けても混ざらない。
 */
abstract class BoundProp implements Prop {

    abstract void apply(Element element, Scope scope);

    @Override
    public final void apply(Element element) {
        throw new IllegalStateException("値に結んだ指定は UI.render の中でだけ掛けられる（購読の持ち主が無い）");
    }
}
