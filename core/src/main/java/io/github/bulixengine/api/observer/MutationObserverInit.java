package io.github.bulixengine.api.observer;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;
import java.util.List;

/**
 * Options dictionary configuring a {@link MutationObserver}.
 *
 * <p>Conforms to WHATWG DOM Standard §4.3 MutationObserverInit.</p>
 *
 * <p>{@code attributes}・{@code characterData} は IDL で既定の無い欄で、省いたときは {@code observe} が
 * {@code attributeOldValue}・{@code attributeFilter}（{@code characterDataOldValue}）の有無から true を補う（DOM §4.3.1 の手順 1・2）。
 * この型では一度も設定していない欄を「省いた」と扱い、{@link #isAttributes()}・{@link #isCharacterData()} は補った後の値を返す。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class MutationObserverInit {

    private boolean childList;
    private @Nullable Boolean attributes;
    private @Nullable Boolean characterData;
    private boolean subtree;
    private boolean attributeOldValue;
    private boolean characterDataOldValue;
    private @Nullable List<String> attributeFilter;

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

    /** 見る属性の名前（IDL の {@code sequence<DOMString>}。変更できない {@code List}、書いた順。省いたら null）。 */
    @Nullable
    public List<String> getAttributeFilter() {
        return attributeFilter;
    }

    /** 見る属性の名前を書く（写しを持つ。{@code null} で省く）。 */
    public void setAttributeFilter(@Nullable List<String> attributeFilter) {
        this.attributeFilter = attributeFilter != null ? List.copyOf(attributeFilter) : null;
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
            init.setAttributeFilter(List.of(attributes));
            return this;
        }

        public MutationObserverInit build() {
            MutationObserverInit out = new MutationObserverInit(); // 組み立てを続けても、もう渡した値は変わらない
            out.childList = init.childList;
            out.attributes = init.attributes;
            out.characterData = init.characterData;
            out.subtree = init.subtree;
            out.attributeOldValue = init.attributeOldValue;
            out.characterDataOldValue = init.characterDataOldValue;
            out.attributeFilter = init.attributeFilter;
            return out;
        }
    }
}
