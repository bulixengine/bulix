package com.nishiyu.enderframelib.core.paint.model;

import com.nishiyu.enderframelib.core.kernel.memory.AtomTable;

/**
 * 描く項目の鍵（M3b-4.30c で値の項目 {@code DisplayItem} から移した。計画書 §3.4）: 節の番号と部品の番号から作る鍵（{@code nodeHandle << 16 | part}）と、
 * 文字列から作る鍵（{@link #STRING_KEY_BIT} を立てた原子の番号）。補間の状態・ホストの中身・描かない節の判定・当たり判定が項目を鍵で引く。
 * 鍵は項目ごとに一意ではない（同じ部品の断片は同じ鍵）。
 *
 * <p>部品の番号の領域（戦略 T2 / P0-3）:
 * <ul>
 *   <li>{@code 0x0000〜0x6FFF}: テキスト断片（fragIds: 0〜28671）</li>
 *   <li>{@code 0x7000〜0x7FFF}: 主要部品（節自身・背景・枠線・フォーム・メディア・背景レイヤー）</li>
 *   <li>{@code 0x8000〜0xBFFF}: 装飾断片（インライン断片・枠線角丸）</li>
 *   <li>{@code 0xC000〜0xDFFF}: 外側の影</li>
 *   <li>{@code 0xE000〜0xFFFF}: 内側の影</li>
 * </ul>
 */
public final class PaintKeys {
    private PaintKeys() {
    }

    /**
     * 文字列から作る鍵の印（M3b-4b-1）。節の番号と部品から作る鍵（最大でも 2^47 未満）と値の範囲を分ける。以前は文字列の番号をそのまま
     * 鍵にしていたので、番号が 65,536 を超えると節の鍵と衝突し得た。
     */
    public static final long STRING_KEY_BIT = 1L << 62;

    public static final int PART_NODE = 0x7000;
    public static final int PART_BG = 0x7001;
    public static final int PART_BORDER = 0x7002;
    public static final int PART_INPUT = 0x7003;
    public static final int PART_CHECKBOX = 0x7004;
    public static final int PART_RADIO = 0x7005;
    public static final int PART_SELECT = 0x7006;
    public static final int PART_TEXTAREA = 0x7007;
    public static final int PART_CANVAS = 0x7008;
    public static final int PART_SCENE = 0x7009;
    public static final int PART_MEDIA = 0x700A;
    public static final int PART_PLACEHOLDER = 0x700B;
    public static final int PART_SCROLLBAR_V = 0x700C;
    public static final int PART_SCROLLBAR_H = 0x700D;
    public static final int PART_SCROLLBAR_TRACK_V = 0x700E;
    public static final int PART_SCROLLBAR_TRACK_H = 0x700F;
    public static final int PART_PROGRESS = 0x7010;
    public static final int PART_CIRCLE_BORDER = 0x7011;
    public static final int PART_BORDER_TOP = 0x7012;
    public static final int PART_BORDER_RIGHT = 0x7013;
    public static final int PART_BORDER_BOTTOM = 0x7014;
    public static final int PART_BORDER_LEFT = 0x7015;
    public static final int PART_GHOST_IMAGE = 0x7016;
    public static final int PART_BGL_FALLBACK = 0x7017;
    public static final int PART_SCROLLBAR_NODE_V = 0x7018;
    public static final int PART_SCROLLBAR_NODE_H = 0x7019;
    public static final int PART_SCROLL_CONTENT = 0x701A;
    public static final int PART_BGL_BASE = 0x7100;
    public static final int PART_BORDER_ROUND_BASE = 0x7180;
    public static final int PART_BORDER_IMAGE_BASE = 0x7200;

    /**
     * 描画 ID を密な {@code long} の鍵へ写す。実体はカーネルの {@link AtomTable}（プロセス共有の文字列 → 整数 ID の辞書）。同じ文字列は常に同じ鍵、
     * 異なる文字列は異なる鍵。{@code null} と空文字列は 0（未割り当て）。
     */
    public static long keyOf(String id) {
        int atom = AtomTable.shared().intern(id);
        return atom == AtomTable.NONE ? 0L : STRING_KEY_BIT | atom;
    }

    /** 節の番号 {@code nodeHandle} と部品の番号 {@code partOrdinal}（0〜65535）から作る鍵（文字列を作らない。番号が 0 以下なら 0）。 */
    public static long keyOf(int nodeHandle, int partOrdinal) {
        if (nodeHandle <= 0) return 0L;
        return (((long) nodeHandle) << 16) | (partOrdinal & 0xFFFFL);
    }

    /** 節自身（錨）の鍵。 */
    public static long nodeKeyOf(int nodeHandle) {
        return keyOf(nodeHandle, PART_NODE);
    }

    /** 節の背景矩形（{@code _bg}）の鍵。 */
    public static long bgKeyOf(int nodeHandle) {
        return keyOf(nodeHandle, PART_BG);
    }

    /** 鍵の節の番号（{@link #keyOf(int, int)} で作った鍵だけ）。 */
    public static int nodeHandleOf(long key) {
        return (int) (key >>> 16);
    }

    /** 鍵の部品の番号（{@link #keyOf(int, int)} で作った鍵だけ）。 */
    public static int partOrdinalOf(long key) {
        return (int) (key & 0xFFFFL);
    }
}
