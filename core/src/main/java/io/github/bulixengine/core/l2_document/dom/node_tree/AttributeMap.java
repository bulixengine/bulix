package io.github.bulixengine.core.l2_document.dom.node_tree;

import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/**
 * 要素ごとの属性数を 0〜数個想定で抑える線形ペア配列マップ。
 * {@code LinkedHashMap} と同じ挿入順を保ちつつ、空のテキスト節では追加配列を確保しない。
 */
public final class AttributeMap extends AbstractMap<String, String> {

    /** 属性の持ち主（BX-102 で {@code HtmlNode} の内部クラスから分けた。以前の暗黙の外側参照と同じ 1 欄）。 */
    private final HtmlNode owner;

    AttributeMap(HtmlNode owner) {
        this.owner = owner;
    }

    private String[] pairs;
    private int count;

    private int indexOfKey(Object key) {
        for (int i = 0; i < count; i++) {
            if (Objects.equals(pairs[i << 1], key)) return i;
        }
        return -1;
    }

    private String rawGet(Object key) {
        int idx = indexOfKey(key);
        return idx >= 0 ? pairs[(idx << 1) + 1] : null;
    }

    /** 種類 {@code type} の事象の {@code on*} 属性の値（無ければ null）。事象を配るたびに祖先の数だけ問われるので、名前の文字列は作らずに比べる。 */
    @Nullable
    String inlineAction(String type) {
        for (int i = 0; i < count; i++) if (isHandlerName(pairs[i << 1], type)) return pairs[(i << 1) + 1];
        return null;
    }

    private static boolean isHandlerName(String name, String type) {
        if (name.length() != type.length() + 2 || !name.startsWith("on")) return false;
        for (int i = 0; i < type.length(); i++) if (name.charAt(i + 2) != Character.toLowerCase(type.charAt(i))) return false;
        return true;
    }

    private String rawPut(String key, String value) {
        int idx = indexOfKey(key);
        if (idx >= 0) {
            int vIdx = (idx << 1) + 1;
            String prev = pairs[vIdx];
            pairs[vIdx] = value;
            return prev;
        }
        int needed = (count + 1) << 1;
        if (pairs == null) {
            pairs = new String[2];
        } else if (pairs.length < needed) {
            int nextCap = pairs.length == 2 ? 4 : pairs.length + 4;
            pairs = Arrays.copyOf(pairs, nextCap);
        }
        int base = count << 1;
        pairs[base] = key;
        pairs[base + 1] = value;
        count++;
        return null;
    }

    private void removeAt(int idx) {
        int last = count - 1;
        int tail = last - idx;
        if (tail > 0) {
            System.arraycopy(pairs, (idx + 1) << 1, pairs, idx << 1, tail << 1);
        }
        int base = last << 1;
        pairs[base] = null;
        pairs[base + 1] = null;
        count = last;
    }

    private String rawRemove(Object key) {
        int idx = indexOfKey(key);
        if (idx < 0) return null;
        String prev = pairs[(idx << 1) + 1];
        removeAt(idx);
        return prev;
    }

    private void rawClear() {
        if (pairs != null) {
            Arrays.fill(pairs, 0, count << 1, null);
        }
        count = 0;
    }

    @Override
    public int size() {
        return count;
    }

    @Override
    public boolean isEmpty() {
        return count == 0;
    }

    @Override
    public boolean containsKey(Object key) {
        return indexOfKey(key) >= 0;
    }

    @Override
    public String get(Object key) {
        return rawGet(key);
    }

    @Override
    public void forEach(BiConsumer<? super String, ? super String> action) {
        Objects.requireNonNull(action);
        for (int i = 0; i < count; i++) {
            int base = i << 1;
            action.accept(pairs[base], pairs[base + 1]);
        }
    }

    /** {@code i} 番目（書いた順）の名前。 */
    String nameAt(int i) {
        Objects.checkIndex(i, count);
        return pairs[i << 1];
    }

    /** {@code i} 番目（書いた順）の値。 */
    String valueAt(int i) {
        Objects.checkIndex(i, count);
        return pairs[(i << 1) + 1];
    }

    private <R> R trackingId(Supplier<R> mutation) {
        return trackingId(null, mutation);
    }

    /** 書き換え {@code mutation}（1 つの属性なら {@code key}）の後、id・class・束縛の属性の変化を、それぞれの索引へ知らせる。 */
    private <R> R trackingId(String key, Supplier<R> mutation) {
        String before = rawGet("id");
        String classBefore = rawGet("class");
        R result = mutation.get();
        if (key != null) NodeBinding.attributeChanged(owner, key);
        String after = rawGet("id");
        if (!Objects.equals(before, after)) {
            owner.derivedKey = null;
            DocumentLink.idChanged(owner, before, after);
            SelectorIndex.identityChanged(owner);
        } else if (!Objects.equals(classBefore, rawGet("class"))) {
            SelectorIndex.identityChanged(owner);
        }
        return result;
    }

    @Override
    public String put(String key, String value) {
        return trackingId(key, () -> rawPut(key, value));
    }

    @Override
    public String putIfAbsent(String key, String value) {
        return trackingId(key, () -> {
            int idx = indexOfKey(key);
            if (idx >= 0) {
                String cur = pairs[(idx << 1) + 1];
                if (cur != null) return cur;
                pairs[(idx << 1) + 1] = value;
                return null;
            }
            return rawPut(key, value);
        });
    }

