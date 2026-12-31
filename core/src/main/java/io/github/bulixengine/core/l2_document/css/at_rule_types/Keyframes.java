package io.github.bulixengine.core.l2_document.css.at_rule_types;

import java.util.List;

/**
 * {@code @keyframes} 1 つ。ブロックは出現順（進行度の昇順とは限らない）。
 */
public record Keyframes(String name, List<KeyframeBlock> blocks) {
}
