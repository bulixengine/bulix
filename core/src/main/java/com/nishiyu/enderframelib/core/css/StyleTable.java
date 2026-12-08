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
    /** 物理のプロパティ（添字 {@code CssPropertyIndex.LOGICAL_FIRST} の手前まで）の宣言。 */
    SpecifiedValue[] values;
    /**
     * 論理プロパティ（添字 {@code LOGICAL_FIRST} 以降。M7-3a）の宣言。算出の前に {@link LogicalProperties#resolve} が物理へ写して外す。
     * 宣言が無ければ確保しない。
     */
    SpecifiedValue[] logical;
    /**
     * 論理の宣言があるときだけ、物理と論理の宣言を書いた順（{@link #seq} の通し番号。論理の宣言より前に書いた物理の宣言は 0）。
     * 同じ物理のプロパティへ写る論理と物理の宣言は、後に書いた方が勝つ（CSS Logical 1 §4・CSS Cascade 5 §6.4）。物理の側は論理から
     * 写りうるプロパティだけ（{@link LogicalProperties#targetSlot}）を覚える。
     */
    private int[] order;
    private int[] logicalOrder;
    private int seq;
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
    /**
     * 保留したショートハンドを書いた順（{@link Shorthands#position} ごとの通し番号。保留が無ければ確保しない）。重なるショートハンド
     * （{@code border-width} と {@code border-top}）は後に書いた方が勝つ（M8-4 ②。以前は展開の表の固定の順だった）。
     */
    int[] pendingOrder;
    private int pendingSeq;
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
        values = new SpecifiedValue[CssPropertyIndex.LOGICAL_FIRST];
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
        t.pendingOrder = pendingOrder != null ? pendingOrder.clone() : null;
        t.pendingSeq = pendingSeq;
        t.mayHaveWideKeyword = mayHaveWideKeyword;
        t.inheritDeps = inheritDeps;
        if (logical != null) {
            t.logical = logical.clone();
            t.logicalOrder = logicalOrder.clone();
            t.order = order.clone();
            t.seq = seq;
        }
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
        if (id < values.length) return values[id];
        return logical != null ? logical[id - values.length] : null;
    }

    /** 添字の宣言の文字列（無ければ null）。 */
    String textById(int id) {
        SpecifiedValue v = value(id);
        return v != null ? v.text : null;
    }

    /** 添字で書く。null は宣言の削除。論理の宣言があれば、書いた順を覚える。 */
    void put(int id, SpecifiedValue value) {
        SpecifiedValue[] slots = values;
        int at = id;
        if (id >= values.length) {
            if (logical == null) {
                if (value == null) return;
                logical = new SpecifiedValue[ComputedStyle.CssPropertyId.count() - values.length];
                logicalOrder = new int[logical.length];
                order = new int[LogicalProperties.targetCount()];
            }
            slots = logical;
            at = id - values.length;
        }
        SpecifiedValue prev = slots[at];
        if (prev != null) {
            size--;
            if (prev.viewport) viewportCount--;
        }
        slots[at] = value;
        if (value == null) return;
        if (logical != null) {
            if (slots == logical) logicalOrder[at] = ++seq;
            else if (LogicalProperties.targetSlot(at) >= 0) order[LogicalProperties.targetSlot(at)] = ++seq;
        }
        size++;
        if (value.viewport) viewportCount++;
        groupMask |= StyleProperties.groupBit(id);
        if (value.wide != null) mayHaveWideKeyword = true;
        if (value.hasVar && Shorthands.expands(id)) {
            pendingShorthand = true;
            if (pendingOrder == null) pendingOrder = new int[Shorthands.count()];
            pendingOrder[Shorthands.position(id)] = ++pendingSeq;
        }
    }

    /** 添字で、字句 {@code text} を型付きにして書く（null は削除）。 */
    void putText(int id, String text) {
        put(id, SpecifiedValue.of(id, text));
    }

    /** 添字で、まだ宣言が無いときだけ書く。 */
    void putIfAbsent(int id, SpecifiedValue value) {
        if (value(id) == null && value != null) put(id, value);
    }

    /** 添字 {@code id} の宣言を書いた順（論理の宣言が無ければ 0）。 */
    int orderOf(int id) {
        if (logical == null) return 0;
        if (id >= values.length) return logicalOrder[id - values.length];
        int slot = LogicalProperties.targetSlot(id);
        return slot >= 0 ? order[slot] : 0;
    }

    /** 宣言を、書いた順 {@code at} を保ったまま置き換える（{@code var()} の置き換え・保留したショートハンドの展開）。 */
    void replace(int id, SpecifiedValue value, int at) {
        put(id, value);
        if (logical == null) return;
        if (id >= values.length) logicalOrder[id - values.length] = at;
        else if (LogicalProperties.targetSlot(id) >= 0) order[LogicalProperties.targetSlot(id)] = at;
    }

    /** 論理の宣言 {@code k}（{@code LOGICAL_FIRST} からの位置）を物理の {@code physical} へ写す。物理の宣言が後なら物理のまま。 */
    void applyLogical(int k, int physical) {
        if (values[physical] == null || order[LogicalProperties.targetSlot(physical)] < logicalOrder[k]) put(physical, logical[k]);
    }

    /** 論理の宣言を全部外す（写し終えた・{@code all}）。 */
    void dropLogical() {
        if (logical == null) return;
        for (SpecifiedValue v : logical) {
            if (v == null) continue;
            size--;
            if (v.viewport) viewportCount--;
        }
        logical = null;
        logicalOrder = null;
        order = null;
        seq = 0;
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
        for (int id = 0; id < values.length; id++) {
            if (values[id] != null && PropertyRegistry.resetByAll(id)) remove(id);
        }
        dropLogical();
        if (extras == null) return;
        for (String key : extras.keySet().toArray(new String[0])) {
            if (!key.startsWith("--")) removeExtra(key);
        }
    }

    /** 論理の宣言（と書いた順の記録）を持つか。 */
    boolean hasLogical() {
        return logical != null;
    }

    /**
     * {@code all: revert}・{@code all: revert-layer}: {@link #clearForAll} の後に、巻き戻し先 {@code source} の宣言を、論理と物理の宣言を
     * 書いた順の前後を {@code source} のまま写す（M8-4 ③。以前は物理を全部書いてから論理を書いたので、写した論理がいつも後になり、
     * 巻き戻し先で後に書いた物理の宣言に勝っていた）。
     */
    void restoreAllFrom(StyleTable source) {
        int offset = seq; // 写した順は今までの宣言の後、この後に書く宣言の前（clearForAll の後なので通常は 0）
        for (int id = 0; id < source.values.length; id++) {
            if (source.values[id] != null && PropertyRegistry.resetByAll(id)) put(id, source.values[id]);
        }
        if (source.logical == null) return;
        for (int k = 0; k < source.logical.length; k++) {
            if (source.logical[k] != null) put(values.length + k, source.logical[k]);
        }
        for (int k = 0; k < logicalOrder.length; k++) {
            if (source.logical[k] != null) logicalOrder[k] = offset + source.logicalOrder[k];
        }
        for (int slot = 0; slot < order.length; slot++) {
            order[slot] = source.order[slot] == 0 ? 0 : offset + source.order[slot];
        }
        seq = offset + source.seq;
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
            Shorthands.Expansion e = Shorthands.expand(id, ParsedValue.parse(value));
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
        if (logical != null) {
            for (int k = 0; k < logical.length; k++) {
                if (logical[k] != null) out.put(ComputedStyle.CssPropertyId.name(values.length + k), logical[k].text);
            }
        }
        if (extras != null) out.putAll(extras);
        return Collections.unmodifiableMap(out);
    }

    /** 全部消す。 */
    void clear() {
        Arrays.fill(values, null);
        logical = null;
        logicalOrder = null;
        order = null;
        seq = 0;
        viewportCount = 0;
        extras = null;
        extrasShared = false;
        extrasFromParent = false;
        extrasViewport = 0;
        size = 0;
        groupMask = 0;
        pendingShorthand = false;
        pendingOrder = null;
        pendingSeq = 0;
        mayHaveWideKeyword = false;
        inheritDeps = 0;
    }

    @Override
    public String toString() {
        return toMap().toString();
    }
}
