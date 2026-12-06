package com.nishiyu.enderframelib.demo;

import com.nishiyu.enderframelib.api.dom.Document;
import com.nishiyu.enderframelib.api.dom.Element;
import com.nishiyu.enderframelib.api.ui.State;
import com.nishiyu.enderframelib.api.ui.VNode;
import com.nishiyu.enderframelib.common.StandaloneHost;
import com.nishiyu.enderframelib.common.StandaloneViewer;

import java.nio.file.Path;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.IntConsumer;

import static com.nishiyu.enderframelib.api.ui.UI.*;

/**
 * Showcase とは別の、測定向けのテストサイト。アニメーション主体の Showcase に対し、こちらは
 * 「長いスクロール・多数のカード（flex-wrap）・文字の多い箱・毎秒の一部書き換え」というレイアウト／文字寄りの負荷。
 *
 * <p>軽量な pure-Java DOM ビルダーと {@link State} バインディング ({@link com.nishiyu.enderframelib.api.ui.UI})
 * で記述されています。</p>
 *
 * <pre>
 * ./gradlew :core-desktop:runCatalog                         窓で表示（-Dcatalog.items=N で件数、既定 3000）
 * ./gradlew :core-desktop:runCatalog --args="true"           可変ウィンドウで表示（最大化・マウスリサイズ可）
 * ./gradlew :core-desktop:runCatalog --args="1280 800 true"  幅・高さ・可変ウィンドウを指定
 * ./gradlew :core-desktop:runCatalog --args="--png out.png"  窓なしで PNG
 * </pre>
 */
public final class CatalogApp {
    private CatalogApp() {}

    public static void main(String[] args) throws Exception {
        Path html = Path.of("core/demo/resources/catalog.html");
        List<String> a = new ArrayList<>(List.of(html.toString()));

        // 画面サイズ（幅・高さ）と可変ウィンドウ（true指定: 最大化・マウスリサイズを許可。argsでfalse指定された場合は可変しない）
        boolean sized = args.length >= 2 && args[0].matches("[0-9]+") && args[1].matches("[0-9]+");
        boolean hasResizable = sized
                ? (args.length >= 3 && ("true".equalsIgnoreCase(args[2]) || "false".equalsIgnoreCase(args[2])))
                : (args.length >= 1 && ("true".equalsIgnoreCase(args[0]) || "false".equalsIgnoreCase(args[0])));
        boolean resizable = hasResizable ? Boolean.parseBoolean(sized ? args[2] : args[0]) : true;

        int pos = 0;
        if (sized) {
            a.add(args[0]);
            a.add(args[1]);
            pos = 2;
        } else {
            a.addAll(List.of("1280", "800"));
        }

        a.add(String.valueOf(resizable));
        if (hasResizable) {
            pos++;
        }

        for (int i = pos; i < args.length; i++) {
            a.add(args[i]);
        }

        StandaloneViewer.launch(a.toArray(new String[0]), CatalogApp::wire);
    }

    private record CardProps(
            String name,
            String kind,
            String category,
            String hue,
            State<Integer> price,
            State<Integer> stock,
            State<Boolean> flashed,
            State<Boolean> visible
    ) {}

    /**
     * 単一のカタログカードを構築するビルダー。
     */
    /** 種類ごとのカテゴリー（サイドバーのチェックボックスに対応）。 */
    private static final Map<String, String> CATEGORY = Map.of(
            "Pickaxe", "Tools", "Lantern", "Tools", "Compass", "Tools", "Shield", "Tools",
            "Obsidian", "Blocks", "Barrel", "Blocks",
            "Bread", "Food",
            "Elytra", "Rare");

    /** 種類ごとの詳しい説明（モーダルに出す）。 */
    private static final Map<String, String> DETAIL = Map.of(
            "Pickaxe", "Forged from tempered iron with a hickory handle. Breaks stone and ore quickly and holds its edge through long mining sessions.",
            "Lantern", "A wind-proof lantern that burns for hours on a single charge of oil. Hang it from a ceiling or set it on any solid block.",
            "Compass", "Always points toward your spawn point. Brass casing, glass face, and a needle that never sticks, even deep underground.",
            "Bread", "Freshly baked from three bundles of wheat. Restores a fair amount of hunger and stacks neatly in your pack.",
            "Obsidian", "Formed where water meets lava. Nearly immune to explosions and the essential frame material for nether portals.",
            "Shield", "Oak planks bound with an iron rim. Blocks incoming melee and arrow damage when raised; can be decorated with a banner.",
            "Elytra", "Rare wings recovered from the end cities. Glide great distances from any height; pairs well with firework rockets.",
            "Barrel", "A sturdy storage barrel with 27 slots. Unlike a chest, it opens even with a block directly on top of it.");

    private static String shortDesc(int index, CardProps props) {
        return "Item " + index + ": a sturdy " + props.kind().toLowerCase()
                + " crafted for long expeditions, with enough text here to wrap across several lines.";
    }

    private static VNode Card(int index, CardProps props, IntConsumer onOpen) {
        var desc = shortDesc(index, props);
        var isLow = props.stock().map(s -> s < 8);

        return div(
                className("card", when("flash", props.flashed())),
                show(props.visible()),
                onClick(e -> onOpen.accept(index)),
                div(className("thumb"), style("background", props.hue())),
                div(className("body"),
                        div(className("name"), props.name()),
                        div(className("desc"), desc),
                        div(className("row"),
                                span(className("price"), props.price().map(p -> "$" + p)),
                                span(className("badge", when("low", isLow)), props.stock().map(s -> "stock " + s))
                        )
                )
        );
    }

