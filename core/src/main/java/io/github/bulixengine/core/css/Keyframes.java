package io.github.bulixengine.core.css;


import java.util.List;

/**
 * {@code @keyframes} 1 つ。ブロックは出現順（進行度の昇順とは限らない）。
 */
public record Keyframes(String name, List<KeyframeBlock> blocks) {

    /** 変形の長さの単位を基準 {@code basis} で px にした規則（名指した要素の算出の段が作る。{@link NamedRules}）。 */
    Keyframes computed(UnitBasis basis) {
        return new Keyframes(name, blocks.stream().map(b -> b.computed(basis)).toList());
    }
}
