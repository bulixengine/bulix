# WPTと手書きテストの個別監査

2026-12-16、対象コミット `801a8dc0`。判定の単位はファイル。実装・テスト・台帳は変更していない。

**最初に整理したいのは、旧実装の答えを固定している検査と、同じ仕様例を二重に管理している箇所。** ファイルごとの廃止候補は1件。すぐに削除しても同じ回帰を検出できると確認したファイルは0件。WPTと照合する68件のうち48件には、[回帰台帳](../../core/src/test/resources/regression-catalog.txt)から参照されているメソッドがある。

- [全ファイルの判定表](files.tsv) は元の800件と追加の共通契約3件を収録した。番号はこの監査内で共通。判定、検査対象、直接宣言数、継承元、台帳の行、実行結果、代表メソッド、WPTへの手掛かり、ソースパスで絞り込める。
- [重点メソッド表](methods.tsv) は整理を検討する90ファイルと、前回答や別集計で判断が分かれた3ファイル（379・428・522）の計771宣言。各行に開始・終了行、台帳参照、判定を記した。初めに「再設計」「手書き同士の統合検討」「正常値14組が一致」を抽出するとよい。いずれの表もUTF-8、タブ区切り。

## 判定の集計

|判定|ファイル|直接宣言|台帳参照のあるファイル|判断|
|---|---:|---:|---:|---|
|維持|708|3,916|241|WPTと異なる保証があるか、同じ欠陥を検出する代替を確認できない|
|照合|68|678|48|静的な配置・構文・描画例の一部をWPTまたは他の手書き検査と照合する。対応が確定するまで維持|
|再設計|13|45|1|29メソッドの期待値や内部表現への依存を見直す。残り16件を一緒に落とさない|
|共通化|8|39|3|4組で入力や検査手順を共有できる。異なる実行経路を残す|
|廃止候補|1|1|0|旧実装の出力を保存した基準。後述の移行条件付き|
|基盤|1|0|0|WPT移植の共通基底|
|対象外|1|0|0|本番コード|
|元の合計|800|4,679|293|回帰台帳から直接参照される宣言は879件|
|追加の共通契約|3|22|0|各実装から継承されるテストの定義元|

元の内訳はcore 685、core-desktop 17、core-vulkan 19、mod 79。797件が `src/test/java` にある。残る3件のうち、037 `SceneHitTest` は本番の当たり判定で、対応するテストは592 `SceneHitTestTest`。721 `WptBehaviorTest` は既知差分を扱う基底。722 `WebScreenGameTest` は本番ソースツリー内のゲームテスト5件。

001・002・469・470は直接宣言が0でも共通契約を継承する。026・536も自身の検査に加えて801を継承する。直接宣言数は実行件数と異なる。全803件では `@Test` 4,690、`@TestFactory` 6、`@GameTest` 5。ファクトリーから生成されるケースと継承先での再実行は加算していない。

## まず整理する箇所

### 1. 旧実装への依存を外す

305 `StyleFactsGoldenTest`（2026-12-16 に削除） は1メソッドで、旧実装から取った合成入力の内部値と実文書のCRCを `golden/style-facts.txt` と照合する。人が確認した画素の基準とは役割が異なる。内部値の変更が利用者に影響するかをCRCから判断できない。

廃止前に、合成入力で扱うプロパティと `containment()` の組合せを272 `CssPropertyContractTest` の検査範囲と突き合わせる。不足分だけを算出値・配置・画素の検査へ移し、実文書の変化を506 `RealDocumentFramesTest` などで確認する。独自の回帰を失わないと確認した時点でクラスと基準ファイルを一緒に外す。

