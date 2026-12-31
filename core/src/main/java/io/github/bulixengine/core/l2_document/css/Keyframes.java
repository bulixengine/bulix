package io.github.bulixengine.core.l2_document.css;


import java.util.List;

/**
 * {@code @keyframes} 1 つ。ブロックは出現順（進行度の昇順とは限らない）。
 */
public record Keyframes(String name, List<KeyframeBlock> blocks) {

    /** 名指した要素 {@code element} の値で解いた規則（要素の算出の段が作る。{@link NamedRules}）。 */
    Keyframes computed(NamedRules element) {
        return new Keyframes(name, blocks.stream().map(b -> b.computed(element)).toList());
    }
}
