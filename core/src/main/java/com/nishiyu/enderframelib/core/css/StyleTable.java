package com.nishiyu.enderframelib.core.css;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * カスケード・算出の作業用の宣言表（M5-8b で {@code Map<String, String>} をやめた）。登録済みプロパティの値は、解析のときに型付きに
 * した {@link SpecifiedValue} を {@link ComputedStyle} と同じ固定の添字（{@code CssPropertyId}）の配列に持つ。
 * {@code --*} と未登録の名前だけは、文字列のまま小さなマップ（{@link #extras}）に持つ（無ければ確保しない）。
 *
 * <p>名前で読み書きする口（{@link #get(String)}・{@link #put(String, String)}）はホストとテストのためのもので、書くときに値を型付きに
 * する（展開するショートハンドはその場でロングハンドへ展開する）。スレッドセーフではない（1 回のカスケードの中だけで使う）。</p>
 */
public final class StyleTable {
    SpecifiedValue[] values;
    Map<String, String> extras;
    /**
     * {@link #extras} を別の表と共有している（複製は書き込み時にコピーする）。{@code --*} などの添字を持たない宣言は、
     * 継承のたびに表ごと複製されるが、書き換えは稀なので、複製の時点では写さずに共有し、最初の書き込みで初めて写す。
     */
    private boolean extrasShared;
    /** {@link #extras} のどれかの値がビューポート基準か（1 = はい、0 = いいえ、-1 = 未確定）。 */
    byte extrasViewport = 0;
    /** {@link #values} のうちビューポート基準の値の数。 */
    private int viewportCount;
    int size;
    int groupMask;
    /** {@code var()} を含み、置き換えた後に展開するショートハンドが表にあるか（{@link Shorthands#expandPending}）。 */
    boolean pendingShorthand;
    /** 添字の値に CSS 全域キーワード（{@code inherit} など）を書いたことがあるか（消しても戻さない。偽なら算出は見回らない）。 */
    boolean mayHaveWideKeyword;
    /**
     * {@link #extras} が、親の算出スタイルの {@code --*} を共有したまま 1 度も書き換えていない表か（{@link #shareExtrasFrom}）。真なら
     * 値は親が解き終えた算出値なので、{@code var()} の置換・全域キーワード・単位の算出で見回らない（M5-8a）。
     */
    boolean extrasFromParent;
    /** カスケードが見つけた、親の値に依る宣言の印（{@link InheritanceRecipe}。論理プロパティを写したなど）。 */
    int inheritDeps;

    StyleTable() {
        values = new SpecifiedValue[ComputedStyle.CssPropertyId.count()];
    }

    /** 名前と値の組から作る（ホスト・テスト・派生スタイルの入口。値はここで型付きにし、ショートハンドは展開する）。 */
    public static StyleTable fromMap(Map<String, String> source) {
        StyleTable t = new StyleTable();
        if (source != null) source.forEach(t::put);
        return t;
    }

    /** 独立した複製（{@code --*} の表は書き込み時に写す）。 */
    StyleTable copy() {
        StyleTable t = new StyleTable();
        System.arraycopy(values, 0, t.values, 0, values.length);
        t.size = size;
        t.groupMask = groupMask;
        t.viewportCount = viewportCount;
        t.pendingShorthand = pendingShorthand;
        t.mayHaveWideKeyword = mayHaveWideKeyword;
        t.inheritDeps = inheritDeps;
        if (extras != null) {
            t.extrasFromParent = extrasFromParent;
            t.extras = extras;
            t.extrasShared = true;
            t.extrasViewport = extrasViewport;
            extrasShared = true;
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
        if (extras == null) {
            extras = new LinkedHashMap<>();
            extrasShared = false;
            extrasViewport = 0;
        } else if (extrasShared) {
            extras = new LinkedHashMap<>(extras);
            extrasShared = false;
        }
    }

    /** どれかの値がビューポート基準か。 */
    boolean anyValueDependsOnViewport() {
        if (viewportCount > 0) return true;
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

    // ---- 添字で読み書きする口（エンジンの中） ----

    SpecifiedValue value(int id) {
        return values[id];
    }

    /** 添字の宣言の文字列（無ければ null）。 */
    String textById(int id) {
        SpecifiedValue v = values[id];
        return v != null ? v.text : null;
    }

    /** 添字で書く。null は宣言の削除。 */
    void put(int id, SpecifiedValue value) {
        SpecifiedValue prev = values[id];
        if (prev != null) {
            size--;
            if (prev.viewport) viewportCount--;
        }
        values[id] = value;
        if (value == null) return;
        size++;
        if (value.viewport) viewportCount++;
        groupMask |= StyleProperties.groupBit(id);
        if (value.wide != null) mayHaveWideKeyword = true;
        if (value.hasVar && Shorthands.expands(id)) pendingShorthand = true;
    }

    /** 添字で、字句 {@code text} を型付きにして書く（null は削除）。 */
    void putText(int id, String text) {
        put(id, SpecifiedValue.of(id, text));
    }

    /** 添字で、まだ宣言が無いときだけ書く。 */
    void putIfAbsent(int id, SpecifiedValue value) {
        if (values[id] == null && value != null) put(id, value);
    }

    void remove(int id) {
        put(id, null);
    }

    /** 添字を持たない宣言（{@code --*} と未登録の名前）の値。 */
    String custom(String name) {
        return extras != null ? extras.get(name) : null;
    }

    void putExtra(String name, String value) {
        if (value == null) {
            removeExtra(name);
            return;
        }
        ownExtras();
        String old = extras.put(name, value);
        if (old == null) size++;
        if (ViewportUnits.inValue(value)) {
            extrasViewport = 1;
        } else if (extrasViewport == 1 && old != null && ViewportUnits.inValue(old)) {
            extrasViewport = -1;
        }
    }

    void removeExtra(String name) {
        if (extras == null || !extras.containsKey(name)) return;
        ownExtras();
        String old = extras.remove(name);
        if (old != null) {
            size--;
            if (extrasViewport == 1 && ViewportUnits.inValue(old)) extrasViewport = -1;
        }
    }

    /** {@code --*} と {@code direction} のほかの宣言を全部消す（{@code all}）。 */
    void clearForAll() {
        int direction = CssPropertyIndex.DIRECTION;
        for (int id = 0; id < values.length; id++) {
            if (id != direction && values[id] != null) remove(id);
        }
        if (extras == null) return;
        for (String key : extras.keySet().toArray(new String[0])) {
            if (!key.startsWith("--")) removeExtra(key);
        }
    }

    // ---- 名前で読み書きする口（ホスト・テスト） ----

    /** 宣言の文字列（無ければ null）。 */
    public String get(String name) {
        int id = ComputedStyle.CssPropertyId.of(name);
        if (id != ComputedStyle.CssPropertyId.NONE) return textById(id);
        return custom(name);
    }

    public boolean containsKey(String name) {
        return get(name) != null;
    }

    /**
     * 名前で書く（null は削除）。展開するショートハンドは、その場でロングハンドへ展開して書く（先に書いたロングハンドを消してから。
     * {@code var()} を含む値は置き換えた後に展開する）。
     */
    public void put(String name, String value) {
        int id = ComputedStyle.CssPropertyId.of(name);
        if (id == ComputedStyle.CssPropertyId.NONE) {
            putExtra(name, value);
            return;
        }
        if (value == null) {
            remove(id);
            return;
        }
        if (Shorthands.expands(id) && !Substitutions.resolvable(value)) {
            Shorthands.Expansion e = Shorthands.expand(id, value);
            if (e.isEmpty()) return;
            clearSubproperties(name);
            remove(id);
            writeAll(e);
            return;
        }
        if (Shorthands.expands(id)) clearSubproperties(name);
        put(id, SpecifiedValue.of(id, value));
    }

    /** 展開した結果を書く（ロングハンドは宣言の順に後勝ち）。 */
    void writeAll(Shorthands.Expansion e) {
        int[] ids = e.ids();
        SpecifiedValue[] vs = e.values();
        for (int k = 0; k < ids.length; k++) {
            if (ids[k] >= 0) put(ids[k], vs[k]);
            else putExtra(e.names()[k], vs[k].text);
        }
    }

    private void clearSubproperties(String shorthand) {
        for (String sub : PropertyRegistry.subproperties(shorthand)) {
            int sid = ComputedStyle.CssPropertyId.of(sub);
            if (sid >= 0) remove(sid);
            else removeExtra(sub);
        }
    }

    public void remove(String name) {
        int id = ComputedStyle.CssPropertyId.of(name);
        if (id != ComputedStyle.CssPropertyId.NONE) remove(id);
        else removeExtra(name);
    }

    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    /** 宣言の写し（登録順 → 添字を持たない宣言の挿入順）。読むだけの口で、表とは結ばれない。 */
    public Map<String, String> toMap() {
        Map<String, String> out = new LinkedHashMap<>();
        for (int id = 0; id < values.length; id++) {
            if (values[id] != null) out.put(ComputedStyle.CssPropertyId.name(id), values[id].text);
        }
        if (extras != null) out.putAll(extras);
        return Collections.unmodifiableMap(out);
    }

    /** 全部消す。 */
    void clear() {
        Arrays.fill(values, null);
        viewportCount = 0;
        extras = null;
        extrasShared = false;
        extrasFromParent = false;
        extrasViewport = 0;
        size = 0;
        groupMask = 0;
        pendingShorthand = false;
        mayHaveWideKeyword = false;
        inheritDeps = 0;
    }

    @Override
    public String toString() {
        return toMap().toString();
    }
}