    static void wire(StandaloneHost view) {
        var rnd = new Random(7);
        int n = Integer.getInteger("catalog.items", 3000);
        String[] kinds = {"Pickaxe", "Lantern", "Compass", "Bread", "Obsidian", "Shield", "Elytra", "Barrel"};
        String[] hues = {"#fca5a5", "#fcd34d", "#86efac", "#93c5fd", "#c4b5fd", "#f9a8d4"};

        Document doc = view.document();

        // 1. リアクティブな状態と DOM バインド
        var count = State.of(n);
        var clock = State.of("--:--:--");
        var updates = State.of(0);
        var ticker = State.of("");

        bindText(byId(doc, "count"), count);
        bindText(byId(doc, "clock"), clock);
        bindText(byId(doc, "updates"), updates);
        bindText(byId(doc, "ticker"), ticker);

        // 2. カード状態モデルの生成と #list への描画
        var cards = map(n, i -> {
            String kind = kinds[i % kinds.length];
            return new CardProps(
                    kind + " #" + (1000 + i),
                    kind,
                    CATEGORY.get(kind),
                    hues[i % hues.length],
                    State.of(5 + rnd.nextInt(995)),
                    State.of(rnd.nextInt(50)),
                    State.of(false),
                    State.of(true)
            );
        });

        // 2b. 商品説明のモーダル。開いている間は選んだカードの値をモーダル用の状態へ写す
        var modalOpen = State.of(false);
        var selected = new int[]{-1};
        var mName = State.of("");
        var mCategory = State.of("");
        var mHue = State.of("#e5e7eb");
        var mDesc = State.of("");
        var mPrice = State.of(0);
        var mStock = State.of(0);
        Runnable syncModal = () -> {
            if (selected[0] < 0) return;
            var c = cards.get(selected[0]);
            mPrice.set(c.price().get());
            mStock.set(c.stock().get());
        };
        IntConsumer openModal = i -> {
            var c = cards.get(i);
            selected[0] = i;
            mName.set(c.name());
            mCategory.set(c.category());
            mHue.set(c.hue());
            mDesc.set(DETAIL.get(c.kind()) + " " + shortDesc(i, c));
            syncModal.run();
            modalOpen.set(true);
        };
        Runnable closeModal = () -> {
            selected[0] = -1;
            modalOpen.set(false);
        };

        render(byId(doc, "list"),
                map(n, i -> Card(i, cards.get(i), openModal))
        );

        // 背景のクリックで閉じる。中身のクリックは先に（バブリングの内側で）印を立て、背景では閉じない。
        // display で消さずに .open の有無で切り替え、opacity と transform のトランジションでイージングして出し入れする
        // （閉じている間は透明で pointer-events: none なので、下のカードのクリックを妨げない）
        var insideClick = new boolean[]{false};
        mount(doc.getBody(),
                div(className("modal-backdrop", when("open", modalOpen)),
                        onClick(e -> {
                            if (!insideClick[0]) closeModal.run();
                            insideClick[0] = false;
                        }),
                        div(className("modal"),
                                onClick(e -> insideClick[0] = true),
                                div(className("thumb"), style("background", mHue)),
                                div(className("body"),
                                        div(className("head"),
                                                h2(className("name"), mName),
                                                span(className("cat"), mCategory)
                                        ),
                                        p(className("desc"), mDesc),
                                        div(className("row"),
                                                span(className("price"), mPrice.map(v -> "$" + v)),
                                                span(className("badge", when("low", mStock.map(v -> v < 8))),
                                                        mStock.map(v -> "stock " + v)),
                                                button(onClick(e -> closeModal.run()), "Close")
                                        )
                                )
                        )
                )
        );

        // 3. タイマー更新ループ (毎秒クロック更新 + ランダム 10 枚の価格/在庫更新 + 6 枚フラッシュ)
        var timeFmt = DateTimeFormatter.ofPattern("HH:mm:ss");
        var flashed = new int[6];
        Arrays.fill(flashed, -1);

        view.timers().setInterval(() -> {
            clock.set(LocalTime.now().format(timeFmt));

            for (int i = 0; i < 10; i++) {
                var card = cards.get(rnd.nextInt(n));
                card.price().set(5 + rnd.nextInt(995));
                card.stock().set(rnd.nextInt(50));
                updates.update(u -> u + 1);
            }
            syncModal.run();

            for (int i = 0; i < flashed.length; i++) {
                if (flashed[i] >= 0) cards.get(flashed[i]).flashed().set(false);
                flashed[i] = rnd.nextInt(n);
                cards.get(flashed[i]).flashed().set(true);
            }
        }, 1000);

        // 4. 絞り込み: 検索窓（名前）とカテゴリーのチェックボックスの両方を満たすカードだけを出す
        var query = new String[]{""};
        Map<String, Element> categoryBoxes = Map.of(
                "Tools", byId(doc, "cat-tools"),
                "Blocks", byId(doc, "cat-blocks"),
                "Food", byId(doc, "cat-food"),
                "Rare", byId(doc, "cat-rare"));
        Runnable applyFilter = () -> {
            String lower = query[0];
            int shown = 0;
            for (var card : cards) {
                boolean nameHit = lower.isEmpty() || card.name().toLowerCase().contains(lower);
                boolean catHit = categoryBoxes.get(card.category()).hasAttribute("checked");
                boolean hit = nameHit && catHit;
                card.visible().set(hit);
                if (hit) shown++;
            }
            ticker.set(shown + " / " + n + " match");
            count.set(shown);
        };
        onInputValue(byId(doc, "q"), input -> {
            query[0] = input.trim().toLowerCase();
            applyFilter.run();
        });
        for (var box : categoryBoxes.values()) {
            onChange(box, e -> applyFilter.run());
        }
        applyFilter.run();
    }
}