    @Override
    public void putAll(Map<? extends String, ? extends String> entries) {
        if (entries.isEmpty()) return;
        trackingId(() -> {
            for (Map.Entry<? extends String, ? extends String> e : entries.entrySet()) {
                rawPut(e.getKey(), e.getValue());
            }
            return null;
        });
    }

    @Override
    public String remove(Object key) {
        return trackingId(key instanceof String s ? s : null, () -> rawRemove(key));
    }

    @Override
    public boolean remove(Object key, Object value) {
        return trackingId(key instanceof String s ? s : null, () -> {
            int idx = indexOfKey(key);
            if (idx < 0 || !Objects.equals(pairs[(idx << 1) + 1], value)) return false;
            removeAt(idx);
            return true;
        });
    }

    @Override
    public void clear() {
        trackingId(() -> {
            rawClear();
            return null;
        });
    }

    @Override
    public String replace(String key, String value) {
        return trackingId(key, () -> {
            int idx = indexOfKey(key);
            if (idx < 0) return null;
            int vIdx = (idx << 1) + 1;
            String prev = pairs[vIdx];
            pairs[vIdx] = value;
            return prev;
        });
    }

    @Override
    public boolean replace(String key, String oldValue, String newValue) {
        return trackingId(key, () -> {
            int idx = indexOfKey(key);
            if (idx < 0 || !Objects.equals(pairs[(idx << 1) + 1], oldValue)) return false;
            pairs[(idx << 1) + 1] = newValue;
            return true;
        });
    }

    @Override
    public void replaceAll(BiFunction<? super String, ? super String, ? extends String> function) {
        Objects.requireNonNull(function);
        trackingId(() -> {
            for (int i = 0; i < count; i++) {
                int base = i << 1;
                pairs[base + 1] = function.apply(pairs[base], pairs[base + 1]);
            }
            return null;
        });
    }

    @Override
    public String computeIfAbsent(String key, Function<? super String, ? extends String> mapping) {
        Objects.requireNonNull(mapping);
        return trackingId(() -> {
            int idx = indexOfKey(key);
            if (idx >= 0) {
                String cur = pairs[(idx << 1) + 1];
                if (cur != null) return cur;
            }
            String v = mapping.apply(key);
            if (v != null) rawPut(key, v);
            return v;
        });
    }

    @Override
    public String computeIfPresent(String key, BiFunction<? super String, ? super String, ? extends String> remapping) {
        Objects.requireNonNull(remapping);
        return trackingId(() -> {
            int idx = indexOfKey(key);
            if (idx < 0) return null;
            String old = pairs[(idx << 1) + 1];
            if (old == null) return null;
            String next = remapping.apply(key, old);
            if (next != null) {
                pairs[(idx << 1) + 1] = next;
            } else {
                removeAt(idx);
            }
            return next;
        });
    }

    @Override
    public String compute(String key, BiFunction<? super String, ? super String, ? extends String> remapping) {
        Objects.requireNonNull(remapping);
        return trackingId(() -> {
            int idx = indexOfKey(key);
            String old = idx >= 0 ? pairs[(idx << 1) + 1] : null;
            String next = remapping.apply(key, old);
            if (next != null) {
                if (idx >= 0) {
                    pairs[(idx << 1) + 1] = next;
                } else {
                    rawPut(key, next);
                }
            } else if (idx >= 0) {
                removeAt(idx);
            }
            return next;
        });
    }

    @Override
    public String merge(String key, String value, BiFunction<? super String, ? super String, ? extends String> remapping) {
        Objects.requireNonNull(remapping);
        Objects.requireNonNull(value);
        return trackingId(() -> {
            int idx = indexOfKey(key);
            String old = idx >= 0 ? pairs[(idx << 1) + 1] : null;
            String next = old == null ? value : remapping.apply(old, value);
            if (next == null) {
                if (idx >= 0) removeAt(idx);
            } else if (idx >= 0) {
                pairs[(idx << 1) + 1] = next;
            } else {
                rawPut(key, next);
            }
            return next;
        });
    }

    @Override
    public Set<Map.Entry<String, String>> entrySet() {
        return new AbstractSet<>() {
            @Override
            public int size() {
                return count;
            }

            @Override
            public void clear() {
                AttributeMap.this.clear();
            }

            @Override
            public Iterator<Map.Entry<String, String>> iterator() {
                return new Iterator<>() {
                    private int cursor;
                    private int last = -1;

                    @Override
                    public boolean hasNext() {
                        return cursor < count;
                    }

                    @Override
                    public Map.Entry<String, String> next() {
                        if (cursor >= count) throw new NoSuchElementException();
                        last = cursor++;
                        int base = last << 1;
                        String k = pairs[base];
                        return new Map.Entry<>() {
                            @Override
                            public String getKey() {
                                return k;
                            }

                            @Override
                            public String getValue() {
                                return rawGet(k);
                            }

                            @Override
                            public String setValue(String value) {
                                return AttributeMap.this.put(k, value);
                            }

                            @Override
                            public boolean equals(Object o) {
                                if (!(o instanceof Map.Entry<?, ?> other)) return false;
                                return Objects.equals(k, other.getKey())
                                        && Objects.equals(getValue(), other.getValue());
                            }

                            @Override
                            public int hashCode() {
                                return Objects.hashCode(k) ^ Objects.hashCode(getValue());
                            }
                        };
                    }

                    @Override
                    public void remove() {
                        if (last < 0) throw new IllegalStateException();
                        int idx = last;
                        trackingId(() -> {
                            removeAt(idx);
                            return null;
                        });
                        cursor = idx;
                        last = -1;
                    }
                };
            }
        };
    }
}
