package io.github.bulixengine.demo.voxel;

/**
 * ブロックと持ち物の種類。{@code byte} の番号（{@link #AIR} ほか）で地形に入り、性質は {@link #of} で引く。
 *
 * @param name     持ち物の名前
 * @param shape    形
 * @param top      上・横・下の面の絵（{@link Tiles#id}）
 * @param hardness 素手で壊すのにかかる秒（負なら壊せない）
 * @param glow     出す光（0〜15）
 * @param drop     壊すと落ちる種類（{@link #AIR} なら何も落ちない）
 */
record Block(String name, Shape shape, int top, int side, int bottom, double hardness, int glow, int drop) {
    /** 形: 立方体・穴のある立方体（葉・ガラス）・交わる 2 枚の板（草花）・細い棒・水・置けない品物。 */
    enum Shape { NONE, CUBE, CUTOUT, CROSS, STICK, LIQUID, ITEM }

    static final int AIR = 0, GRASS = 1, DIRT = 2, STONE = 3, SAND = 4, LOG = 5, LEAF = 6, PLANK = 7, TORCH = 8, WATER = 9, COBBLE = 10, GRAVEL = 11,
            COAL_ORE = 12, IRON_ORE = 13, DIAMOND_ORE = 14, BEDROCK = 15, SANDSTONE = 16, SNOW = 17, BIRCH = 18, BIRCH_LEAF = 19, GLASS = 20, BRICK = 21,
            TALL_GRASS = 22, POPPY = 23, DANDELION = 24, CACTUS = 25, GLOWSTONE = 26, STONE_BRICK = 27, BOOKSHELF = 28, TNT = 29,
            COAL = 30, IRON = 31, DIAMOND = 32, MEAT = 33;

    private static final Block[] ALL = {
            new Block("空気", Shape.NONE, 0, 0, 0, -1, 0, AIR),
            cube("草ブロック", "grass_top", "grass_side", "dirt", 0.6, DIRT), cube("土", "dirt", 0.5, DIRT), cube("石", "stone", 1.5, COBBLE),
            cube("砂", "sand", 0.5, SAND), cube("オークの原木", "log_top", "log", "log_top", 1.2, LOG),
            new Block("オークの葉", Shape.CUTOUT, t("leaf"), t("leaf"), t("leaf"), 0.25, 0, AIR), cube("オークの板材", "plank", 1.0, PLANK),
            new Block("松明", Shape.STICK, t("torch"), t("torch"), t("torch"), 0.05, 14, TORCH),
            new Block("水", Shape.LIQUID, t("water"), t("water"), t("water"), -1, 0, AIR),
            cube("丸石", "cobble", 1.5, COBBLE), cube("砂利", "gravel", 0.6, GRAVEL), cube("石炭鉱石", "coal_ore", 2.0, COAL),
            cube("鉄鉱石", "iron_ore", 2.4, IRON), cube("ダイヤモンド鉱石", "diamond_ore", 3.0, DIAMOND), cube("岩盤", "bedrock", -1, AIR),
            cube("砂岩", "sandstone_top", "sandstone", "sandstone_top", 1.0, SANDSTONE), cube("雪の積もった土", "snow", "snow_side", "dirt", 0.6, DIRT),
            cube("シラカバの原木", "birch_top", "birch", "birch_top", 1.2, BIRCH),
            new Block("シラカバの葉", Shape.CUTOUT, t("birch_leaf"), t("birch_leaf"), t("birch_leaf"), 0.25, 0, AIR),
            new Block("ガラス", Shape.CUTOUT, t("glass"), t("glass"), t("glass"), 0.3, 0, GLASS), cube("レンガ", "brick", 1.6, BRICK),
            cross("草", "tall_grass", AIR), cross("ポピー", "poppy", POPPY), cross("タンポポ", "dandelion", DANDELION),
            cube("サボテン", "cactus_top", "cactus", "cactus_top", 0.5, CACTUS),
            new Block("グロウストーン", Shape.CUBE, t("glowstone"), t("glowstone"), t("glowstone"), 0.4, 15, GLOWSTONE),
            cube("石レンガ", "stone_brick", 1.6, STONE_BRICK), cube("本棚", "plank", "bookshelf", "plank", 1.0, BOOKSHELF),
            cube("TNT", "tnt_top", "tnt", "tnt_top", 0.05, TNT), item("石炭", "coal"), item("鉄の原石", "iron"), item("ダイヤモンド", "diamond"),
            item("生の肉", "meat")};

    static final int KINDS = ALL.length;

    static Block of(int kind) { return ALL[kind]; }

    /** 不透明な立方体か（隣の面を隠し、光を止める）。 */
    static boolean opaque(int kind) { return ALL[kind].shape == Shape.CUBE; }

    /** 体が当たるか。 */
    static boolean solid(int kind) { return ALL[kind].shape == Shape.CUBE || ALL[kind].shape == Shape.CUTOUT; }

    /** そのまま置き換えてよいか（空気・水・草）。 */
    static boolean replaceable(int kind) { return kind == AIR || kind == WATER || kind == TALL_GRASS; }

    static boolean placeable(int kind) { return kind != AIR && ALL[kind].shape != Shape.ITEM && ALL[kind].shape != Shape.LIQUID; }

    private static int t(String tile) { return Tiles.id(tile); }

    private static Block cube(String name, String tile, double hardness, int drop) { return cube(name, tile, tile, tile, hardness, drop); }

    private static Block cube(String name, String top, String side, String bottom, double hardness, int drop) {
        return new Block(name, Shape.CUBE, t(top), t(side), t(bottom), hardness, 0, drop);
    }

    private static Block cross(String name, String tile, int drop) { return new Block(name, Shape.CROSS, t(tile), t(tile), t(tile), 0.05, 0, drop); }

    private static Block item(String name, String tile) { return new Block(name, Shape.ITEM, t(tile), t(tile), t(tile), -1, 0, AIR); }
}
