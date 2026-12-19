package io.github.bulixengine.web;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;
import java.util.Set;
import java.util.HashSet;
import java.util.Collections;

/**
 * Options dictionary configuring a {@link MutationObserver}.
 *
 * <p>Conforms to WHATWG DOM Standard §4.3 MutationObserverInit.</p>
 *
 * <p>{@code attributes}・{@code characterData} は IDL で既定の無い欄で、省いたときは {@code observe} が
 * {@code attributeOldValue}・{@code attributeFilter}（{@code characterDataOldValue}）の有無から true を補う（DOM §4.3.1 の手順 1・2）。
 * この型では一度も設定していない欄を「省いた」と扱い、{@link #isAttributes()}・{@link #isCharacterData()} は補った後の値を返す。</p>
 */
@ApiStatus.AvailableSince("1.0")
public class MutationObserverInit {

    private boolean childList;
    private @Nullable Boolean attributes;
    private @Nullable Boolean characterData;
    private boolean subtree;
    private boolean attributeOldValue;
    private boolean characterDataOldValue;
    private Set<String> attributeFilter;

    public MutationObserverInit() {}

    public static Builder builder() {
        return new Builder();
    }

    public boolean isChildList() {
        return childList;
    }

    public void setChildList(boolean childList) {
        this.childList = childList;
    }

    public boolean isAttributes() {
        return attributes != null ? attributes : attributeOldValue || attributeFilter != null;
    }

    public void setAttributes(boolean attributes) {
        this.attributes = attributes;
    }

    public boolean isCharacterData() {
        return characterData != null ? characterData : characterDataOldValue;
    }

    public void setCharacterData(boolean characterData) {
        this.characterData = characterData;
    }

    public boolean isSubtree() {
        return subtree;
    }

    public void setSubtree(boolean subtree) {
        this.subtree = subtree;
    }

    public boolean isAttributeOldValue() {
        return attributeOldValue;
    }

    public void setAttributeOldValue(boolean attributeOldValue) {
        this.attributeOldValue = attributeOldValue;
    }

    public boolean isCharacterDataOldValue() {
        return characterDataOldValue;
    }

    public void setCharacterDataOldValue(boolean characterDataOldValue) {
        this.characterDataOldValue = characterDataOldValue;
    }

    @Nullable
    public Set<String> getAttributeFilter() {
        return attributeFilter;
    }

    public void setAttributeFilter(@Nullable Set<String> attributeFilter) {
        this.attributeFilter = attributeFilter != null ? new HashSet<>(attributeFilter) : null;
    }

    public static class Builder {
        private Builder() {}

        private final MutationObserverInit init = new MutationObserverInit();

        public Builder childList(boolean childList) {
            init.setChildList(childList);
            return this;
        }

        public Builder attributes(boolean attributes) {
            init.setAttributes(attributes);
            return this;
        }

        public Builder characterData(boolean characterData) {
            init.setCharacterData(characterData);
            return this;
        }

        public Builder subtree(boolean subtree) {
            init.setSubtree(subtree);
            return this;
        }

        public Builder attributeOldValue(boolean attributeOldValue) {
            init.setAttributeOldValue(attributeOldValue);
            return this;
        }

        public Builder characterDataOldValue(boolean characterDataOldValue) {
            init.setCharacterDataOldValue(characterDataOldValue);
            return this;
        }

        public Builder attributeFilter(String... attributes) {
            Set<String> set = new HashSet<>();
            Collections.addAll(set, attributes);
            init.setAttributeFilter(set);
            return this;
        }

        public MutationObserverInit build() {
            return init;
        }
    }
}
