# テストの監査（2026-12-16）: WPT と重なるテスト・重ならないテスト

問い: WPT（段の全件 11,349 本の真の合格とスモークの組 756 本）がある今、`:core` の単体テスト（683 クラス・103,635 行）のうちコード規則系以外は意味が少ないか。

**答え: 少ないのは一部。** WPT が実行する本体の行は 59% にとどまり、34% の行は単体テストだけが実行している。WPT と重なっているのは、静的なレイアウト・CSS の領域にほぼ限られる。そこの 17 クラスは、変異で確かめたうえで消せる候補（初版の 24 から訂正）。別に 49 クラスをメソッド単位で削れる。ほかに、計画書の運用ルール 6 と食い違う「旧実装との照合」が 9 クラスある。

全クラスの表は [`test-audit-2026-12-16.tsv`](test-audit-2026-12-16.tsv)（区分・カバレッジ・理由）。

## 方法

1. **分類**: 683 クラスを 10 の分類に分けた。分類は RULE / INC / API / BACKEND / COMPONENT / STATIC / PARSE / INTERNAL / PERF / INFRA。javadoc・`@Test` のメソッド名・アサーションの対象から判定し、回帰カタログの参照数を数えた。分類はサブエージェントが読んで付けたもので、多くはメソッド名と javadoc からの判定。
2. **カバレッジ**: JaCoCo 0.8.14 で 2 つを測った。1 つは `:core:test` 全件のテストのクラスごとの実行行。もう 1 つは `:core:wptTiers`（段の全件。子の JVM を含む）と `WptSmokeTest` を合わせた WPT の実行行。テストのクラスごとに次の 2 つを数えた。
   - 「WPT が通らない行」: そのクラスが実行し、WPT が実行しない行。
   - 「WPT にも他のテストにも無い行」: そのうち、ほかのどの単体テストも実行しない行。
3. **変異（見本 1 件）**: 回帰カタログにある transform-origin のキーワードの軸の不具合を本体に戻した。そのうえで、WPT が気づくかを確かめた。

テストの道具が使う行（ビットマップの書体・シーンの走査など）は、それだけで「WPT が通らない行」を 50〜60 行ほど生む（`EmptyCellsTest` で確認）。**60 行前後以下は、WPT に包含されているとみなしてよい。**

## 数字

| | 行 | 割合 |
|---|---:|---:|
| 本体の実行できる行 | 74,727 | 100% |
| WPT が実行する | 44,056 | 59% |
| 単体テストが実行する | 68,702 | 92% |
| **単体テストだけが実行する** | **25,362** | **34%** |
| どちらも実行しない | 5,309 | 7% |

WPT（段の全件）が実行する割合を領域ごとに見ると、次のとおり。スモークの組が段の全件に足す行は 14 行だけ。

- レイアウト（`core.layout.fragment`）: 97%（7,900 行中 7,687 行）
- `core.css`: 81%
- 描画（`core.paint`・`paint.scene`・`paint.software`）: 68〜77%
- `core.dom.node`: 22%
- 0%: `paint.gpu`・`media.*`・`api.*`・`kernel.gpu`・`scene3d`

分類ごとの規模とカバレッジ:

| 分類 | クラス | 行数 | 実行時間* | WPT が通らない行（合計） |
|---|---:|---:|---:|---:|
| INC（増分・動的） | 95 | 16,003 | 356 s | 100,204 |
| API | 109 | 18,195 | 261 s | 86,278 |
| BACKEND | 50 | 8,015 | 198 s | 48,291 |
| COMPONENT | 95 | 13,413 | 24 s | 25,137 |
| INTERNAL | 102 | 12,971 | 54 s | 18,535 |
| STATIC | 125 | 19,065 | 8 s | 14,689 |
| PARSE | 35 | 4,830 | 9 s | 4,595 |
| RULE | 31 | 6,056 | 84 s | 1,203 |
| PERF・INFRA | 41 | 5,087 | 171 s | 30,238 |

\* JaCoCo を入れた計測の実行。絶対値は遅いが、比率は参考になる。WPT と重なる STATIC・PARSE は、行数では 23% あるが、時間では約 1.5%。**消しても速くはならない。得られるのは保守の手間が減ることだけ。**

## 区分ごとの結論

### A 変異で確かめてから削除（18 クラス）

STATIC・PARSE のクラスで、WPT が通らない行が 0〜62 行（道具の分だけ）、ほかに無い行も 0〜4 行。

