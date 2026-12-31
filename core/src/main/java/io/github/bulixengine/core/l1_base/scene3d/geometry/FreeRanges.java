package io.github.bulixengine.core.l1_base.scene3d.geometry;

import java.util.Arrays;

/** {@code [0, capacity)} の空いた区間の表（始まりの順。隣り合う空きは 1 つにまとめる）。大きさが足りている間は確保しない。 */
final class FreeRanges {
    /** 区間の大きさの刻み（少しだけ育つ形が、返した区間へ戻れるように切り上げる）。 */
    static final int GRAIN = 64;

    private final int capacity;
    private int[] at = new int[8], length = new int[8];
    private int count = 1;
    private int used;

    FreeRanges(int capacity) {
        this.capacity = capacity;
        length[0] = capacity;
    }

    int capacity() { return capacity; }

    /** 使っている大きさ（切り上げた後）。 */
    int used() { return used; }

    static int rounded(int n) { return Math.addExact(n, GRAIN - 1) & -GRAIN; }

    /** 大きさ {@code n} の区間を取る。空きが無ければ -1。 */
    int take(int n) {
        int need = rounded(n);
        for (int i = 0; i < count; i++) {
            if (length[i] < need) continue;
            int from = at[i];
            at[i] += need;
            length[i] -= need;
            if (length[i] == 0) remove(i);
            used += need;
            return from;
        }
        return -1;
    }

    /** {@link #take} で取った、始まり {@code from}・大きさ {@code n} の区間を返す。 */
    void give(int from, int n) {
        int need = rounded(n), i = 0;
        while (i < count && at[i] < from) i++;
        if (from < 0 || from + need > capacity || i > 0 && at[i - 1] + length[i - 1] > from || i < count && from + need > at[i]) {
            throw new IllegalArgumentException("not taken: " + from + " + " + n);
        }
        used -= need;
        boolean before = i > 0 && at[i - 1] + length[i - 1] == from, after = i < count && from + need == at[i];
        if (before) {
            length[i - 1] += need;
            if (after) {
                length[i - 1] += length[i];
                remove(i);
            }
        } else if (after) {
            at[i] = from;
            length[i] += need;
        } else {
            if (count == at.length) {
                at = Arrays.copyOf(at, count * 2);
                length = Arrays.copyOf(length, count * 2);
            }
            System.arraycopy(at, i, at, i + 1, count - i);
            System.arraycopy(length, i, length, i + 1, count - i);
            at[i] = from;
            length[i] = need;
            count++;
        }
    }

    private void remove(int i) {
        count--;
        System.arraycopy(at, i + 1, at, i, count - i);
        System.arraycopy(length, i + 1, length, i, count - i);
    }
}
