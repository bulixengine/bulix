package com.nishiyu.enderframelib.core.css;

import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

/**
 * カスケード・算出の作業用の宣言表。{@code Map<String, String>} として振る舞うが、登録済みプロパティは
 * {@link ComputedStyle} と同じ固定の添字（{@code CssPropertyId}）の {@code String[]} に持つので、
 * {@code LinkedHashMap} のように宣言ごとの節点を確保せず、複製も配列のコピー 1 回で済む。
 * {@code --*} などの添字を持たない宣言だけは遠回りの小さなマップに入れる（無ければ確保しない）。
 *
 * 走査順は登録順 → 添字を持たない宣言の挿入順（{@link ComputedStyle} の見え方と同じ）。値 null は「宣言なし」。
 * スレッドセーフではない（1 回のカスケードの中だけで使う）。
 */
final class StyleTable extends AbstractMap<String, String> {
    String[] values;
    Map<String, String> extras;
    /**
     * {@link #extras} を別の表と共有している（複製は書き込み時にコピーする）。{@code --*} などの添字を持たない宣言は、
     * 継承のたびに表ごと複製されるが、書き換えは稀なので、複製の時点では写さずに共有し、最初の書き込みで初めて写す。
     */
    private boolean extrasShared;
    /** {@link #extras} のどれかの値がビューポート基準か（1 = はい、0 = いいえ、-1 = 未確定）。{@link #extras} の書き換えに合わせて更新する。 */
    byte extrasViewport = 0;
    /** {@link #values} のどれかの値がビューポート基準か（1 = はい、0 = いいえ、-1 = 未確定）。添字つきの値の書き換えに合わせて更新する。 */
    byte valuesViewport = 0;
    int size;
    int groupMask;
    /** ショートハンドを書いたことがあるか（消しても戻さない。偽なら {@link ShorthandPlan#expand} は表を見回らない）。 */
    boolean mayHaveShorthand;
    /**
     * 添字の値に CSS 全域キーワード（{@code inherit} など）を書いたことがあるか（消しても戻さない。偽なら算出は添字の値の全域キーワードを
     * 見回らない）。解析のときに分かっている書き手（宣言の適用・展開）は自分で立て、それ以外は {@link #putById(int, String)} が値を見て立てる。
     */
    boolean mayHaveWideKeyword;
    /**
     * {@link #extras} が、親の算出スタイルの {@code --*} を共有したまま 1 度も書き換えていない表か（{@link #shareExtrasFrom}）。真なら
     * 値は親が解き終えた算出値なので、{@code var()} の置換・全域キーワード・単位の算出で見回らない（M5-8a）。
     */
    boolean extrasFromParent;

    StyleTable() {
        values = new String[ComputedStyle.CssPropertyId.count()];
    }

    /** {@code source} の複製。別の {@link StyleTable} やマップのどれでもよい。 */
    static StyleTable copyOf(Map<String, String> source) {
        StyleTable t = new StyleTable();
        if (source instanceof StyleTable other) {
            System.arraycopy(other.values, 0, t.values, 0, t.values.length);
            t.size = other.size;
            t.groupMask = other.groupMask;
            t.valuesViewport = other.valuesViewport;
            t.mayHaveShorthand = other.mayHaveShorthand;
            t.mayHaveWideKeyword = other.mayHaveWideKeyword;
            if (other.extras != null) {
                t.extrasFromParent = other.extrasFromParent;
                t.extras = other.extras;
                t.extrasShared = true;
                t.extrasViewport = other.extrasViewport;
                other.extrasShared = true;
            }
        } else {
            t.putAll(source);
        }
        return t;
    }

    /**
     * 空の表へ、親の算出スタイルの {@code --*} の表 {@code source}（変更されない表）を丸ごと共有して取り込む。{@code viewport} は
     * そのどれかの値がビューポート基準か（1 / 0。分からなければ -1）。
     */
    void shareExtrasFrom(Map<String, String> source, byte viewport) {
        extras = source;
        extrasShared = true;
        extrasFromParent = true;
        extrasViewport = viewport;
        size += source.size();
    }

    /** {@link #extras} を自分だけのものにする（共有中なら写す）。書く前に呼ぶ。 */
    private void ownExtras() {
        extrasFromParent = false;
        if (extrasShared) {
            extras = new LinkedHashMap<>(extras);
            extrasShared = false;
        }
    }

    /** どれかの値がビューポート基準か。 */
    boolean anyValueDependsOnViewport() {
        byte v = valuesViewport;
        if (v < 0) {
            v = 0;
            String[] arr = values;
            for (int i = 0; i < arr.length; i++) {
                String value = arr[i];
                if (value != null && ViewportUnits.inValue(value)) {
                    v = 1;
                    break;
                }
            }
            valuesViewport = v;
        }
        if (v == 1) return true;
        if (extras == null) return false;
        byte e = extrasViewport;
        if (e < 0) {
            e = 0;
            for (String value : extras.values()) {
                if (value != null && ViewportUnits.inValue(value)) {
                    e = 1;
                    break;
                }
            }
            extrasViewport = e;
        }
        return e == 1;
    }

    /** 添字（{@code CssPropertyId}）で直接書く。null は宣言の削除。 */
    void putById(int id, String value) {
        if (value != null && ValueComputer.CssWideKeyword.of(value) != null) mayHaveWideKeyword = true;
        putById(id, value, value != null && ViewportUnits.inValue(value));
    }