**訂正（同日、Codex の監査 `README.md` との照合）**: 初版では 24 クラスを「削除候補」とし、カタログに無い 17 クラスを「そのまま消してよい」と書いた。これは言い過ぎだった。行を通ることは、同じ値を検査していることを意味しない。次の 6 クラスは残す（主張をコードで確かめた）。

- `WptCssSyntaxBehaviorTest`: `WptManifestTest` が型を直接参照しており、消すとコンパイルが通らない。段（`tiers.txt`）に css-syntax は入っておらず、代わりの WPT が無い。行は通るが、同じ構文の例を検査していない。
- `SubpixelGeometryTest`: 丸める前の 50.5px を検査する。画素の比較では丸めた後の結果しか見えない。
- `StickyPositionTest`: スクロールする前の静的な位置と、絶対配置の包含ブロックを数値で検査する。WPT の sticky のテストの多くは、スクロールのために script を使う。
- `TransformOriginKeywordTest`: 下の変異の見本のとおり、常時回る組で気づくのはこのテストだけ。
- `TransformsTest`: 行列の各成分の数値を検査する。
- `InlineBoxSpanTest`: 書体の寸法から計算した断片の端を検査する。

`PseudoRuleIndexTest` は消さず、内部 ID の接尾辞を固定している部分だけを書き直す。残る 17 クラスも、不具合を変異で戻して WPT の側で落ちることを確かめるまでは消さない。

- **カタログに無い（11）**: `TransformParseTest`・`GridAutoFitTest`・`R9MiscLayoutTest`・`TablePercentColumnTest`・`AspectRatioTest`・`ClipPathPositionTest`・`FieldsetLegendTest`・`OrthogonalSizingTest`・`FloatIntrusionTest`・`WhitespaceAndFloatFragmentsTest`・`EmptyCellsTest`
- **カタログにある（6）**: カタログの行を、変異で落ちることを確かめた WPT のテストへ付け替えてから消す。
  - `MulticolOutOfFlowSplitTest`・`MulticolNestedRemainderTest`・`MulticolPushedFloatTest`・`MulticolSliceEdgesTest`
  - `FormattingContextTest`・`WptLayoutFixesTest`

**変異の見本**: `TransformOriginKeywordTest` が守る不具合（1 語の `top`・`bottom` を横に読む）を戻して確かめた。結果は次のとおり。

- `css-transforms` の 44 本の transform-origin のテストは全部合格のままだった。
- 落ちたのは 3D の `transform3d-preserve3d-013.html`（`transform-origin: top` を使う）の 1 本だけ。このテストはスモークの組に入っていない。

つまり WPT は**段の全件（夜間・手元）でなら気づくが、偶然で、常時回る組では気づかない**。カタログを付け替えるときは、次のどちらかが要る。

- 該当の WPT のテストをスモークの組へ入れる。
- その不具合を変異で戻して、WPT の側で落ちることを 1 件ずつ確かめる。

分類では WPT-DUP だったが残すもの（2 クラス）:

- `QuotesTest`: WPT の外の行が 180 行ある。DOM の変更（`TreeOps`・`StyleInvalidation`）の後の引用符を見ている。
- `EllipticalCornersTest`: `BoxDecorations` の 46 行を WPT が通らない。

### B メソッド単位で削る（49 クラス・6,429 行）

静的な部分は WPT と重なるが、回帰カタログの行や増分の比較のメソッドを含むクラス。クラスごと消せないので、静的なメソッドだけを削る。WPT が通らない行はどれも 70 行以下。

- 段組（multicol）: `MulticolTest`・`MulticolSpanner*`・`MulticolNested*`・`MulticolParallelFlowTest`・`MulticolFormattingContextsTest` など
- grid: `Grid*` の 6 クラス
- flex: `Flex*`
- 表: `Table*`
- 書字方向: `Direction*`
- その他: `InlineBreakingTest`・`LineBidiTest`・`SelectorMatchingTest` など

一覧は TSV の区分 B を見ること。

### C 旧実装との照合（9 クラス・1,320 行）

`CssNumbersTest`・`CssLengthTest`・`IdBasedComputeTest`・`StyleFactsGoldenTest`・`StyleFactsPackedFlagsTest`・`StyleFactsPercentTest`・`StyleFactsTest`・`StyleTypedParityTest`・`WhiteSpaceProcessingTest`。

M1・M2 の移行のときに、旧実装の写し（または旧実装で記録したゴールデン）と項目単位で一致させるために作ったテスト。計画書の運用ルール 6（「旧経路と項目単位で一致させる番人は作らない」）と食い違う。ほかに無い行は合計 20 行。

