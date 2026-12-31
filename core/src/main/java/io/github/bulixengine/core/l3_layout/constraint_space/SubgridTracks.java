package io.github.bulixengine.core.l3_layout.constraint_space;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 親がサブグリッドの項目へ渡す、共有する軸（共有しない軸は null）。 */
public record SubgridTracks(SubgridTracks.Axis cols, SubgridTracks.Axis rows) {
    /**
     * 共有する 1 軸: 線の名前（またがる数 + 1 本）・親の gap・親が決めたトラックの寸法（まだ決まっていなければ null）。値等価。
     */
    public record Axis(List<List<String>> names, float parentGap, float[] sizes) {
        public int span() {
            return names.size() - 1;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Axis a && names.equals(a.names) && Float.compare(parentGap, a.parentGap) == 0
                    && Arrays.equals(sizes, a.sizes);
        }

        @Override
        public int hashCode() {
            return (names.hashCode() * 31 + Float.hashCode(parentGap)) * 31 + Arrays.hashCode(sizes);
        }

        /** 向きを逆にした軸（線の名前とトラックの寸法を逆の順に）。 */
        public Axis reversed() {
            List<List<String>> n = new ArrayList<>(names);
            java.util.Collections.reverse(n);
            float[] z = null;
            if (sizes != null) {
                z = new float[sizes.length];
                for (int i = 0; i < z.length; i++) z[i] = sizes[sizes.length - 1 - i];
            }
            return new Axis(List.copyOf(n), parentGap, z);
        }
    }
}