    /**
     * 添字で直接書く。{@code viewport} は値がビューポート基準か（{@link ViewportUnits#inValue}。宣言を解析したときに求めた答えを渡し、
     * 書くたびに値を走査し直さない）。前の値を消すときは答えを未確定に戻し、問われたときに走査する。
     */
    void putById(int id, String value, boolean viewport) {
        String prev = values[id];
        if (value == null) {
            if (prev != null) {
                size--;
                values[id] = null;
                if (valuesViewport == 1) valuesViewport = -1;
            }
            return;
        }
        if (prev == null) size++;
        values[id] = value;
        groupMask |= StyleProperties.groupBit(id);
        if (ComputedStyle.isShorthandId(id)) mayHaveShorthand = true;
        if (viewport) {
            valuesViewport = 1;
        } else if (valuesViewport == 1 && prev != null) {
            valuesViewport = -1;
        }
    }

    /** 添字で、まだ宣言が無いときだけ書く（{@code putIfAbsent}）。{@code viewport} は {@link #putById(int, String, boolean)}。 */
    void putIfAbsentById(int id, String value, boolean viewport) {
        if (values[id] == null && value != null) putById(id, value, viewport);
    }

    /** 添字の宣言の文字列（無ければ null）。 */
    String textById(int id) {
        return values[id];
    }

    @Override
    public int size() {
        return size;
    }

    @Override
    public boolean isEmpty() {
        return size == 0;
    }

    @Override
    public String get(Object key) {
        if (!(key instanceof String name)) return null;
        int id = ComputedStyle.CssPropertyId.of(name);
        if (id != ComputedStyle.CssPropertyId.NONE) return textById(id);
        return extras != null ? extras.get(name) : null;
    }

    @Override
    public boolean containsKey(Object key) {
        return get(key) != null;
    }

    @Override
    public String put(String key, String value) {
        int id = ComputedStyle.CssPropertyId.of(key);
        if (id != ComputedStyle.CssPropertyId.NONE) {
            String old = textById(id);
            putById(id, value);
            return old;
        }
        if (value == null) return remove(key);
        if (extras == null) {
            extras = new LinkedHashMap<>();
            extrasViewport = 0;
        } else {
            ownExtras();
        }
        String old = extras.put(key, value);
        if (old == null) size++;
        if (ViewportUnits.inValue(value)) {
            extrasViewport = 1;
        } else if (extrasViewport == 1 && old != null && ViewportUnits.inValue(old)) {
            extrasViewport = -1;
        }
        return old;
    }

    @Override
    public String remove(Object key) {
        if (!(key instanceof String name)) return null;
        int id = ComputedStyle.CssPropertyId.of(name);
        if (id != ComputedStyle.CssPropertyId.NONE) {
            String prev = values[id];
            if (prev != null) {
                values[id] = null;
                if (valuesViewport == 1 && ViewportUnits.inValue(prev)) valuesViewport = -1;
                size--;
                return prev;
            }
            return null;
        }
        if (extras == null) return null;
        if (!extras.containsKey(name)) return null;
        ownExtras();
        String old = extras.remove(name);
        if (old != null) {
            size--;
            if (extrasViewport == 1 && ViewportUnits.inValue(old)) extrasViewport = -1;
        }
        return old;
    }

    @Override
    public void clear() {
        valuesViewport = 0;
        java.util.Arrays.fill(values, null);
        extras = null;
        extrasShared = false;
        extrasFromParent = false;
        extrasViewport = 0;
        size = 0;
        groupMask = 0;
        mayHaveShorthand = false;
        mayHaveWideKeyword = false;
    }

    @Override
    public Set<Entry<String, String>> entrySet() {
        return new AbstractSet<>() {
            @Override
            public int size() {
                return size;
            }

            @Override
            public Iterator<Entry<String, String>> iterator() {
                return new Iterator<>() {
                    private int next = advance(0);
                    private int last = -1;
                    private Iterator<Entry<String, String>> extra;
                    private boolean inExtras;
                    private String lastExtraKey;

                    private int advance(int from) {
                        String[] v = values;
                        while (from < v.length && v[from] == null) from++;
                        return from;
                    }

                    @Override
                    public boolean hasNext() {
                        if (next < values.length) return true;
                        if (extra == null) {
                            extra = extras != null ? extras.entrySet().iterator() : java.util.Collections.emptyIterator();
                        }
                        return extra.hasNext();
                    }

                    @Override
                    public Entry<String, String> next() {
                        if (next < values.length) {
                            int id = next;
                            next = advance(id + 1);
                            last = id;
                            inExtras = false;
                            return new SimpleImmutableEntry<>(ComputedStyle.CssPropertyId.name(id), values[id]);
                        }
                        if (!hasNext()) throw new NoSuchElementException();
                        inExtras = true;
                        Entry<String, String> e = extra.next();
                        lastExtraKey = e.getKey();
                        return e;
                    }

                    @Override
                    public void remove() {
                        if (inExtras) {
                            extrasViewport = -1;
                            if (extrasShared) {
                                // 共有中の表を走査の途中で書き換えない。写しから消す（走査は元の表のまま続く）
                                if (lastExtraKey == null) throw new IllegalStateException();
                                ownExtras();
                                extras.remove(lastExtraKey);
                                lastExtraKey = null;
                            } else {
                                extra.remove();
                            }
                            size--;
                        } else {
                            if (last < 0 || values[last] == null) throw new IllegalStateException();
                            values[last] = null;
                            valuesViewport = -1;
                            size--;
                            last = -1;
                        }
                    }
                };
            }
        };
    }
}