|番号|対象|見直す部分と残す保証|
|---|---|---|
|269・270|CssLength / CssNumbers|旧解決器と旧書式の呼出しを単位別の数値、丸めの境界、色の往復に置き換える|
|280|IdBasedCompute|名前検索版の複製を使う2件を見直す。[展開順の登録漏れ](../../core/src/test/java/com/nishiyu/enderframelib/core/css/IdBasedComputeTest.java#L204) は台帳218行の独立した回帰検査|
|283・306・307・308|KeywordMatch / StyleFacts関連|旧文字列判定との一致を、大小文字、auto、割合依存、行高、内在寸法の境界例へ移す|
|314|StyleTypedParity|旧読み口と型付き7群の全項目比較を縮小する。列挙値の往復と実文書入力を残す|
|685|WhiteSpaceProcessing|旧正規表現と比較する乱数入力は残し、改行・タブ・非改行空白の期待値を明示。割当量は現行経路で測る|
|289・578|PseudoRuleIndex / PaintParts|生成内容とIDの一意性を維持する。IDの綴りに依存する利用先を確認してから接尾辞の固定を見直す|
|483・494|DisplayListGolden / InnerCornersReuse|必要な描画順・出力・割当量を確認し、内部列全体や同一インスタンスを固定する必要性を判断する|

同じ計算を二通りで検証するテストもある。例えば608 `ColorFilterPixelTest` は画素ごとの独立した式で色と丸めの誤差を検出する。125 `IncrementalVsFullTest` は変更直後に古い枠線が残る回帰を検出する。どちらも維持する。

### 2. 重なる正常値と手書きの例を整理する

325 [CssDisplayTest](../../core/src/test/java/com/nishiyu/enderframelib/core/css/model/CssDisplayTest.java#L15) の正常値16組を、[抽出データ](../../core/src/test/resources/wpt/parsing/cases.tsv#L234) と [合格台帳](../../core/src/test/resources/wpt/parsing/parsing-passing.txt) に照合した。プロパティ・入力・期待文字列が一致する14組は `css/css-display/parsing/display-computed.html` の次のケース。

|ケース番号（ファイル内で0始まり）|入力（左から番号順）|
|---|---|
|16, 19, 21, 30, 36|`none`, `contents`, `flow`, `block flow`, `grid block`|
|40, 47, 52, 59, 62|`block ruby`, `block list-item flow`, `flow-root list-item block`, `inline flow-root`, `grid inline`|
|67, 79, 84, 95|`ruby inline`, `inline list-item flow-root`, `flow-root run-in`, `list-item run-in`|

期待文字列はWPT側に寄せられる。型を読み直したときの等価性、未一致の `TABLE-HEADER-GROUP` と `-webkit-box`、不正値5件、`block flex` が子を横に並べる検査は残す。型の直接呼出しと公開CSSOMでは通る経路が違うため、14組の一致だけでメソッド丸ごとの削除は勧めない。

226 [WptLayoutFixesTest](../../core/src/test/java/com/nishiyu/enderframelib/common/WptLayoutFixesTest.java) は26件のうち次の3組から整理する。いずれも台帳からの直接参照はない。現在は異なる入力と確認箇所があるので、共通のデータ表に両方の条件を移す。

|226の開始行|相手の番号と開始行|共有できる期待値と、残す差|
|---|---|---|
|122|449 L244|表の高さにキャプションが加わる。通常の表と列方向Flexの両方を検査|
|157|422 L342|親のRTLでstartが右に解決される。文字列、不可分要素、孫への継承を残す|
|177|406 L153|collapseした項目は余分な間隔を生まない。gap短縮形、column-gap、項目が出力から消えることを残す|

一方、226 L59と411 L93の絶対配置は、左上・自己整列と、右端・自動線で故障条件が異なる。150と154はメソッド名が同じでも、複数列に分かれた高さ450pxの断片と、先頭に全幅要素を置いた高さ80pxの余白を別々に検査する。

### 3. 経路を保ったまま重複を減らす

- 033／541の根の合成、035／543の影は、GL・Vulkanの各組で2メソッドずつ検査本体が同じ。入力と比較処理を共有し、両デバイスでの実行を残す。
- 248／778は静的状態の分類表に対して未分類や理由の空欄を検出する処理が同じ。既存の共通スキャナー側で検査を共有し、core・modの表と上限は分離する。
- 728／729は同じHTMLのキーフレーム名を別々に列挙している。名前表を共有し、ホスト経由とコンパイラ直接呼出しの違いを維持する。

## WPTに任せる前に確認すること

[段の集計](../../core/src/test/resources/wpt/tiers/summary.tsv) の対象は24,432ファイル。合格11,705の内訳は参照画像・配置が11,349、構文が356ファイル。構文の個別ケースは別集計で10,637件中6,477件が合格台帳にある。[段の実行器](../../core/src/test/java/com/nishiyu/enderframelib/wpt/WptTierRun.java#L37) はJavaScriptを実行しない。対象一覧に名前があっても実行・合格を意味しない。

[通常CI](../../.github/workflows/build.yml#L56) のスモークは参照画像640、配置43、クラッシュ検査73の計756件。クラッシュ検査は描画結果の正しさを保証しない。段の全件は[夜間・手動](../../.github/workflows/full-tests.yml#L59)。通常CIで検出していた回帰を移すなら、同じ不具合を再現したときに通常CIの代替テストも失敗することを確認する。夜間だけのケースならスモークに採用するか手書きの最小例を残す。台帳で参照されている場合は [RegressionCatalogTest](../../core/src/test/java/com/nishiyu/enderframelib/core/RegressionCatalogTest.java#L24) が確認できる検査へ参照を付け替える。

|番号|対照した例|判定理由|
|---|---|---|
|145|[multicol-overflow-clip-auto-sized](../../core/src/test/resources/wpt/smoke/tree/css/css-multicol/multicol-overflow-clip-auto-sized.html)|WPTはoverflow:hidden、手書きはbreak-inside:avoid。参照の注記だけで削除しない|
|266|[background-color-rgb-001](../../core/src/test/resources/wpt/smoke/tree/css/css-color/background-color-rgb-001.html)|p9がコメント区切りの例と近い。枠線の短縮形と算出文字列の検査を残す|
|326|aspect-ratioの構文|対象一覧にはcomputed・valid・invalidがあるが、抽出データでは0行。退化した比率と160×90の実配置を維持|
|379|[FlexMinContentTest](../../core/src/test/java/com/nishiyu/enderframelib/core/layout/FlexMinContentTest.java#L60)|幅4pxでも余白と枠の合計10pxを保つ回帰、検索欄の部品、書体で決まる選択肢幅を維持|
|406|[FlexFeaturesTest](../../core/src/test/java/com/nishiyu/enderframelib/core/layout/fragment/FlexFeaturesTest.java#L95)|fieldsetの例は段の合格にある。列方向のbaselineと内在寸法の注記にある3例は対象一覧に同名の収録がない|
|425|[bidi-span-001](../../core/src/test/resources/wpt/smoke/tree/css/CSS2/text/bidi-span-001.html)|空spanを挟む例が近い。手書きは字形に依存せず文字順を直接検査|
|428|[NestedFlexTest](../../core/src/test/java/com/nishiyu/enderframelib/core/layout/fragment/NestedFlexTest.java#L32)|深さ3〜8で再計測が箱あたり最大3回、平均1.75回以下。画素が同じでも再計測の急増を検出|
|454|[synthesize-vrl-baseline](../../core/src/test/resources/wpt/smoke/tree/css/css-flexbox/synthesize-vrl-baseline.html)|WPTは同幅。手書きは幅100と40の差で30pxのずれを検査|
|711|[svg-aliasing-002](../../core/src/test/resources/wpt/smoke/tree/css/css-writing-modes/svg-aliasing-002.html)|同じ入力を異なる書体の文脈で再描画し、キャッシュの混入を検出|

### 同日付のcore行カバレッジ集計との照合

作業中に別途追加された `test-audit-2026-12-16.tsv` のA判定24件をパスで突合した。この監査では17件を照合、1件を再設計、6件を維持とした。行を通ることだけでは同じ数値・順序・不具合を検査したとは言えない。別集計のJaCoCo計測と変異実験はここでは再実行していない。

- 289は内部IDの接尾辞を固定する部分を再設計する。
- 200は丸め前の50.5pxと丸め後の継ぎ目、419は書体寸法から計算した断片の端、446はスクロール移動を適用する前の静的位置、524は変換の各成分の数値を残す。
- 522は単独のtop・bottomの軸の回帰を常時検出する。別集計で検出例となった `transform3d-preserve3d-013.html` は合格一覧にあるがスモークにはない。
- 713は [WptManifestTest](../../core/src/test/java/com/nishiyu/enderframelib/wpt/WptManifestTest.java) が型を直接参照する。単独削除でコンパイルに失敗し、12件のJava移植も失う。現在の段の対象に `css/css-syntax/` はない。

## 監査方法と限界

1. Git管理下の `*Test.java` を全件抽出し、他のJavaファイルもテスト注釈で検索した。JDKの構文木から宣言の位置、注釈、メソッド名、直接呼出しを採取。ファイル別に検査目的を分類し、候補の実装・アサーション・参照先を重点的に読んだ。全宣言を個別に変異させた監査ではない。
2. 台帳の `クラス#メソッド` と宣言を照合した。Gradleタスクの参照は数に含めていない。台帳にないことも削除の根拠にはならない。
3. ファイル表のSはスモークにもある合格例、Tは段の合格例。テストソース中の識別可能なWPT名と合格一覧を照合した手掛かり。名前の衝突や範囲表記があるため、空欄は未対応を意味せず、一致も同等性の証明には使わない。メソッド表の呼出し例は直接呼出しから一部を抜粋し、補助関数内は展開していない。
4. オフラインの `:core:quickTest` でファイル表の「重点実行の合格数」が入った24クラスを指定した。157件中156件合格、失敗0、診断用の `WptSmokeTest#diagnose` だけが診断指定なしでスキップ。スモーク756/756はこの中の1メソッドで実行した。全モジュールの全テスト、段の全件、GPU実機やゲーム内テストは今回の実行対象外。