- 削除するか、仕様の値を直接書くアサーションに置き換える。
- `IdBasedComputeTest#everyExpandingShorthandIsInTheExpansionOrder` だけはカタログにあり、旧実装と比べずに成り立つ検査なので残す。

**整理済み（同日）**: `KeywordMatchTest` を加えた 10 クラスを整理した。

- **消したもの**: `StyleFactsGoldenTest` と `golden/style-facts.txt`、`StyleFactsPackedFlagsTest`、`StyleFactsPercentTest`。中身は `StyleFactsTest` の期待値の表へ移した。
- **書き換えたもの**: `CssNumbersTest`・`CssLengthTest`・`StyleFactsTest`・`KeywordMatchTest`・`IdBasedComputeTest`・`WhiteSpaceProcessingTest`。旧実装の写しをやめ、手で確かめた期待値の表と、規則そのものの性質の検査にした。`WhiteSpaceProcessingTest` の確保の検査は、旧実装との比ではなく絶対の上限で見る。
- **残したもの**: `StyleTypedParityTest` は、今も使っている読み手と型付きの群の結び付きを見る検査なので残す。説明から「旧」をなくした。

変異を 2 件戻して確かめた。`contain: content` の bit（以前は消したゴールデンだけが見ていた）と、`white-space: pre-line` の読み取りで、どちらも書き換えた表が落ちる。

### D メモ・キャッシュの内部（10 クラス・824 行）

`TextMemoTest`・`StyleMemoTest`・`OutlinePositionMemoTest`・`LineHeightPxCacheTest`・`SelectorQueryCacheTest`・`StyleSheetTemplateCacheTest`・`InnerCornersReuseTest`・`PaintOffsetHitTestCacheTest`・`DrawScratchReuseTest`・`LayerScratchTest`。

「同じ配列を返す」「走査を繰り返さない」といった、メモの当たり方を固定するテスト。CLAUDE.md の「内部カウンタ（`memo*`）の固定で性能を主張しない」に照らすと、性能の判定は `memoryAndLatencyGate`・`costGate` が持つ。ただ、一部は計画書 §2.3 の記憶の鍵の設計を守っている。**消すかどうかは方針で決めること**（監査では決めていない）。

### 残す（591 クラス）

INC・API・BACKEND・COMPONENT・PERF・RULE・INFRA の大半。WPT が原理的に書けないこと（複数のフレーム、Java の API、描く経路、Web の外の部品）を見ており、WPT が通らない行も大きい。

- INC 1 クラスあたり平均 約 1,050 行
- API 約 790 行
- BACKEND 約 970 行

分類で REWRITE（内部の形を固定）になった 88 クラスのうち、C・D 以外の 70 クラスは残す。`DrawOpsTest`（詰めた列の往復）・`PaintKeysTest`・`NodeIdsTest`・`ShapeGeometryTest` などは部品の契約のテストで、ほかに無い行も持つ。外から見た出力の比較へ書き換えるのは任意。

`Milestone1/2/4GateTest` はソースを走査するコード規則なので残す。`ArchitectureHealthTest` へ統合するのは任意。

## 補足

- **ほかに無い行が 0 のクラスは 360 ある**。単体テスト同士もよく重なっている。ただしカバレッジはアサーションの強さを測らない。たとえば INC のテストは WPT と同じ行を通っても、「増分＝全再計算」という WPT に無い主張をしている。この数字だけでは削れない。
- UA が決める見た目のテストは、WPT が通らない行が少なくても残す。WPT は部品を描くが、見た目を判定しないため。対象は `FormControlHeightTest`・`*AppearanceTest`・`ControlValueFractionTest` など。
- 静的な初期化の行は、最初に読み込んだテストのクラスに数えられる。そのため「ほかに無い行」は、少しだけ多めに出る方向へずれている。
- `:mod` のテスト（78 クラス）は対象外。

## 再現

道具は手元の一時フォルダに置いてあり、リポジトリには入れていない。手順は次のとおり。

1. JUnit の `TestExecutionListener` を書く。テストのクラスの開始と終了で `org.jacoco.agent.rt.RT.getAgent().getExecutionData(true)` を呼び、クラスごとの exec を書き出す。
2. 初期化スクリプト（`-I`）で `:core` の `Test` タスクにエージェント（`output=none`）とこのリスナーを足す。
3. `wptTiers` は子の JVM で判定する。そこで、環境変数 `JAVA_TOOL_OPTIONS` でエージェント（`append=true`）を渡す。
4. `WptTierRun.Child#kill` は `destroyForcibly` なので、このままでは子の exec が書き出されない。計測の間だけ、標準入力を閉じて終了を待つように一時的に変えた（変更は戻してある）。