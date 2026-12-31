# 記録 16: 再設計計画の、改訂の前の全文（BX-382 まで。2026-12-24）

> 読み物で、指示ではない。今の計画は [再設計計画](../ENGINE_REARCHITECTURE_PLAN.md)。 中のリンクは、同じ時点の記録どうしを指すように直した。

---

# EnderFrameLib エンジン再設計計画（Engine v3.5）

**更新日 2026-12-22**　対象は `:core`・`:core-gl`・`:core-vulkan`・`:core-desktop`・`:core-lwjgl` と、利用者の MOD（別のリポジトリ `nishiyu24/EnderFrameLib`。本書の `mod/` はそのルート）。Bulix v2.0.0 GA までを扱う。

[現在地](#status) ｜ [配置・描画の監査](#audit) ｜ [性能監査](#performance-audit) ｜ [構造の再監査](#structure-audit) ｜ [件数の監査](#scaling-audit) ｜ [設計契約](#contracts) ｜ [実装順](#roadmap) ｜ [BX-367 の進捗](#mod-progress) ｜ [候補の記録](#candidate-results) ｜ [修正設計](#fixes) ｜ [重複の削除・整理](#bx-357) ｜ [公開 API](#bx-262) ｜ [検証](#gates) ｜ [実測値](#measurements) ｜ [低性能 PC の目標](#targets) ｜ [運用](#rules) ｜ [資料](#references)

<a id="status"></a>

## 0. 現在地

**目標は低性能 PC でも入力やスクロールが滑らかに続き、同じ表示結果・同じ操作の条件で Chrome を上回ること。** 平均時間に加え、遅いフレーム、入力から表示までの遅延、長時間動作時のメモリを追う。

**[BX-367G](#candidate-results) は候補 `2.0.0-rc.9`（`cb4ee9e0`）で合格（2026-12-22）。[BX-342](#bx-342)（分割と独立検証）も済み、エンジンは `bulixengine/bulix`、MOD は `nishiyu24/EnderFrameLib` にある。[BX-373](18_public_api_design_2026-12-24.md#bx-373)（公開の時刻・入力・例外の形）を進めている（4 件とも済み）。その確認で挙がった動作の契約の直し [BX-374](18_public_api_design_2026-12-24.md#bx-374) も実装は済み（2026-12-23）で、残りは新しい候補での BX-367 の取り直し。[BX-372](#bx-372)（番人・CI・`common` の分割）は実際の CI まで確かめて完了。これらを含む候補 `2.0.0-rc.10`（`3df0525e1`）を手元に発行し、配布物の検査・窓なしの外部利用例・WPT の JS 7 / 7・候補の JAR での MOD の検査（516 件、GameTest 6 / 6 が 2 種類）は合格（2026-12-23）。実窓 4 通り、公開（プレリリース `v2.0.0-rc.10`）、公開物での MOD の検査、WPT の全件、配布 JAR での実機の操作も合格した（[結果](#rc10-results)）。人の手だけの項目（音・IME の変換ほか）は以前の版の合格を引き継ぐと利用者が決め（2026-12-23）、BX-367 は rc.10 で済んだ。[alpha の準備](#alpha-prep)（NOTICE と許諾・配布用の枝の生成・署名と bundle）は済み、alpha には利用者が用意する鍵とトークンが要る。ただし MOD と Lunex の要望の検証で複数行の `contenteditable` の欠陥（切り取りで文字が失われる）が見つかり、alpha の前に [BX-375](18_public_api_design_2026-12-24.md#bx-375) で直した（2026-12-23）。次の候補 rc.11 には 3D（`ENGINE_FEATURE_PLAN.md` の BX-213）も含め、BX-213 の段の終わりまで先に進めると利用者が決めた（2026-12-23）。**BX-213 の段（BX-213A・BX-213I〜BX-213L）は 2026-12-24 に終えた（[実測](19_engine_3d_design_2026-12-24.md#bx-213l-results)）。**今は rc.11 の前の直し: [外からの点検 2](#review-1224b) の 5 件と[点検 3](#review-1224c) の 2 件は、構造から直して済んだ（2026-12-24。[BX-381](#bx-381) と [BX-382](#bx-382) の組 1）。[BX-382](#bx-382) の組 2 は状態の値の束縛まで済んだ。次は組 2 の残り（スクロール量・観測者・対話の状態の表）と組 3、全ての検査、rc.11 の発行、MOD への 3D の変更の取り込み、BX-367 の自動の項目の取り直し。** rc.8 は、正しい長い CSS の値でスタックがあふれるエンジンの欠陥が CI（`7725c938`）で見つかり不合格。直して rc.9 を発行し、手元の自動の項目を取り直した。[BX-368 の実機の操作](#pre-split) は利用者の確認と、rc.8・rc.9 の配布 JAR の機械での操作で済んだ。 rc.5 の操作で見つけた欠陥、YouTube を映像と音の 2 本で取る変更、構造の再監査の 4 件を入れて rc.6（`8180c850`）を発行したが、MOD の単独の試験でエンジンの退行（文書の子の入れ替え）が見つかり不合格にした。直して rc.7（`9d0b4185`）を発行した。その後の操作で見つけた、遅い配信元の動画の止まりと背を向けた画面の音の途切れを直し、`ac65bcc2` から rc.8 を発行して BX-367 の自動の項目を取り直した（[結果](#candidate-results)）。エンジンを変えたら、発行の前に今のソースを `build/repo` へ出し、EnderFrameLib の `scripts/check.sh --engine` で MOD も試す（[手順](../../../CONTRIBUTING.md)）。2026-12-22 以前のコミットの番号は分割前の EnderFrameLib のもの（[新旧の対応表](15_commit_map_repository_split_2026-12-22.txt)）。

**順序**　[BX-368 の 4 つの手順](#pre-split) → [BX-367G の判定](#candidate-results) → [BX-342A〜BX-342D の分割と独立 CI](#bx-342) → [alpha](#ga) → [互換性確認・beta](18_public_api_design_2026-12-24.md#bx-358)。履歴の調査と CI の設計は並行してよい。

**rc.7 からは、[構造の再監査](#scaling-audit) で見つけて直したエンジンの欠陥 4 件も入る**（長い段落の編集・256 枚を超える画像の取得・兄弟を渡す DOM の操作・GPU の待ちの時間切れ）。監査の残りは [BX-369](#bx-369)・[BX-370](#bx-370)・[BX-371](#bx-371)・[BX-373](18_public_api_design_2026-12-24.md#bx-373)・[BX-372](#bx-372) に分けた。**BX-373 は alpha の前提**（公開の形は alpha の後に変えられない）。

**WPT の本流は [BX-345](#bx-345) を継続する。** 文字の途中の float、空白、マーカー、行の高さなどが残る。公開 API の作業と並行してよい。

| 項目 | 2026-12-23 時点 |
| --- | --- |
| 進行中 | BX-345 の①〜⑰を完了。段 1 +874、段 2 +1、後退 0。[段ごとの増減](14_completed_stages_2026-12-21.md#part-4) |
| 重複調査 | [BX-357](#bx-357) で全 17 件を判定済み。再集計は 80 組・170 宣言 |
| 正しさ | [§1.8](#structure-audit) のフレーム確定後の DOM 依存と、変更直後の CSSOM の応答（[BX-352](#bx-352)）は解消。表・flex・grid の部分更新は [BX-354](#bx-354) で済んだ |
| WPT | 段 1 は **12,316 / 21,018**、段 2 は **1,075 / 3,414**。構文・算出値は 6,537 / 10,637。範囲と後退は §4.3、ruby の 3 件は [BX-343](#bx-343) |
| 性能 | §1.6 で実測した 重さ「重大」の問題 は解消。hover、行の前処理、GL の走査などは [BX-355](#bx-355) で扱う。開発機の Chrome 比（[BX-353](#bx-353)。71 場面）は 1.15 倍以下 34・超える 32 で、超える場面は [BX-355](#bx-355)。低性能 PC（§4.6）は 1.15 倍以下 59・超える 6 で、60 Hz を割るのは table-2000 の文字・子の挿入（[BX-354](#bx-354) で表の帯を使い回した。実機の取り直しは未実施） |
| 配布 | 名称 Bulix、公開型 `BulixEngine`、groupId とパッケージ `io.github.bulixengine`（Central Portal 検証済み）。成果物 `bulix-{core,gl,lwjgl,vulkan,desktop}`、JPMS の名前 `io.github.bulixengine.{core,gl,lwjgl,vulkan,desktop}`。開発枝 `dev` から配布枝 `main` を生成。改名は BX-341 で済んだ（2026-12-19。MOD は名前とパッケージ `com.nishiyu.enderframelib` のまま）。別リポジトリ `bulixengine/bulix` への切り出しは BX-342（決定 DL） |
| 公開 API | 公式 4 モジュールの本番と MOD の本番・テスト・開発用コードの内部参照 0。BX-367A〜BX-367F・BX-368A・BX-368 の候補の確定 は完了し、分割は rc.9 で判定した。今の候補は BX-373・BX-374・BX-372 を含む `2.0.0-rc.10` で、自動の検査と機械での操作は合格（[結果](#rc10-results)） |
| 配布時の依存 | Java 25 の Windows・Wayland 単体は LWJGL・JNA・同梱ネイティブへの依存 0 を保つ。Java 21 の GLFW は `:core-lwjgl` に隔離する。MOD ではゲーム提供の LWJGL 等を二重に同梱しない |

作業順と進捗は [§3.1](#roadmap)、検証値は [§4](#gates)。実装済みの段の資料は [§6](#references) から参照できる。

<a id="audit"></a>

## 1. 構造監査と設計判断

### 1.1 配置・重なり・保持の再現結果

「重大」 は後続の統合に先立って解消する問題、「高」 は GA 前に解消する問題、「中」 は負荷試験で影響を確かめて対処するリスク。下表は `StandaloneHost` と `SoftwareRenderBackend` による CPU 検証。各段で再現条件を先に自動テストへ移す。

今は該当する再現条件が無い。最後の 重さ「高」の問題（行の中の直接の流れの外の箱の静的位置が行の揃え・float を含まず 0 になり、文字の後ろの箱がブロック化する）は [BX-344](#bx-344) で解消した（2026-12-19。`OutOfFlowStaticPositionTest`）。

配置の消失・Top Layer の順序・整数精度・祖先効果・保持の誤拒否は解消済み。[当時の再現条件と検証範囲](12_implementation_notes_2026-12-17.md#audit) を参照。

### 1.2 コードから分かる原因と未検証のリスク

**残る制約**　重ねの文脈を作らないスクロールコンテナの外に包含ブロックがある場合、通常の流れの外にある箱（OOF）はコンテナの後に描く。窓外の行を組まずに済むよう、このコンテナの中身は層にしない。描画順・当たり判定・ホイールを変更するときは配置と描画の両方を確かめる。

<a id="decisions"></a>

### 1.3 設計決定

旧決定 A〜CP は [記録 09](09_rearchitecture_plan_2026-12-07.md)、CQ〜DC の経緯は [記録 11](11_rearchitecture_plan_audit_2026-12-13.md) に保存した。DD〜DG は配置と保持、DH〜DK は性能監査を受けた決定。DL は MOD の分離の順序（2026-12-13）。DM は要素の扱いの決定元（2026-12-14。描画がタグ名で分岐し、部品 1 つの修正が 9〜14 ファイルに散る問題を受けた）。DN〜DP は再監査（§1.8）を受けた決定（2026-12-15）。

| 決定 | 守る契約 | 適用先 |
| --- | --- | --- |
| CQ・CR・CS | `PropertySpec` を宣言元にし、Gradle で型・検証・公開 API を生成する。文法、構造化値、色、数式、論理プロパティをカスケードと補間まで共有する | BX-315・BX-321 |
| CT・CU・CV | レイアウトは論理軸、行内の双方向処理と成形は IFC 全体、段組は再開位置から上へ組む。後から帯を切る経路を復活させない | BX-319 |
| CW・CX | 保持層を一本化し、描画命令を視覚情報に限定する。BX-268 は閉鎖済み。装飾など GA 後の作業は機能計画へ移す | BX-321・BX-169 |
| CY・CZ | 純 Java 化と両立する構造制約を保ち、同一条件の性能・正しさを各段で検証する | 全段 |
| DA・DB・DC | 論理と物理の境界、CSS の型と派生値の決定元を固定する。WPT の真合格、スモーク、全層の契約を分けて検証する | 全段 |
| **DD** | 子の最終配置から、未解決の位置指定を親へ一度だけ渡す。整形方式によらず同じ契約で検証する | BX-332 |
| **DE** | Top Layer は対話状態が所属と順序を決め、描画と入力が同じ不変値を読む。通常の z-index は整数のまま扱う | BX-313A |
| **DF** | 描画順、座標変換、クリップ、効果、スクロールの参照先を個別に指定する。各処理は同じ順序と空間情報を使う | BX-313B〜BX-313D |
| **DG** | 保持を断念した理由ごとに再評価の入力を定義する。ビューの資源と寿命を分離する | BX-313E・BX-313F・BX-337 |
| **DH** | CSS の候補探索、Grid の空き探索、前回断片の照合は対象数を増やして評価する。時間に加え訪問数・確保量で計算量を検証する | BX-334・BX-333・BX-335・BX-336・BX-313B |
| **DI** | GPU の物理確保寸法と使用領域を分け、資源の作成・再利用・回収を実バイト数と処理完了で管理する | BX-313H/BX-313J |
| **DJ** | 背景を読む効果は読み取り範囲・書き込み範囲・合成順を持つ。依存がない変更は局所描画で完結させる | BX-313C/BX-313I |
| **DK** | フレーム要否の照会で仕事を作らない。同じ操作・表示結果・計測区間で Chrome と比較し、低性能実機で評価する | BX-338・BX-331・BX-264 |
| **DL** | core の試験・計測は `mod/` を読まない。Minecraft 固有の CSS は利用者の層、書体・資源の名前空間・設定はホストの API から渡す。MOD の内部参照を 0 に保ち、分割前に版指定した候補だけで単独ビルド、jarJar の先行検証、全件試験と実機確認を行う。BX-367 合格後に分割し、独立 CI と配布 JAR での再確認を経て alpha を出す。旧決定 AN の分割時期を置き換える | BX-367・BX-342・BX-251・BX-264 |
| **DM** | 要素の扱いは要素定義の登録表 1 つから引く。標準の要素もホストの要素（`ElementProvider`）と同じ形で 1 件ずつ登録する（役割・置換・既定の操作・フォーム・見た目の部品）。定義は箱を作るときに 1 度だけ引いて箱に写し、レイアウト・描画・当たり判定は要素の名前を読まない。部品は原始的な描画命令だけを出し、描画命令と描画器は部品を知らない。CSS の既定は `ua.css` に置く。登録表にしないものは、CSS の値とレイアウト（仕様が整形文脈ごとのアルゴリズムで、プロパティどうしが読み合う。プロパティの定義は決定 CQ）、HTML の木の組み立てと表現の属性（仕様の表の写し）。部品を影の木と `ua.css` で作るのは GA の後（機能計画 BX-378D） | BX-323C・BX-323B |
| **DN** | 確定したフレームは生きた DOM を読まず、書かない。要素の番号と作者の `id` は箱を作るときに確定して箱とシーンへ写し、`id` だけの変更も箱の変化として伝える。要素へ戻すのは入力を受け取る論理の側だけ。当たり判定は、描いた時刻の変形で答える | BX-323D・BX-329 |
| **DO** | 増分の費用は変わった量に比例させる。件数を増やした検証は、二次増加だけでなく「1 件の変更で組み直す箱・断片・シーンの層と確保量が総数に比例しない」ことも見る。残してよい総数に比例する処理は、塊ごとに集計した数の足し合わせだけ（決定 DH を補う） | BX-354・全段 |
| **DP** | 論理のスレッドの上の CSSOM の問い（`getBoundingClientRect`・`offset*`・`scroll*`）は、未反映の変更を確定してから答える（決定 CE ③ のとおり）。1 件の問いのために全体の索引を作らない | BX-352 |
| **DQ** | Web 標準に対応する型は `web` に限定し、Java UI・ホスト操作・独自拡張・装置実装・内部照会を分ける。標準 HTML/CSS の解釈は拡張の有無で変えない。公式モジュールと MOD も第三者と同じ公開面を使う。旧 BX-262 の API 刷新を初回公開の前へ移し、公開版との互換性確認を beta 前に残す（2026-12-19） | [BX-358〜BX-365](#bx-262)・BX-251 |

### 1.4 CSS 回帰の監査結果（2026-12-08）

① 構造化値と ③ 派生値の残りは BX-323A/BX-323B、⑧ 補間は BX-329 で扱う。② 論理座標、④ 制約の入力、⑤ WPT 合格の分類、⑥ HTML 寸法と Bidi は BX-319 で対応した。⑦ 増分描画の既知の比較漏れは BX-322 で修正した。新たに確認した保持拒否の問題は §1.1 に分けた。

### 1.5 原則違反の監査結果（2026-12-10）

- ①〜④ 段組は BX-309 で `Fragmenter` に移行。⑦〜⑩ 単位・文字列の再解析・再利用の鍵・ベースライン等は BX-330/BX-310 で是正した。
- ⑤ 描画に残るタグ参照は BX-323C ① で 0（決定 DM）、⑥ プロセス共有の例外は §3.2 の期限、⑪ UA シートの Minecraft 固有定義は BX-340 で解消した。
- ⑫ 行の片の一括配列化は見込める削減が約 0.19 MB だったため見送った。⑬ 記録と現況の混在を避けるため、運用は §5 に従う。

<a id="performance-audit"></a>

### 1.6 性能監査と追加の仕様違反（2026-12-12）

測定条件と数値は [§4.5](#measurements)。**実測**は対象場面で観測した結果、**コード**は実装から分かる問題やリスクを示す。行番号は監査対象のコミットに対応する。

| 優先度・段 | 根拠 | 問題と調査箇所 |
| --- | --- | --- |
| 解消済み | [監査記録](12_implementation_notes_2026-12-17.md#perf) | 計測条件、GPU 作業層、Grid、兄弟セレクタ、前回断片の照合、背景効果、スクロール、資源予算、成形、局所再計算を改善。残る場面は下記で追う |
| 高 [BX-355](#bx-355) | Chrome 対照 | 2026-12-14 の draw 比は直接のスクロール（GL）0.89〜1.05、ホイール 2.51〜2.70、静止中のアニメーション 3.53。BX-336 後の font-size（GL）は 3.03・1.52。残る費用は [BX-355](#bx-355)、条件は §4.4 |
| 測定済み [BX-338](#bx-338) | 入力負荷 | 静止後の不要な起床は解消。726 入力で最大滞留 716 件、最古の待ち 37.9 ms。主因はレイアウト。件数上限と入力の間引きは導入していない |
| 中 未割り当て | CPU 実測 | 層を保たない CPU の群の層（フィルター・混合）は画面の外の中身を描かないので、画面の縁のぼかしは外の中身を引けない（BX-313G で縁の画素の繰り返しにそろえた）。σ ≥ 96 の箱の近似は式との差 6〜11 |
| 解消済み | [BX-351](#bx-351) | 属性と文字の切り捨てを廃止。入力上限（既定 32 Mi 字）を超えると解析を断る |
| 高 [BX-355](#bx-355) | Chrome 対照（BX-349 で発見） | 要素あたりの解き方の費用: showcase の hover は解き直す要素が Chrome と同じ 2 つで、styleLayout は :core 0.14 ms・Chrome 0.007 ms（18.7〜20.7 倍。large-list の hover 1.89 倍も同じ根）。計測の窓（暖機 600 フレーム）では照合・カスケード・算出値の組み立て・補間の開始の判定が JIT の途中の段で動き、20 万フレーム回した後は 13〜14 µs（Chrome の約 2 倍）。前のフレームの算出値を使い回す（Chrome の matched properties cache。親の `Style ==` と掛かった規則の組を鍵に算出値を共有する）なら §2.3 に鍵を足す判断が要る。1 要素の仕事を削るだけで届くかはスパイクで決める |
| 高 [BX-355](#bx-355) | Chrome 対照（BX-349 で発見） | 行の前処理のやり直し: varied-list の幅の変更は :core 16.8 ms・Chrome 7.9 ms（2.12 倍）。幅が変われば 2,290 箱を組み直すのは Chrome も同じだが、レイアウト 17.1 ms の 81% は語の切り出し・語の幅・改行の機会の分類・行の高さの書体の選び（`TextRun.scan`・`TextRun.Metrics.of`）で、文字と書体が同じでも幅が変わるたびにやり直す。Chrome は inline items と成形の結果を幅に依らず持ち、改行だけをやり直す。IFC の箱 `==` を鍵に前処理を持つなら §2.3 と保持ヒープの予算（varied-list 13.5 MB）の判断が要る。以前の比 1.21 は、計測の駆動の間引きで殆どのフレームが幅を変えていなかった値（BX-349 で計測を直した） |
| 中 [BX-355](#bx-355) | Chrome 対照（BX-349 で発見） | 何も解き直さないフレームの固定の費用: 直接のスクロールは解き直し 0・組み直し 0 で、styleLayout は :core 5〜6 µs・Chrome 3 µs（1.97〜2.07 倍。60 Hz の 1 フレームの 0.04%）。箱の木と配置の入口の費用（台帳と規則の事実の読み・作業域の片付け） |
| 再現せず | [BX-313E](#bx-313e) | CPU の保持層で混合する子が消える事象は再現せず。`RetainedEffectsParityTest` で継続確認 |

<a id="wpt-audit"></a>

### 1.7 WPT の不合格の分類（2026-12-14）

`:core:wptTiers` の結果（2026-12-13・BX-313C ② の後）のうち、数える対象（JS を持たない reftest と layout。段 1 は 15,126 件・合格 9,315 件）の不合格を、テストと読み込むスタイルシートが使うプロパティ・セレクタ・@ 規則・関数の名前で分けた。名前の対応は `PropertySpecs` を正とした（`COVERAGE.html` の §3.3・§3.4 は古く、`safe`・`first`・`horizontal-tb` などを無いものに挙げる。作り直しは BX-263 ③）。値の単位、場合ごとの規則は分けていない。

| 区分 | 段 1 | 段 2 |
| --- | ---: | ---: |
| 実装済みの名前だけで書かれた不合格（既存の機能の不整合。値・規則の欠けを含む） | **4,563（79%）** | 452（53%） |
| 未実装のプロパティ・関数・@ 規則・セレクタを使う | 742 | 378 |
| SVG を含む・部分対応の名前を使う | 502 | 15 |
| 不合格の計 | 5,807 | 845 |

段 1 の不整合は少数の規則にまとまる。段ごとの割り当て（件数は直れば合格しうる上限。偶然の合格の入れ替わりを含む）:

| 段 | 主な系統 | 件数 |
| --- | --- | ---: |
| [BX-344](#bx-344) | 縦書きの絶対配置（abs-pos-non-replaced-vlr / vrl 224・-icb- 28）、CSS2/positioning、各整形の abspos、css-position の行の中の箱。§1.1 の 重さ「高」の問題 と同じ静的位置の誤りかを確かめる | 548 |
| [BX-345](#bx-345) | `::first-letter` の句読点 303、改行の規則（line-break の括弧類 117 ほか）、空白の処理 117、行の高さ、生成内容・カウンタ・マーカー | 1,105 |
| [BX-350](#bx-350) | `*-applies-to`（表の中の display ごとに全ての要素に効くかを試す 291 件。位置指定の分は BX-344 に数えた）、CSS2/tables（無名の箱 42・固定の表 14） | 367 |
| [BX-346](#bx-346) | CSS2/normal-flow 255（min/max の寸法）、aspect-ratio 99、contain-intrinsic-size、直交する書字方向の寸法、margin・float、css-overflow、css-ui | 886 |
| [BX-347](#bx-347) | css-grid/alignment 141（揃えによる大きさの変化 44 ほか）、css-flexbox 220（最小の大きさ・比率の画像・ベースライン）、grid-items・subgrid | 581 |
| [BX-323B](#bx-323b) | CSS2/backgrounds 218（background-position 105）、background-size 100、mask-image 63、枠・border-image、グラデーション、変形・フィルタ | 736 |
| [BX-348](#bx-348) | `@charset`・文字コード、CSS1、css-variables 55、css-color 60（古いシステム色の別名 23）、css-values、css-conditional、css-cascade | 323 |
| [BX-343](#bx-343) | 段 2: css-break 137・css-contain 123・css-anchor-position 119・css-multicol 34・css-ruby 17 | 452 |

残りは CSS2/bidi-text ほか 17 件。段 2 の css-shapes（`shape-outside` 202）と css-text-decor の未実装のプロパティは機能の追加で、[機能計画](17_feature_plan_2026-12-24.md) の範囲。分母のうち JS を走らせる script 2,122 件・reftest-script 2,553 件と crashtest 589 件は真合格に数えないが、段 1 の 45.7%（9,607 / 21,018）の分母には入る（主の指標は数えられる種類だけの率。§4.3）。数える対象の reftest と layout だけなら 61.6%。

<a id="structure-audit"></a>

### 1.8 構造の再監査（2026-12-15）

`0f71a918` を 2 つの独立した調査で調べた。**実測**は `StandaloneHost`・CPU 描画で再現したもの、**コード**は実装から分かるもの。時間は 1 回の実行の p50 で、交互 A/B ではない（伸び方だけを根拠にする）。再現のプログラムは残らないので、各段の初めに下の条件を自動テストへ移す。

| 優先度・段 | 根拠 | 再現条件と観測 |
| --- | --- | --- |
| 解消済み | [BX-323D](#bx-323d)・[BX-329](#bx-329) | フレーム確定後の DOM 変更、ID だけの更新、変形の補間と描画時刻の当たり判定を修正 |
| 解消済み | [BX-352](#bx-352) | 変更の直後の問い（高さを 20 → 70 に変えて読むと 20、足したばかりの要素は 0）と問いの費用（全層の索引の作り直し。16,000 行の表で `setScrollTop` と 1 フレームが 17.8 ms・9.6 MB → 0.066 ms・2.6 KB） |
| 高 [BX-354](#bx-354) | 実測 | 1 件の文字の変更が子の総数に比例（560px のスクロール容器。値は §4.4）。flex・grid・表は全体が 1 つの `FlowChunk` で鍵が無く、`FlexFlow`・`TableFlow` は全項目を、`SceneEmitter` は画面の外の子まで組み直す。ブロックの流れは塊で使い回す。表と flex は BX-354 で解消（2026-12-18。grid が残る） |
| 解消済み | [BX-351](#bx-351)・[BX-323B](#bx-323b) | DPR の伝播、候補画像の選択、動画の寿命、DOM の深さ上限を修正 |

[再現条件と計画の見直し](12_implementation_notes_2026-12-17.md#structure-audit) を参照。描画時の CSS 再解析は BX-329、計測対象の追加は BX-353、Chrome 比の未達場面は BX-355 で判定する。

<a id="scaling-audit"></a>

### 1.9 構造の再監査（2026-12-22）

`f913acbd` を 4 つの独立した調査と再現のプログラムで調べた。**実測**は開発機・CPU 描画・1 回の実行の p50 で、交互 A/B ではない（伸び方だけを根拠にする）。**コード**は場所を読んで確かめたが測っていないもの、**報告**は調査の指摘のまま確かめていないもの。着手の段の初めに、実測は自動テストへ移し、報告は先に確かめる。

| 段 | 根拠 | 再現条件と観測 |
| --- | --- | --- |
| 解消済み（rc.7） | 実測 | 折り返すたびに段落の全文を読み直した（1 万語の 1 文字の編集。交互 A/B 3 回の中央値で 47.8 → 1.9 ms）。取得した画像が 256 件を超えると全てを忘れて取り直し、300 枚の頁の取得が止まらない（今は 1,000 枚でも 1 枚 1 回）。隣の兄弟を渡す `after`・`replaceChild` などで並びが変わる。GPU の待ちが 1 度時間切れになると以後の全てのフレームが落ちる |
| [BX-369](#bx-369) | 実測 | float の横の BFC の入れ子が指数で増える（深さ 2・6・10 で整形 104・6,032・170,000 箱。10 段で 86 ms・166 MB）。割れない 4 万字の語が 650 ms（5,000 字は 9.2 ms）。塊の鍵の無い流れの 8,000 行の 1 件の編集が 2.4 → 22.8 ms。flex の項目の中の 8,000 行の編集は 4.4 ms（`min-width: 0` なら 1.6 ms） |
| [BX-369](#bx-369) | 実測 | 解き直しが文書の大きさに比例する。`:root { --gap: 2vw }` の幅の変更で 1 → 2,004 要素、カウンタのある 2,000 行のスクロールで 4,005 要素（2.85 → 10.9 ms）、背景だけを変えた親の直下の 8,000 子で 8,001 要素（4.1 ms） |
| [BX-370](#bx-370) | 実測 | 規則を 1 つ足すと全体を組み直し（2,000 行で 13.4 ms・4,035 要素）、動いている補間が初めへ戻る（x が 166.4 → 9.6）。5 段の子孫結合子は深さ 10・20・40 で 0.10・0.87・8.9 ms。`querySelector("#id")` は 16,000 要素で 97 µs（`getElementById` は 1.8 µs）。`innerHTML = ""` は 4,000・16,000・64,000 子で 9.5・251・6,459 ms |
| [BX-371](#bx-371) | コード | 滑らかなスクロールは論理の段だけで進み、論理が塞がる間は止まる。ローカルの画像は描画のスレッドで読んで復号し、覚える上限は枚数だけ。GPU は画像が替わるたびに溜めた図形を吐き、Vulkan は提示のたびに完了を待つ |
| [BX-373](18_public_api_design_2026-12-24.md#bx-373) | コード | 公開の時刻が整数のミリ秒、ポインタの入力に修飾キー・押しているボタン・時刻・種別が無い、利用者のコードの例外の出口が 1 つに決まっていない。alpha の後では互換を壊さずに直せない |
| [BX-372](#bx-372)（直した） | コード | push の CI が Linux だけで `:core-vulkan:test` を回さない。`ArchitectureHealthTest` は 1 クラス 1,661 行 |

測って影響が小さかったもの（段にしない）: コンテナ問い合わせの全断片の走査は 8,000 行で 2.2 → 2.9 ms、画像が 1 枚ずつ届くときの組み直しは 1 枚あたり 6 箱で一定。

<a id="contracts"></a>

## 2. アーキテクチャ原則と中間表現の契約（Engine v3.5）

### 2.1 8 つの設計原則（目標を含む）

1. **入力と出力の完全分離（不変の `LayoutFragment`）**: レイアウトは `(BoxNode, Style, ConstraintSpace) → 不変の LayoutFragment` の純粋関数とし（切り出した断片は `ConstraintSpace` の印 `BreakToken` を持ち、値等価で鍵に入る。断片化の再開の入力 `BlockBreakToken` は段組の容器の 1 回の組みの中だけで受け渡し、記憶にも次のフレームにも持ち越さない）、可変な途中状態を断片木に残さない。
2. **群で共有する型付き不変スタイル（BX-160 基盤＋構造化値）**: 継承性・利用箇所ごとの不変群（`InheritedStyle`・`BoxGeomStyle`・`VisualStyle` 等）を維持しつつ、生文字列の再パースを廃して構造化値・構造化 `CssColor`・簡約済み `calc()` を持つ。
3. **階層的・数値 ID の `DisplayScene`**: `SceneEmitter` が `(LayoutFragment, 最新の BoxNode)` から親相対の `DisplayScene` を構築し、動的値（スクロール・補間・`will-change`）は `PropertyTrees` に分離する。描画は DOM を読まない（要素の番号と `id` も箱で確定した値を読む。決定 DN。BX-323D）。
4. **単一のメモ化言語・プロセスグローバル状態ゼロ**: 変更検知の入口はビューに閉じた追記専用の `ChangeLedger` のみ。DOM の汚れ印（`DIRTY_*`）や版番号カウンタを禁止し、状態は全て 1 ビュー（`EngineView`）に閉じる。
5. **単一レンダラ・論理と描画の完全分離**: `:core` の単一経路（RHI + CPU）に統一し、`LogicLoop` が確定した不変 `RenderFrame` のみを描画スレッドが参照する。
6. **宣言的単一ソース＋Gradle 統合コード生成（BX-315 新設）**: CSS プロパティ定義を `PropertySpec` へ一元化し、スタイル群・型付き公開 API・検証・シリアライズの重複手編集をなくす。HTML の要素の扱いも要素定義の登録表 1 つから引く（決定 DM・BX-323C）。
7. **論理座標・IFC 全体成形・`BreakToken` 断片化（BX-319 新設）**: レイアウト内部を論理軸で統一し、インラインは IFC 全体で Bidi・空白・成形を解き、断片化は列ごとに前の列が返した再開の入力（`BlockBreakToken`）から上へ組む（`ColumnFlow`・`Fragmenter`。決定 CV）。
8. **型付き `DrawOps` と単一保持合成プロトコル（BX-321 新設）**: 描画命令から DOM/UI 荷物と部品の種類を除いて視覚プリミティブへ純化し、保持層プロトコルを `RetainedLayers` / `LayerStore` の 1 本へ統合する。

### 2.2 5 層の単方向アーキテクチャ（目標）

| 層 | 所有するもの | 境界 |
| --- | --- | --- |
| L5 ホスト・ビュー | `EngineView`、`LogicLoop`、入力、時刻、ホストサービス | 論理側が不変の `RenderFrame` を確定し、描画側へ渡す |
| L4 シーン・合成・描画 | `DisplayScene` 内の描画順と `PropertyTrees`、型付き命令、保持層 | 最新の箱と断片を受け取る。CPU・GL・Vulkan は共通の合成契約を使う |
| L3 レイアウト | 論理座標、`ConstraintSpace`、断片化、内在サイズ | 不変の `LayoutFragment` に未解決の配置情報を含める |
| L2 DOM・CSS・箱 | `ChangeLedger`、不変スタイル、`BoxNode`、`BoxExtras` | 対話状態から表示に必要な値を確定する。描画中に DOM へ戻らない |
| L1 基盤 | テキスト成形、メディア、ラスタ、3D、RHI | 上位のビューやレイアウトに依存しない |

現行の `PropertyTrees` は Scroll と Transform を持つ。Clip と Effect の参照を独立させるのは BX-313C。スクロール保持は BX-313F で補間の層と同じ保持層に統合した。

### 2.3 中間表現と記憶の予算

DOM の後、バックエンドの前に置く中間表現は **3 段（`BoxNode` → `LayoutFragment` → `DisplayScene`）** のまま維持する。表外の鍵や持ち越しを足す場合は先に本表と `cross-frame-state.txt` を更新する。BX-354 は flex・grid・表にも `FlowChunk` の鍵を持たせる。表の行の帯は L3 の行に書いた（2026-12-18）。flex・grid は着手の初めに書く。

| 層 | 中間表現 / 記憶 | 記憶の鍵 | 備考・更新予定 |
| :---: | :--- | :--- | :--- |
| **L2** | `BoxNode`（`layout` ビュー共有） | 凍結 `ChangeLedger` の `touches`＋親継承群 `==`＋`InheritanceRecipe` | 希少欄は `BoxExtras`（BX-312C。どれも持たない箱は共有の `NONE`）。項目の印は文脈の符号 `context` |
| **L2** | —（`StyleSource#sharing`） | 1 回の箱の木組立の間だけ `(親 Style ==, MatchedRules, hidden, 寸法容器 ==)` | 組立終了時に破棄（持ち越しなし） |
| **L3** | `LayoutFragment` / `ChunkedFlow` | `(BoxNode ==, ConstraintSpace 値等価, BreakToken 値等価)`・`FlowChunk.slots`(4)・`MinMaxSizes` は `(BoxNode ==, MinMaxContext 値等価)`（1 箱 2 文脈まで。文脈は箱自身の書字方向と宣言だけで鍵の欄に絞る〈直交フローの根は全欄・ブロックの寸法に % を持つ箱は使えるブロック寸法・他は捨てる〉。部分木の中身から親へ伝える印は読まない。BX-330 ③）。前回の候補は親の前回の断片の子の並びから `(節 ==, 疑似要素)` で引く（1 回の親の整形の作業域 `PriorChildren`。BX-335）。表の行の帯は `(BoxChunk ==, TableBand.Input 値等価)`（列の線・間隔・% の基準・方向・書字方向・使う枠線・上書きの行の高さ）。塊は行グループの子の塊と、行グループの外に続く行の塊。`rowspan` は行グループの端で切り、帯の外へ届く `rowspan` を持つ帯は次の帯とまとめて鍵を持たない。帯の要約 `TableBand`（格子の位置・列の寄与）は同じ塊で文脈が同じなら前回のものを使う（`FlowChunk#facts`。border-collapse の表は使わない。BX-354）。flex は箱の塊ごとの項目の要約 `FlexRun`（基準の大きさ・仮の主軸の大きさ・最小と最大・column の幅と内容の高さの断片。鍵 `(BoxChunk ==, FlexRun.Context 値等価)`〈内容の幅と高さ・方向・折り返し・`align-items`・legend・書字方向・ビューポート〉）と、塊から始まる行の区画（折り返さない容器は塊の全ての項目）の断片 `(BoxChunk ==, FlexSegment.Input 値等価)`〈区画の要約の参照 `==` と始まり・終わりの位置・区画が読む主軸の大きさ〈折り返す容器と row だけ〉・柔軟な長さを解いた主軸の大きさ〈解く余りがあるときだけ〉・容器で 1 つの置く値 `Place`〈行の交差軸の大きさとベースライン・揃えの余り〉・横の始点〉。縦に積む位置は流れの `chunkY` が持つ（前の項目が伸びた区画は組み直さない）。前回の要約との対応は塊の並びの突き合わせ（追えないときだけ表）。`order` を使う容器は並べ替えた 32 項目ずつで鍵を持たない。grid は箱の塊ごとの項目の要約 `GridRun`（項目・線の指定を解いた位置とまたぐ数・共有する軸。鍵 `(BoxChunk ==, GridRun.Context 値等価)`〈線の名前・明示的なトラックの数・legend・書字方向〉）、塊の配置 `GridPlaced`（鍵 `(GridRun ==, GridPlaced.Key 値等価)`〈自動配置のカーソル・前の塊から終わりのカーソルの後ろへはみ出す占有・前の暗黙のトラックの数・固定する軸の数・流れの向き〉。`order`・dense・自動配置の主軸の明示の位置・`auto-fit`・サブグリッドとして測る容器は鍵を持たず、全てを 1 つの占有表で置く）、列の寄与 `GridCols`（鍵 `(GridPlaced ==, GridCols.Key 値等価)`〈寄与の文脈・行の定義・間隔〉。1 本の列だけの項目はトラックごとの最大へ畳み、またぐ項目とサブグリッドは項目のまま）、塊から始まる行の帯（前の塊の項目がまたがる行は次の帯とまとめる）の断片 `(BoxChunk ==, GridBand.Input)`〈帯の列の寄与の `==`・始まりと終わりの位置と行・容器の値 `GridBand.Frame`〈列の寸法と位置・内容の幅と高さ・間隔・揃え・方向・書字方向・ビューポート〉・帯の行の定義〉。行を全体で解く容器（鍵の無い配置・列の向きの自動配置・高さの確定・fr と % の行・サブグリッド・直交する項目・高さの上限と下限で内側の高さが内容と違う）は帯を 1 つにし、内側の高さも鍵に入れる | 書字方向・`edgeBasis`・置換要素文脈を含む。`percentHeightBase` と `availableBlockSize` は読む子だけに渡す。直交根と `@position-try` はリサイズで無効化。段組の再開入力 `BlockBreakToken`、`Fragmenter#nestMemo`、`ColumnFlow` の試行結果はその組み立て内だけで使う |
| **L4a** | `DisplayScene` / `PropertyTrees` | 断片と最新の箱の同一性、`FlowChunk` の同一性、窓・更新範囲、受け取った経路の `OofRoute.same` | 到達範囲 `SceneLayer.reach` も共有。BX-313A/BX-313C では Top Layer の順序と継承する空間参照が変われば該当出力を更新する。フレーム内 ID だけで前回と照合しない。経路を次の子の箱で分けた表 `OofRouteTable` と差し込みの作業域 `OofOrder` は 1 つの層の子を組む間だけ（BX-313B。記憶ではない） |
| **L4a** | 直近の `PropertyTrees`（`PropertyTreesMemo`） | シーンの根・`ScrollOffsets`・`MotionFrame`・`PaintOffsets` の `==`、ビューポートの大きさ、動いている節があるときだけ時刻 | 文書ごとに 1 つ（`LiveDocument`）。BX-382 で `EngineView` の欄から分けた |
| **L4b** | `RetainedLayers` / `LayerStore` | `Layerization.Shape`（キー列・スケール列）、DPR、`LayerDamage`。背景は要素 ID ごと。`RetainRefusal` は直近 1 件の理由・形・入力（背景色、根の分離、予算の空き）・範囲を持つ | 形が値等価で入力が同じ、かつ差分が全面でなく拒否範囲に重ならない間だけ拒否を再利用。置き場には拒否を記録しない |
| **L4b** | `ScrollLayerization` | 変形の木の層割り・スクロール量が 0 でないコンテナの層の列・根の層を参照一致で 1 層だけ記憶。`ScrollLayering.together` もここで判定 | 中身の鍵はコンテナの補間の鍵の符号を反転。窓は 64px 単位と 1/256 画素の端数で表し、`LayerStore.shift` でずらす。`ScrolledContent` はフレーム内限定 |
| **L4a** | 背景効果の依存範囲（BX-313I） | 変わった効果: 新旧のシーンの層と当該フレームの空間参照（`SceneDamage` が対にした層・下りない部分木は子孫の印 `backdropBelow` の道）。変わらない効果: 走査器の記録 `BackdropRecord`（BX-305。要素 ID ごとの読む範囲） | 新しい記憶は足さない。記録は描き直した範囲に掛かるものを持ち越さない（消えた・動いた要素の古い記録を残さない）。読む幅の式は `LayerEffects.backdropReachOf` の 1 か所 |
| **L4b** | 作業テクスチャ（`GpuWorkLayers`。BX-313H。予算は毎フレーム `min(既定 512 MiB, 面の予算の空き)`。BX-313J） | 物理寸法（使う範囲を 64px 刻みで切り上げ。主の描画先と同じ寸法はそのまま）。形式は RGBA8 の描画先だけ | 使用中・空き・GPU の完了待ちを分けて持つ。使う範囲を毎回 `GpuTexture.use` で設定し、前の画素を前提にしない（グループを開くたびに消す）。空きは 8 フレーム使わなければ閉じ、閉じた層は `framesInFlight` のフレームの後まで会計に残す |
| **L4b** | 資源の勘定（`ResourcePool`・`ResourceAccount`。BX-313J） | 鍵なし（値の会計だけ: 描画器ごとの分類のバイト・最大・確保と回収の回数・削られた印） | 予算はホストが作ったもの（プロセスに 1 つの状態ではない。渡されない面は自分だけの上限の無い予算）。書くのと返すのは描画器の描くスレッドだけで、予算は持ち主を起こすだけ |
| **L4c** | 動画の再生と音の流し先（`ImageProvider` の再生の表。BX-261・BX-367B） | 要素の再生の状態 `MediaPlayback ==`（要素が今の `src` ごとに持つ実体で、箱の写し `DomValues#media` → `VideoContent` → `SceneVideo#key` と渡る。GIF の画像は URL） | 確定したシーンの動画の鍵に無くなれば閉じる（文書の差し替え・削除・`src` の変更）。同時に開くのは 16 本まで（越えた要素は「再生できない」の画）。再生の状態は仕様の状態で、記憶ではない |
| **L4c** | 取得した画像（`HttpImageFetcher`。復号した画素と寸法） | URL。`EngineView` が使う画像を全て聞き直すたびに区切り、前の区切りから聞かれていないものだけを 256 件まで古い順に手放す | 使っている画像と取得中の画像は手放さない（手放すと取得が収束しない）。バイト数の上限は [BX-371](#bx-371) |
| **L5** | 起床条件（BX-338） | ビューごとの未処理入力、確定フレーム、補間、次の期限 | 論理側が状態を公開する。照会は読み取り専用 |
| **L4c** | `HostContentCollector` | `(PropertyTrees ==, 聞くホスト ==)` | 実装済み |
| 入力 | 編集の平文 `EditText`（`HostEditor#text`。BX-381） | ブロックごとに `BoxNode ==`（同じ箱のブロックは前回の段落をそのまま使う） | フォーカスのある編集の根 1 つだけが持つ。1 文字打って作り直すのは、その段落と祖先のブロックの並びだけ。根の箱が同じなら同じ実体。フォーカスが離れたら捨てる |
| DOM | 状態の値の束縛 `NodeBinding`（BX-382） | 項目ごとに最後に写した値（文字列の値）。降りる先は、部分木の読む名前の印（`SelectorIndex#nameBits`）と変わった名前 | 節が持つ（ビューの側に控えの表は無い）。行は鍵で節ごと使い回す。読み解いた物 `BindingPlan` は行の写しが雛形の節と分け合う |
| **L1** | `TextMemo` | 書体 `==`、文字列、整形指定 | 成形結果または未成形の幅を保持。語は範囲で引き、外れたときだけ文字列を作る |
| **L1** | `DeclarationMemo` / `RuleSet` / `paintMemo`・`Style#transitions` | （プロパティ添字、字句） / `RuleSet ==` / `Style ==` | 遷移の組はスタイルごとに 1 回解く |
| **L1** | `OtShaper.FaceLayout#lookups` | `OtShaper.Request` 値等価（文字体系、言語、GSUB の札と値、GPOS の値） | 面ごと 64 件で空にする。`Plan` は必要な字形の集合を持つ。lookup ごとの要約と GDEF のマーク集合は書体表の不変の値 |
| **L1** | `SelectorQueryCache` | セレクタの文字列 | 文書の `InteractionState` が持ち、256 件で空にする |

*(注: `RELAYOUT` 時の `StyleSource.history`・アンカーの `ANCHOR` 履歴・`StackingMotion` の `MOTION` は「記憶」ではなく論理側が `BoxNode` へ渡すフレーム入力であり、描画側はその不変値を読むだけである。)*

### 2.4 今の実装の要点

境界ごとの入力と責務を示す。詳細は [実装・検証記録](12_implementation_notes_2026-12-17.md#contracts) を参照。

| 経路 | 現行の実装と注意点 |
| --- | --- |
| モジュール | `:core`・`:core-gl`・`:core-lwjgl` は Java 21。MOD（`mod/`。ルートに含めない単独のビルド）は Java 21・NeoForge 1.21.1。`:core-desktop` と `:core-vulkan` は Java 25。エンジンのパッケージは `io.github.bulixengine`（モジュールをまたぐ分割パッケージ 0）、MOD は `com.nishiyu.enderframelib`。起動引数は `bulix.*`（エンジンの本体は読まない） |
| MOD との境界 | Minecraft 固有の定義・資源・設定は MOD に置く。Java の内部参照は本番・テスト・開発用とも 0。MOD は単独のビルドで、`bulix-{core,gl,lwjgl}` を `bulix_version` で引き（既定はローカル Maven、`-Pbulix.repo`）、配布 JAR の `META-INF/jarjar/` に JAR ごと内包する（NeoForge は PLUGIN 層に載せる）。開発起動は同じ JAR を起動の層に載せる。`bulix-lwjgl` の LWJGL は `requires static`（専用サーバーに LWJGL が無い）で、読めない層では GL と GLFW が「使えない」と答える（[BX-367E](18_public_api_design_2026-12-24.md#bx-367-5)） |
| 公開 API の境界 | [7 つの公開面](18_public_api_design_2026-12-24.md#bx-359) を依存方向と安定度で区別する。`core.*`・`common.*` は内部実装（`common` は `document` ← `view` ← `input` ← `host` の一方向）。5 成果物は明示の JPMS のモジュールで、core は公開の 12 パッケージだけを export し、`gl`・`vulkan` の実装は装置のモジュールへ限定して export する。起動用の `EnginePlatform` と診断用の `InspectableView` は export しない橋 `internal` に置き、公開の型からは呼び元と型の組で許した参照だけを使う（[BX-367D](18_public_api_design_2026-12-24.md#bx-367-4)） |
| 寿命と再生 | ビューの終了は `ViewLifecycle` が要求（閉じた印・`onClosed`・文書を外す仕事を入れる）→ 待ち（`LogicLoop#await`。動いている論理の仕事と `onDocumentDetached` の後。上限なし、割り込みで未完了を投げて呼び直しで続ける）→ 解放（描画の側の錠 `renderLock` の中で出力・描画器・画像と音を閉じ、各段を `CloseFailures` で個別に試す）の順。エンジンは子が全て一覧から抜けてから共有装置を解放し、子の論理の側からの終了は状態を変えずに断る（[BX-367A](18_public_api_design_2026-12-24.md#bx-367-1)）。動画は要素が今の `src` ごとに持つ再生の状態 `MediaPlayback`（`HtmlElement#mediaPlayback`）の参照を、箱の写し `DomValues#media`・描画の命令 `VideoContent#playback`・シーン `SceneVideo#key` を通して `ImageProvider` の再生・音の出口・保持の鍵にする。同じ URL の要素・文書・ビューは再生を分け合わず、確定したシーンに無くなった鍵の再生を閉じる（[BX-367B](18_public_api_design_2026-12-24.md#bx-367-2)） |
| フレーム | `EngineView` → 凍結した `ChangeLedger` → `LogicLoop` → `V3Frame` → `RenderFrame`（確定の順の番号と文書の世代を持つ。確定していないものは 0）。ホストは `RenderFrame.at` で描いた値を `EngineView#noteDrawn` で通知し、カーソルと当たり判定がその時刻の変形を読む。公開の `View` は `frame` も `stepLogic`＋`render` も同じ経路（`EngineSurface#step`・`present` → `StandaloneHost#drawFrame`）で、確定したフレームと描き終えたフレームを `FrameSnapshot`（`common.ViewFrameSnapshot`。シーンと変形の木だけを読む。要素はハンドル `common.NodeHandle` の番号と節の実体で `SceneQuery#pathTo` が引く）として出す |
| 補間 | 持ち手はビューに 1 つ: 書き手 `StyleAnimator`（`core.css`）がスタイルの解決の段で始動を決め（始動判定は `TransitionStarts`）、再スタイルで動かすプロパティの項（要素・疑似要素ごとの遷移とキーフレーム。端は型付きの `MotionValue`）と描画の側のチャネル（不透明度・変形・文字色・背景色）の曲線 `MotionCurve`（`ChannelCurves` が作る）を同じ時刻で 1 つの不変の表 `MotionTable` に載せ、フレームの確定で公開する（`InteractionState#motionTable`。どのスレッドからも読める）。フレームの外の組み立てが始めた補間は次のフレームの時刻に始める（保留の開始）。描画・重ねの文脈は公開した表を時刻で引き（`ViewMotion` → `MotionFrame`・`StackingMotion`）、文書から外れた節の項と曲線は捨てる（BX-329） |
| 画像・SVG | 取得側が復号し、箱を作るときに `ViewImages` から画像を選び、`ReplacedInput`・`LayerImages`・`SvgSnapshot` に写す。寸法・描画・当たり判定で候補を共有。画像の到着や参照先の変更で参照元を更新する。EXIF の向きは保存寸法と分ける |
| ビューポート | `FragmentPipeline#restyleWith` がルートと寸法に依存する要素を更新。DPR だけが変われば候補画像とシーンの描画項目を更新し、メディア条件が変われば全体を再計算する |
| ビューポートのスクロール | 箱を作るときに `ViewportOverflow` がルートの `overflow`（`visible` で `contain: paint` が無ければ body の値）をビューポートへ伝え（`visible` は `auto`、`clip` は `hidden`。`Style#viewportX`・`viewportY`）、伝えた要素の使用値は `visible`。文書の根の箱（`BoxRole.DOCUMENT`）はビューポートの大きさのスクロールコンテナで、量は内側の箱と同じ `ScrollState` に文書の節の 1 項目で持つ。番号 0 の根の層は `DisplayScene#scrollerOf` が節で引く。根の子の `fixed` は `ScrollTree.place` が留め、深い位置の `fixed` は `OofRouter` が基準 `OofBase` を付けてビューポートから置く。中身は内側の箱と同じ保持層（BX-313F）で、鍵は `ScrollLayering.VIEWPORT_CONTENT_KEY`、層にできるかは `ViewportContent#eligible` が値で決める（ビューポートに留まる `fixed` の層〈`ViewportContent#pinned`〉が中身の全部の後に描かれること）。留まる層は走査が中身の節の外に置く（`SceneTraversal#outsideContent`）。層にできない文書と、ほかに保持層のある文書は見える帯の全面の描き直し。口は `Document#getScrollingElement`・`getScrollX`・`getScrollY`・`scrollTo`・`scrollBy` とキー（`ScrollInput#key`）。`scroll` イベントは受け手のある箱にだけ作る。ホストは `EngineView#setViewportScrollbars` でスクロールバーを隠せる（WPT の撮影は隠す） |
| スタイル | `PropertySpecs` → 生成した型・文法 → `CompiledDeclarations` → 不変のスタイル群。`Storage.VALUE` は `TypedValues` で宣言ごとに 1 回解く。寸法に依存する長さは式で持ち、各型が箱の寸法で px に解く。整数は `long`、auto は `Style.NO_INTEGER` |
| 節の識別 | 箱は作るときに節の番号（`BoxNode#number`・文書の外は `paintHandle` が 0）と鍵（作者の `id` か節が持つ派生鍵 `~番号` の文字列の参照。文字の節は番号から作る）と使い捨ての節の印を写し、箱を使い回す照合（`sameIdentity`。生成した箱も持ち主で照らす）に入れる。レイアウトの入力の照合には入れない（読み手は最新の箱を読む）。`SceneLayer` の `nodeId`・`key()`・`paintHandle()` と補間の鍵 `StackingMotion#keyOf` は箱から読む。層の `node` は論理の側だけが使う不透明な参照（番号の再利用で取り違えない）。スクロール量の写し `ScrollOffsets` は論理の側の `common.ScrollState` が番号を写して作り、描画は番号で層を引いて `node ==` で照らす。補間の表 `MotionTable` のチャネルの曲線は番号の鍵と節の参照を持ち、節の番号が鍵と違えば（外した・番号を振り直した）読まない（BX-323D・BX-329 ⑦・決定 DN） |
| 箱 | `InvalidationSets` と `InvalidationScope` で変更範囲を決める（`:has()` の先行する兄弟は `+` の段の数 `precedingSpan`。BX-334）。兄弟を対象にする `:has()` の照合は相対セレクタの形で候補を絞り、単純な `~` は 1 回の組み立ての作業域 `SiblingHasScan` を使う。希少な入力は `BoxExtras` に閉じ、置換要素には `ReplacedInput.Kind` を渡す。`::first-letter` は持ち主の `BoxExtras.firstLetter` から、箱を作るときに流れ（`flow`）で最初の文字を文字の箱と残りに分ける（`FirstLetterBoxes`。道の上の箱は流れだけ替えた写しで元の箱 `original` を持ち、`children` と DOM の対応は変えない。BX-345） |
| レイアウト | `LogicalBox`、`BoxSizing`、`Baselines` が軸・寸法・基準線を決める。段組は `ColumnFlow` と `Fragmenter`。アンカーの位置指定と物理座標の変換境界を維持する。Grid の自動配置は `GridOccupancy`（lane ごとの 64 位置のビット列。dense は幅・位置ごとに入らない lane の次を覚える）。空の `auto-fit` は全て空でも潰し、線は潰す前の番号で解いて写す（BX-333）。前回の子の断片は `PriorChildren` で引く（グリッド・流れの外の箱・段組のスパナー。順に当たれば 1 回、外れたら鍵の表を 1 度。ブロックの流れは `BlockFlow.Cursor`、表は `TablePriors`、flex と grid は容器の整形の作業域 `FlexChunks`・`GridChunks`〈前回の塊の要約の突き合わせは共通の `ChunkPriors`〉。BX-335）。表・flex・grid は箱の塊ごとの要約と区画（表の行の帯 `TableBand`、flex の項目の要約 `FlexRun` と行の区画 `FlexSegment`、grid の要約 `GridRun`・配置 `GridPlaced`・列の寄与 `GridCols` と行の帯 `GridBand`）を `FlowChunk` にして、容器全体の結果は要約の足し合わせで決める（BX-354）。grid の自動配置は塊ごとに前の塊の終わりのカーソルとはみ出す占有から続ける |
| 行と書体 | `InlineItemsBuilder`、`InlineBidi`、`InlineLineBuilder` が行を作り、`OtShaper` が成形する。描画側で再度並べ替えない。折り返しの機会は `LineBreaker`（UAX #14）で、字のクラスは ASCII の表と Unicode の LineBreak.txt から生成した区間の表 `LineBreakClasses`（`line-break.txt`。生成は `scripts/GenLineBreakTable.java`）で引き、`line-break` の厳しさ（`StyleFacts#lineBreak`）で CJ・IN と和文の約物の扱いを変える（BX-345）。要素の境目をまたいで割れない並びは、行を組む側が文字の項目の後ろへ続く分の幅（`LineContinuation`。間の箱の端を含み、末のぶら下がる空白を除く）を最後の語と一緒に入るかに数えて、まとめて次の行へ送る（戻して組み直さない）。行末にぶら下がる空白（最後に置いた語の末の分）は揃えと両端揃えの幅に数えない（折り返した行と畳む空白では無条件、保つ空白の強制の改行の前では入らない分だけ）。成形は要求ごとの `OtShaper.Plan`（lookup の並びと、当たるために並びに要る字形: 1 字で当たる lookup の最初の字と GDEF のマークの和＋2 字以上を照らす lookup ごとの 2 つの集合）で、どの lookup も当たらない並びを成形せず字ごとの経路で測る（大きさに依らない）。掛ける側は lookup ごとの要約 `GlyphDigest` に無い字で副表を引かない（BX-336）。書体の記憶 `positionMemo` の値は成形した並び `ShapedText` か成形しない並び `Plain`（幅と、描く側が求めた送り位置）で、行を組む側は語の範囲のまま引く（`FontFace#advance(text, start, end, style)`） |
| OOF | 子の断片の未解決の位置指定は、親が子を置いた位置で `Pending.lift` して一度だけ上へ渡す（行の原子は `InlineSpans.liftAtoms`。決定 DD）。描画先が異なれば `OofPath` → `OofRouter` → `OofRoute` で渡す（5 項以上は表 `OofRouteTable`、差し込みは `OofOrder`。BX-313B）。道はインラインの箱・原子・sticky を通り `display: contents` を飛ばす（置くのは `OofHosting`）。間の層が動く項は位置の基準 `OofBase` を持ち、たどる側が置いた層の子の原点を `OofBases` で渡して `ScrollTree.place` が置く（BX-313C ①）。置く層は道の上の重ねの文脈か、後に位置指定の中身を描くかもしれない兄弟がある最も内側の段（`OofRouter.laterMayPaint`。フレックス・グリッドの項目は常に）。道の途中の OOF は、その箱が置かれた層を通る道に組み替える（BX-313C ②）。現行の制限は §1.1 |
| Top Layer | 所属と順序は対話状態 `InteractionChains` だけが決める（積むたびに通し番号。文書から外すと出る）。箱の `BoxExtras.topLayer` に写し、`SceneLayer` は所属の印と順の数（Top Layer の層では表示順の番号）を持つ。描画と当たり判定は `SceneLayer.compareStackOrder` で同じ順に並べる。`ua.css` の最大 z-index は無い（決定 DE） |
| 描画命令 | 部品は図形・文字・枠に分解する。置換内容は `ItemContent`、SVG の画素は `RasterImage`、切り出しは `ImageCrop` に持つ。属性表 `events` と文字列への埋め込みは廃止。背景・マスクの敷き詰めは格子を持つ 1 項目 |
| 描画と合成 | CPU は `DamageRegion` の重ならない領域ごとに描く。GPU は `GpuLayerBatch` で重ならない不透明度だけの兄弟をまとめ、`GpuWorkLayers` で物理寸法を 64px 単位にそろえて再利用する。GL の上下反転は画面への出力時だけ |
| 部分描画 | `SceneDamage` と `BackdropRecord` が背景効果の参照範囲を反映する。スクロールと補間は同じ保持経路を使い、層の出入りでも新旧の範囲を更新。拒否と再利用の条件は §2.3 |
| 背景とマスク | キャンバスの背景はルートを基準にビューポートへ描く。根が合成効果を持つ場合は根のグループ内で描く。空のマスクは子孫も隠し、`mask-composite` の add 以外は CPU で合成する |
| 層割りと費用 | `MovingLayers`（変形の木の値）が曲線の節の層と祖先の印を持ち、層割り `Layerization` は同じ値から曲線の道（`Paths`。層割りを求められたときに 1 度だけ下りる）を読み、曲線を持たない保つ層（スクロールの中身・`will-change`）の錨への道は `LayerPaths` に持つ（走査はどちらの道も描く範囲の外で飛ばさず、保つ層の中身は層の描き直す範囲でたどる `childCull`。BX-313K）。保つ値打ちは層ごとの型付きの入力 `LayerWorth`（`LayerCost` の画素の種類 9 と項目の数）に置き場の重み `LayerCost.Weights`（CPU・GPU。`LayerStore#costWeights`）を掛けて決める（`Layerization#promoted`）。`SceneLayer` の印は自分を描く `hasSelf`（大きさか外側の影）と節を出す `hasNode`（それか効果・変形・補間）に分け、走査と効果の判定は `hasNode` を読む（BX-313G） |
| CSSOM の問い | `BoxLayoutQuery` は面 `Frame`（シーンと木とシート）を問いごとに `EngineView#queryFrame` から受け取り、シーンも索引も持たない。論理のスレッドの上（呼び手のスレッドで回す論理が空いていれば呼び手も。`LogicLoop#read`）では、台帳にスクロール量以外の変更・全体の組み直しの要求・採用した規則の変化があれば、フレームと同じ経路 `buildPending` で組んでから今の面を渡す。MutationObserver・`scroll` イベント・時刻で進む補間・確定はフレームに残し、観測者への知らせは次のフレームが 1 度渡す（`notifyLayout`）。ホストは `builtAhead` を起床の条件に入れる。ほかのスレッドには確定したフレームの面を渡す。要素の位置は `SceneQuery#locate` が根から節の番号の範囲（`SceneChunk#nodeLo`・`SceneLayer#nodeLo`）で絞った道で引く（組んでいないチャンクは箱の木で絞る）。CSSOM のスクロールの口はホイールと同じスクロール量だけの更新（BX-352） |
| 起床と論理のキュー | `LogicLoop` は入れた仕事の数（`pendingWork`。フレームの頼み `postFrame` は数えない）・長さ・待ち時間・処理時間（`stats`）を持ち、値を読むだけの問い（`read`）は仕事を入れない。仕事を片付けるたびに（どちらの実行器でも）ホストが起床の条件 `Wake`（今フレームが要るか・いちばん早いタイマーの期限とその時計）と答え（フォーカス・IME のキャレット）を公開し、`onWake` の口で眠っている窓を起こす。`untilWakeMs` は描画の側・`pendingWork`・`Wake` だけを読む。窓（`WindowedView`）は要るときだけフレームを頼み、`WindowApp` は窓のうちいちばん早い起床まで眠る（上限 1 秒は知らせの漏れへの保険）。画像と書体の到着も知らせる（BX-338） |
| エンジンとビュー | `BulixEngine` の実体 `EngineRuntime` が作業スレッドの池（`LayoutTaskPool.Workers`）・総予算・動画の復号の口と開いているビューを持ち、閉じるときは子のビューを先に閉じる。ビュー `EngineSurface`（`View`）は `ViewSetup` で組み、論理の実行列 `LogicLoop` 1 本（呼び手方式か `workerThread`）を持つ。`Window` は文書ごとに 1 つ（`HtmlDocument` が持つ `DomWindow`。節のイベントは文書の後に Window へ伝わる）で、タイマー・rAF の口はビューが読み込んだ文書の Window にだけ差し込み（`DomWindow.Host`）、文書の終わりに `pagehide` を送る（BX-361A）。マイクロタスクの列は Window ごと（`Microtasks`。`queueMicrotask` と `MutationObserver` の通知）で、利用者のコールバックを呼ぶ口（リスナー・タイマー・rAF・観測者・`post`）が入れ子の深さを数え、外側が空になったところで checkpoint、ホストが直に入れた分はフレームの初めに動かす（BX-361B）。DOM は論理の側（`LogicLoop#mayTouchLogic`）、装置は描画の側だけ。`load` は論理の側の 1 つの仕事で `@font-face` の登録簿を捨てて文書と Window を替え、閉じた後は頼みのフレーム・入力・`post` の仕事を動かさない（BX-360） |
| 編集（`contenteditable`） | 位置は平文 `EditText` の添字 1 つ（`BoxNode` の純粋な関数で不変。`EditParagraph` ← `EditBlock` ← `EditText`）。文字・行を割る改行・物（U+FFFC）が見えるものと 1 対 1 で、移動・単語・選択・削除の範囲・`EditState` は全てここから引く。行・上下・Home/End・クリック・キャレットの矩形は、描いた行から作る `EditLines`・`LineSearch`。変更は「先に全部読み、後は書くだけ」の 3 つ: `EditDelete`・`EditInsert`・`EditSplit`（空白の保ち方は `EditSpaces`）。`Selection#toString`・コピー・切り取りは `core.dom.node.SelectedText`。起床の判定は `common.host.DrawnState`（BX-375・BX-381） |
| ビューの文脈と寿命 | `EngineSurface` が持つ `EngineContext`（ビューの差し込み口にエンジンの池 `HostServices#workers` を足す）を論理・並列処理・非同期取得・描画で共有する。並列の区間はビューのエンジンの池で動き、プロセスの既定の池は global の文脈だけ。書体の目録は不変、登録と解決はビュー単位（開いた書体の共有の表の鍵にファイルの版）。UI の購読は mount または文書の `AbortSignal` で終了し、導出状態は購読者がいる間だけ元を購読する |
| 文書のスクリプト | `View.Builder#scripts`（`host.ScriptHost`）を登録したビューだけ、`DocumentScripts` が文書を読む: `HtmlParser.DocumentParse` が `</script>` で止まり、最初のスクリプトの前までの木を据えてから以後の挿入を DOM の操作（変更の通知が出る）にする。1 本を 1 つのタスク（戻ると checkpoint）、`defer`/`async` の外部は解析の後、最後に `DOMContentLoaded` と `load`。実行系が `enqueueMicrotask` で受け取ったマイクロタスクはエンジンの列に入れない（`DomWindow.ScriptJobs`。JS の Promise のジョブと 1 本の列）。登録が無ければ全文を一度に解析する。言語の実装はエンジンに無く、GraalJS は `dev` の試験専用（公開物だけを読む単独のビルド `scripts/wpt-js`・`:core:wptJsSmoke`） |
| 資源の予算 | ビューはエンジンの予算（`BulixEngine.builder().resourceBudget`・`engine.budget()`。`common.host.EngineBudget` が `core.paint.budget.ResourcePool` を包む）に描画器ごとの `ResourceAccount` を開き、作り直した描画器も同じ予算で数える。置き場の上限は `ResourceAccount#headroom`（CPU の見積もりは `cpu.screen` に数えた画面を除いて比べる）、削られたら `starve`。GPU の会計は `GpuResources`。返すのは `RenderBackend#reclaim`（描くスレッド・フレームの外。`EngineSurface#frame`・`WindowedView#tick`・`render` の初め）。描画先・アトラス・画像・合成のタイルは返さない分類で、返す求めの理由にしない。GPU の描画器は作り直す CPU の部品へ字形の記憶を引き継ぐ（BX-313J） |
| 要素の定義 | `ElementRegistry#of` が標準とホストの定義を引き、`BoxNode.def` → `SceneLayer.def` と渡す。既定のスタイルは `ua.css`。配置・描画・当たり判定はタグ名を読まない |
| ポインターの入力 | ホストの `HostInput`・`PointerState` と窓の `WindowEvents` を `InputRouter` が受け、ビューに 1 つの `PointerTracker`（位置を識別子ごとに持ち、決めない修飾キーとボタンを、押下を受けてまだ離されていないもので埋める）が `PointerSample` にする。`CoreEvent` のマウス・ポインター・ホイールとドラッグは全てこの値を読む |
| 編集と選択 | 欄（`FieldEditor`。値の文字列の上）と編集の根（`HostEditor`）は 1 つの型 `TargetEditor` の 2 つの実装で、点滅・クリックの数え・取り消し（`TextEditController`）とドラッグの移動（`DragTextEdit`）は種類を分けない。編集はいつも今の選択に行い、呼び手は範囲を覚えない（ドラッグが持つのは運ぶ文字だけ）。書いてよいかは `TargetEditor.writable` 1 つ。操作 1 回が `EditHistory.Unit` 1 つで、ビューに 1 本（1,000 件）。書けない対象の操作はとばして残す。欄の選択は要素が 1 つ持つ `TextControlSelection`（`NodeRare`）で、ページの `setSelectionRange` ほか（`TextControls`）と同じものを読み書きする。値と選択は `input` を送る前に書き、受け手が直した値を上書きしない。選択だけの変化は、文書の印（`HtmlDocument#takeSelectionChange`）で描き直しを頼む |
| 持ち主と解放 | 中身は持ち主ごとの 1 つの物に集め、終わりに丸ごと手放す（欄ごとに消す口は無い。BX-382）。文書の間だけ要る物は `LiveDocument`（フレームは `CommittedFrame`）と `HostedDocument`（入力の部品）、文書が替わっても続く物は `ViewSettings`・`InputDevice`、描画の側は `DrawSide`、開いた物は `ViewResources`、3D の場面は `SceneParts`。文書からビューへの道は `DocumentOwner` だけ。閉じるのが要る物は `OwnedResources`（作った逆順に 1 度だけ）、利用者の取っ手から届く中身は `Leases` が貸す券 `Lease`（持ち主が終わると全ての券から外れる）。描き手の状態は要素が持つ（`HtmlElement#hostDrawer`） |
| 状態の値の束縛 | `View#state()` の値は `BoundValues` としてビューに結び、`EngineView.applyState`（変わった名前）と `fillBindings`（足した・動かした節。変更台帳から探す）が `ReactiveDomBinder` で写す。何を結び、最後に何を写したかは節の `NodeBinding` が持ち、ビューの側に節の表は無い。書く口は DOM の API と同じ 1 つで、知らせずに DOM を書く口は無い（BX-382）。 |
| 利用者のコードの例外 | リスナー・タイマー・観測者・スクリプト・拡張・状態・作業スレッドの例外を受け止める所は、ビューに 1 つの `UserErrors`（文書へは `DomWindow#errors`）へ 1 度ずつ報告する。受け手は `View.Builder#onError`、無ければログ。本番のコードに `printStackTrace` は無い |
| 当たり判定・ホイール | `SceneHitTest` が描画の逆順を走査し、ホイールではスクロール候補を列挙する。`ClipScope` は通常の子に親、絶対・固定配置に包含ブロックのクリップを渡す。Top Layer は継承しない。スクロールバーの順は `ScrollbarOrder.firstEscaper`、入力固有の条件は候補の選択時に判定 |

<a id="phases"></a>

## 3. 再編成ロードマップ（唯一の優先順位表）

### 3.0 完了済みフェーズ要約

| Phase | 内容・主な成果 | 退避先 |
| :--- | :--- | :--- |
| **BX-160・BX-161・BX-165** | 新ゲート先行設置、`Style` 型付き不変群化、不変 `LayoutFragment` 導入、旧 `LayoutBox` 経路削除（経路数 `1`） | `archive/07`・付録 7 |
| **BX-172・BX-173・BX-185・BX-220** | MOD 旧レンダラ削除、`DisplayScene`＋`DrawOps`＋`SceneWalker` 統一、`multicol` 断片化、`PropertyTrees` と `StyleMotion` | 付録 7・`archive/09` |
| **BX-163・BX-164** | `EngineView` 分離と `UiView` 解体、DOM 整理・`HtmlNode` 分割・1,000 行超クラス `0`・非局所変更時の再利用 | 付録 7・`archive/09` |
| **BX-293** | 層割り `Layerization`・64×64 疎/L1 タイル合成・ゼロ確保 `PixelBlend`/縮小 `Blur`/`GradientRamp`・効果内側層・`backdrop-filter`・GPU 保持層・`will-change`（showcase 実時間 `13.7 ms`・保持ヒープ差 `+2.9 MB`・WPT 回帰 4 本修正） | `archive/09` |
| **BX-277（1〜6,9a/9b）** | 汚れ印・版番号・可変 static 除去・スタイル共有・`LogicLoop` 論理/描画スレッド分離（`:core` と `:mod`） | `archive/09` |
| **BX-215・BX-261・BX-216・BX-259/BX-260/BX-258 完了分** | 純 Java SFNT 書体、動画 SPI と分離器＋OS デコーダ（DLL 削除・FFM 版）、`WindowSystem`、Win32 FFM（DPI/IME/`app-region`/`WindowControls`/WGL）、Vulkan FFM、`:core-lwjgl` 化、Wayland CPU/自前枠/EGL/Vulkan | `archive/09` |
| **BX-277 残・BX-314** | 補間継続、取得側での画像復号、GC と構造ゲートの適正化 | 記録 11 |
| **BX-315・BX-307〜BX-310・BX-320・BX-324〜BX-326・BX-330** | CSS 生成・無効化、論理座標、行・書体、段組、グリッド・表。2026-12-11 に当時の BX-319 ゲート通過 | 記録 11 |
| **BX-322・BX-313 ①** | 祖先クリップ、根の合成、影、カリング、差分、GPU での兄弟の合成、OOF を途中の重ねの文脈へ渡す処理 | 記録 11・§2.4 |
| **順 1〜22・24〜30** | 測定基盤、CSS・配置・描画の是正、増分処理、補間、文書スクロールを実装。順 23 の残りは [BX-323B](#bx-323b) | [記録 14](14_completed_stages_2026-12-21.md#part-2) |
| **BX-337〜BX-341・BX-351・BX-357** | ビューの分離、起床、MOD 固有機能の移動、改名、公開面の修正、重複整理 | [記録 12](12_implementation_notes_2026-12-17.md)・[記録 14](14_completed_stages_2026-12-21.md#part-5) |
| **BX-359〜BX-364・BX-365A〜BX-365I・BX-366** | 公開面の移行と自動試験。配布形態での検証と残る実機操作は [BX-367](#mod-progress) に引き継ぐ | [記録 13](13_public_api_implementation_2026-12-21.md)・[移行時の結果](14_completed_stages_2026-12-21.md#part-3) |

<a id="roadmap"></a>

### 3.1 残作業の優先順位

完了した行を元の順番号のまま [記録 14](14_completed_stages_2026-12-21.md#part-2) に移した。順 23 の未解決分を追いながら、進行中の順 31 以降を番号順に進める。「独立」の配布工程は並行可能。alpha は [§3.6](#ga) の前提がそろい次第、順 40 を待たずに出せる。BX-357 は追加の公開条件にしない。共通判定は [§4.1](#checks)。

| 順 | 段 | 成果と完了の判定 | 状態 |
| ---: | --- | --- | --- |
| 23 | [BX-323B](#bx-323b) | 視覚値と描画命令を型付きにし、画像の選択を一元化する | ほぼ完了。HTML の `transform-box` と異なる出所の画像の向きが残る |
| 31 | [BX-345](#bx-345) | 行と文字の整形の不整合（`::first-letter`・改行・空白・行の高さ・生成内容。WPT 1,105 件） | 進行中（①〜⑰ 済み 2026-12-19。WPT 段 1 +874・段 2 +1。残りは文字の中の float・空白・マーカー・行の高さ） |
| 32 | [BX-350](#bx-350) | 表と表の中の display（applies-to・無名の箱。WPT 367 件） | 未着手 |
| 33 | [BX-346](#bx-346) | ブロックの寸法・比率・直交する書字方向（WPT 886 件） | 未着手 |
| 34 | [BX-347](#bx-347) | flex と grid の揃えと最小の大きさ（WPT 581 件） | 未着手 |
| 35 | [BX-348](#bx-348) | CSS の構文・値・カスケードの不整合（WPT 323 件） | 未着手 |
| 36 | [BX-343](#bx-343) | 段 2 の断片化・包含・錨の不整合（WPT 452 件） | 未着手 |
| 37 | [BX-369](#bx-369) | 配置と箱の組み立てに残る件数・深さの比例を外す（入れ子の float の指数、割れない語の二乗、解き直しの広がり） | 未着手 |
| 38 | [BX-370](#bx-370) | 規則の追加・子孫結合子・id の問い・子の一括の削除を変わった量に比例させる。補間の巻き戻りを直す | 未着手 |
| 39 | [BX-371](#bx-371) | 論理が塞がってもスクロールを進め、描画のスレッドの復号と GPU の待ちを無くす | 未着手 |
| 40 | [BX-355](#bx-355) | Chrome 比 1.15 倍を超える残りの場面を内訳から削る（§4.6 の GA の条件） | 未着手 |
| 41 | [BX-251・BX-262・BX-258・BX-263・BX-264](#ga) | 公開工程の残り（alpha → [BX-358](18_public_api_design_2026-12-24.md#bx-358)・beta、Wayland・WPT・安全検証・GA）。前倒しした段は繰り返さない | 一部完了 |
| 独立 | [BX-367](#mod-progress) | 公開契約・JPMS・外部利用例・MOD 実機・共通回帰を同じ候補で確認する | BX-367A〜BX-367F・BX-368A・BX-368 の候補の確定 済み。候補 `2.0.0-rc.9` で自動の検査・MOD 単独・GameTest・BX-367G の自動の共通回帰と OS をまたぐ再現が合格。BX-368 の起動の確認・BX-368 の実機の操作 も済み。**BX-367G は合格（2026-12-22）**。公開 API を変えたので `2.0.0-rc.10` で取り直し、自動の検査と機械での操作は合格（2026-12-23。[結果](#rc10-results)）。人の手だけの項目は以前の版の合格を引き継ぐ（利用者の判断。2026-12-23）。**済み** |
| 独立 | [BX-342](#bx-342) | 履歴と成果物の保全、文書・CI の分離、切り出し、独立検証 | **済み（2026-12-22）**。A〜D の記録は [BX-342](#bx-342) |
| 独立 | [BX-373](18_public_api_design_2026-12-24.md#bx-373) | 公開の時刻・ポインタの入力・例外の報告の形を決める | 実装は済み（2026-12-22）。公開 API の差分は外からの点検を 2 回受け、挙がった直しは BX-374 で行った。rc.10 で BX-367 を取り直した（[結果](#rc10-results)）。alpha の前提 |
| 独立 | [BX-374](18_public_api_design_2026-12-24.md#bx-374) | 公開 API の動作の契約（終了・移動・失敗の後）と、後から変えられない形・足りない口を直す | 実装は済み（2026-12-23。組 A〜F）。rc.10 で BX-367 を取り直した（[結果](#rc10-results)）。alpha の前提 |
| 独立 | [BX-375](18_public_api_design_2026-12-24.md#bx-375) | 複数行の `contenteditable` の移動・コピー・切り取りと、追加の出力だけで描くビューの起床を直す（MOD と Lunex の要望の検証で見つかった） | 実装は済み（2026-12-23）。alpha の前提。`2.0.0-rc.11` の発行と BX-367 の自動の項目の取り直しは、BX-213（3D）の段が `dev` に入ってから行う |
| 独立 | [外からの点検 2](#review-1224b) | 点検で報告された 5 件（太字の中の Enter の例外・ドラッグ移動の Undo・遠い面が遠いカメラの当たり判定・画像の後ろのキャレット・テクスチャの解放順） | **5 件とも済み（2026-12-24）**。手元で再現し、構造の側で直した（1・2・4 は BX-381、3 はレイをカメラから直に求める、5 は BX-382 の組 1）。どれも rc.11 に入れる |
| 独立 | [外からの点検 3](#review-1224c) | 発行の前の追加の点検で報告された 2 件（引いている間の入力で無関係な文字が消える・編集禁止にした要素が別の欄からの Undo で変わる） | **2 件とも済み（2026-12-24）**。選択の写しをドラッグから無くし、編集できるかの規則を 1 つにした。Chrome との比較を 418 の場面に広げた |
| 独立 | [BX-381](#bx-381) | 編集の位置を 1 つの型から求め、段落の分割と結合・履歴の単位もそこにそろえる | **済み（2026-12-24）**。局所の直しでなく構造から直すと利用者が決め（同日）、rc.11 の前に移した |
| 独立 | [BX-382](#bx-382) | 閉じられる物の持ち主と解放の規則を共通にし、残らないことを列挙して見張る | 組 1（ビュー・文書・3D の取っ手）は済み（2026-12-24）。組 2（文書の中で外した要素）は状態の値の束縛まで済み、スクロール量・観測者・対話の状態の表が残る。組 3（装置・窓と持ち主の表）は未着手。rc.11 の前（同上） |
| 独立 | [BX-376](18_public_api_design_2026-12-24.md#bx-376) | クリップボードのイベント・`scrollIntoView` の指定・見えないビュー・温めの口を足す | 未着手。alpha の後（足しても互換は壊れない） |
| 独立 | [BX-372](#bx-372) | CI で Vulkan と Windows を回し、番人と整形文脈の終わりの処理を整理する | 完了（2026-12-23。実際の CI の 3 ジョブが成功し、中断の数を固定） |

<a id="mod-progress"></a>

#### 公開 API と MOD 分離の進捗

**開始時点**　`ead50693` で BX-366D・BX-365H・BX-365G・BX-365I までの移行と `HostedViews` 廃止を確認した。[移行時の記録](14_completed_stages_2026-12-21.md#part-3) と事前レビュー（旧ビルドでの終了・通知・動画・音声・窓の問題）は候補の合否に数えない。具体的な契約と試験は [公開 API 設計](18_public_api_design_2026-12-24.md#bx-367)、実測は [§4.1](#candidate-results) に置く。

| 段 | 成果と判定 | 状態 |
| --- | --- | --- |
| [BX-367A 終了と解放](18_public_api_design_2026-12-24.md#bx-367-1) | 親子の終了、文書通知、音声・出力の解放、窓の初期化失敗を両実行方式で検証する | 完了（2026-12-21。追加 9 件は修正前に失敗） |
| [BX-367B 動画](18_public_api_design_2026-12-24.md#bx-367-2) | 同じ URL の要素が独立して動き、文書交換で旧再生が終了する | 完了（2026-12-21。追加 7 件のうち 5 件は修正前に失敗） |
| [BX-367C 公開契約](18_public_api_design_2026-12-24.md#bx-367-3) | 実装者、record の宣言順、値の制約、優先度、安定度を署名と照合する | 完了（2026-12-21。修正前に 4 件が失敗。`HostTextRun`・`HostDrawSlot` は組み立てと読み取りだけの値クラスにした） |
| [BX-367D JPMS](18_public_api_design_2026-12-24.md#bx-367-4) | 5 成果物を明示モジュール化し、内部用 2 型・サービス登録・GL 試験の移設を検査する | 完了（2026-12-21。記述子への変異 3 つで 5 件が失敗。GL 試験 259 件は移設の前後で一致） |
| [BX-367E MOD 単独](18_public_api_design_2026-12-24.md#bx-367-5) | エンジンのソースと出力を参照せず、jarJar で組んだ MOD を NeoForge で起動・描画する | 完了（2026-12-21。配布 JAR の専用サーバーが LWJGL の解決で起動しない欠陥を見つけて直した。修正前に 2 件が失敗） |
| [BX-367F 候補固定](18_public_api_design_2026-12-24.md#bx-367-6) | 5 成果物を固有版で固定し、Java 21・25 の両経路、BX-365G・BX-365I・BX-361C と外部資源を検証する | 完了（2026-12-21。`2.0.0-rc.1`・`49a030a8`。外部利用例 6 通り・実窓 4 通り・BX-361C 7 本が合格。外部利用例で欠陥 4 件を見つけ、エンジンの 3 件は修正前に落ちる試験を先に書いた。実窓は候補で 1 回だけ原因不明の失敗、23 回で再現せず） |
| [BX-368 MOD 実機](18_public_api_design_2026-12-24.md#bx-367-7) | 版を固定し、単独ビルドと開発・配布の両経路を確認する | 済み（rc.9・MOD `594609f8`。507 件・GameTest 6＋6・配布 JAR の操作。[結果](#pre-split)） |
| [BX-367G 分割判定](18_public_api_design_2026-12-24.md#bx-367-8) | Linux Full、WPT、性能・メモリを含む共通判定と全記録を照合する | **合格**（rc.9。共通回帰・OS をまたぐ再現・BX-368 の実機の操作・`cd03979e` の CI） |

<a id="pre-split"></a>

#### 分割判定までの手順

| 順 | 対象と手順 | 完了条件 |
| --- | --- | --- |
| BX-368　起動環境 | `mod/docs/TEST_SPEC_MANUAL_7H7.html` の候補指定手順で実行する。単独ビルドは `EFL_BULIX_CANDIDATE=2.0.0-rc.8 bash scripts/mod-standalone.sh`。IDE と配布起動には同じ `-Pbulix.repo=<候補の repo の絶対パス> -Pbulix_version=2.0.0-rc.8` を渡す。候補変更時は両方更新 | 3 座標の JAR・POM・GMM を照合。起動時の解決元、内包版・範囲、MOD のコミットと配布 JAR のハッシュを記録。既存のローカル Maven に同名の版があっても混ざらない |
| BX-368A　連携の検査 | 下記の動画・終了・jarJar の試験を追加。失敗を再現してから修正する | 結果と残る制約を記録し、旧 URL 依存、終了時の待ち合わせ、非対応の版の組み合わせに対策がある |
| BX-368　候補確定 | [再判定規則](#candidate-results) に従い、エンジンと MOD の組を確定する。エンジン変更時は新しい固有版で BX-367 を再判定。MOD だけの変更ならエンジン 5 成果物と依存の同一性を確認 | 候補の元コミット、公開先、25 ファイルの一覧、MOD の版・コミット・ハッシュを対応付ける。以前の版の合格を混ぜない |
| BX-368　実機 | MOD 全件、開発用サンプル、配布物検査、開発と配布の GameTest、[BX-365C〜BX-365F・BX-366 の操作](18_public_api_design_2026-12-24.md#bx-367-7) を確認する。rc.2 だけの記録も最終候補で確認 | IME、Shift＋クリック、ホイール、ツールチップ、ドロップ、音・動画・YouTube、BX-365E、Canvas、同じ URL の 2 画面、BX-366D を含め、経路別に期待値と実測を記録 |
| BX-367G　共通回帰 | 元コミットで [§4.1](#checks) と `scripts/ci-linux.ps1 -Full`。Linux の既定手順はエンジンを再発行するため、候補を別途供給し MOD 側の解決結果まで照合する | CPU・GL・Vulkan、増分と全面、WPT 合格一覧の後退 0、`costGate`・`memoryAndLatencyGate`。必須項目の未実行・版違い・説明のない欠落が 0 になってから分割を判定 |

**BX-368A の結果（2026-12-22・済み）**　詳細は [PUBLIC_API_DESIGN の BX-368](18_public_api_design_2026-12-24.md#bx-367-7)。修正前に落ちる試験を先に書いた（回帰カタログに 4 行）。

- **動画**　3 本の見本（自作の試験信号）を MOD の資源へ移し、頁は `enderframelib:media/…` を指す。MOD の動画の口は資源の名前を外部の許可なしに開き、頁の `file:` は開かない。外部 HTTP の許可・拒否は版を固定した URL の 1 枚で見る。配布 JAR の頁は資源か固定した URL だけを指す。確認用パックの参照は BX-342B でパックを MOD へ移してから試験する。
- **終了**　`ClientViews.shutdown()` は閉じる相手を錠の中で決めて錠の外で閉じる（論理の仕事との待ち合いと、作成との競合を再現して直した）。割り込まれたら次の呼び出しが続きを閉じる。ワールドを離れるとワールドのセッションと値を捨て（クライアントの API のセッションは残す）、ゲームの終了では描画スレッドで全てとエンジンを閉じる。
- **同梱版**　NeoForge の jarJar は成果物ごとに範囲の重なりに入る版を選び、新しい core だけを持つ MOD と組むと版が混ざる。プレリリースは範囲を `[版]` に固め、正式の版はエンジンの記述子の版（新設）を MOD を作る最初に照合して止める。第三者の MOD は公開の POM の依存だけで `Document` を使える。
- **残る制約**　正式の版で一部だけ新しい版を内包した MOD とは起動時に止まる（自動では揃わない）。rc.3 までの JAR は版を持たず照合しない。ログアウト・終了・入り直しの実機の確認は BX-368 の実機の操作。

**BX-368 の候補の確定の結果（2026-12-22・済み）**　詳細は [PUBLIC_API_DESIGN の BX-368](18_public_api_design_2026-12-24.md#bx-367-7) と[候補の記録](#candidate-results)。

- **検査**　発行の前に `CandidateInspector` が 5 成果物の記述子の名前と版を候補の版と照合するようにした（`CandidateInspectorTest` の 3 件は修正前に落ち、rc.3 に当てると 5 成果物とも「記述子に版が無い」）。
- **発行**　`822e5123` から `2.0.0-rc.4` を 1 度だけ発行し、検査の問題 0・外部利用例 6 通り・実窓 4 通り・BX-361C 7 / 7。MOD は rc.4 で 475 件と開発・配布の GameTest 6＋6、両方の起動で記述子の版 `2.0.0-rc.4` を 3 成果物から読んだ（rc.3 は「版なし」で通していた）。
- **元コミット**　BX-367G の初回で `:core:test` の 1 件（`TimingTagPolicyTest`。文字列の中の `ms</code>` を時間の比較と読んだ偽の検出）が落ちたので、試験だけを直した `e0ec6286` を回帰の元コミットにした。`e0ec6286` から同じ版で組み直した 25 ファイルは rc.4 の manifest とバイト一致する。

**BX-367G の再現性（2026-12-22・済み）**　rc.4 の BX-367G で残った「Windows と Linux で MOD JAR の SHA-256 が違う」を調べ、エンジンにも同じ欠陥を見つけた。詳細は [PUBLIC_API_DESIGN の BX-367G](18_public_api_design_2026-12-24.md#bx-367-8)。

- **原因**　公開物が作業木の改行（Windows の autocrlf で CRLF。`ci-linux.ps1` の写しも `git archive` が CRLF に変えていた）・OS の改行（javadoc の頁・POM・jarJar の一覧）・OS の言語（javadoc の見出し）を写していた。Windows の JDK 21 は javadoc の `legal/` に JDK の中を指す 1 行だけを写し、作業木に残った空の `com/` も sources に入った。rc.4 の 15 本の JAR 全てが該当し、GitHub の Linux CI で組むと別のバイト列になる。
- **修正**　`gradle/reproducible-publication.gradle` がテキストの改行を LF に、javadoc の言語を `ja` に、指すだけの告知を本文に、POM を LF にし、空のディレクトリを入れない。MOD のビルドも同じ改行の決まりを持つ。`ci-linux.ps1` は CI と同じ LF の写しを作る。修正前に落ちる試験を先に書いた（`CandidateInspectorTest` 3 件・`ModJarPackagingTest` 1 件。回帰カタログに 1 行）。
- **確認**　同じ JDK（Temurin 21.0.12.1・25.0.5）なら、Windows の CRLF の作業木と WSL の LF の写しから組んだ 25 ファイルと MOD JAR がバイト一致する。JDK が違うと記述子の `java.base` の版だけが違うので、記録（manifest）にその版を書く。成果物が変わったので rc.5 を発行し、BX-367 を取り直した。

**BX-368 の実機の操作の途中経過（2026-12-22・rc.5）**　人の手の操作のログと再現から 6 件を直した（修正前に落ちる試験を先に書き、回帰カタログに 6 行）。エンジンの 3 件は rc.5 に入っていないので候補を出し直した（今は `2.0.0-rc.8`）。

- **エンジン**　E-3: 描いた後に届いた状態の値で解いた `{{key}}` が台帳を通らず、字句のまま描かれた。V-1〜V-4: ホストの資源の名前（`enderframelib:media/…`）の動画を復号の口へ渡さず、同梱の動画が全て黒かった（エンジンが定めない形の名前はそのまま口へ渡す。`VideoDecoder` の契約に書いた）。V-7: 音を箱を描く拍にだけ送り、画面の外へスクロールした動画の音が止まった（頁を開いている間は見えているかに依らず送る。Chrome と同じ。仕様書の期待も改めた）。
- **MOD**　2 枚目の画面を開いた拍の描画先の追い出しの `ConcurrentModificationException`、閉じた画面の論理の仕事がセッションを作り直す例外、`ef patch` が既にあるセッションを既定の大きさへ変えて配置がずれる欠陥。
- **E-2（決めた。仕様書を直した）**　`ef patch` の書き換えはサーバーの記憶だけにあり保存しない。1 人用の「保存してタイトルへ戻る」はサーバーごと止めるので、入り直すと初めに戻るのが正しい（期待の誤り）。仕様書の E-2 を、（a）1 人用で戻ることと patch で配置がずれないこと、（b）開発の `runServer`（`mod/run`）に配布のクライアントから繋ぎ、切断して入り直しても書き換えが再同期されること、の 2 つに分けた。データパックの画面はクライアントの文書が空のときだけ同期を頼むので、チャンクから離れて戻るだけでは再同期を確かめられない。
- **V-6 の YouTube（実装した。映像と音を別々に取る）**　YouTube は音と映像を 1 本にした形式（18・22）を JS の実行環境なしでは出さなくなった。映像だけ（H.264・720p まで）と音だけ（AAC）の 2 本を `yt-dlp` で解き、公式の OS の復号器で別々に開いて MOD の `PairedVideoStream`（公開の `VideoStream` の実装）で組む。
    - **取り方**　`YtDlpResolver` は 2 行（映像・音）か 1 行（1 本の形式）を組 `Streams` で返す。同じ画質で並ぶ HLS（m3u8。分離器が読めない）を避けるため、形式の指定に `protocol=https` を足した。YouTube は先頭の約 1 MiB より後を 403 で断る URL を時々返す（12 本中 2 本。映像は数秒・音は 1 分ほどで止まり、1 時間覚えるので開き直しても直らない）ので、先頭より後の 1 バイトを読めるか確かめ、読めなければ 4 回まで解き直す。
    - **同期**　位置・長さ・終わりは音を基準にする。映像が音から 0.3 秒より遅れたら映像だけを音の先（前に着いたときの遅れの分。1 秒まで）へ移し、着いて音が 2 秒進むまで移し直さない。先へ出た映像は、取り直さずに音が追いつくまで待たせる（計画の「音の位置へ移す」から変えた。先へ出た絵を戻して取り直す必要が無い）。音を開けなければ映像だけで流してログに書き、映像を開けなければ音を取りに行かず失敗にする。
    - **エンジンの修正 2 件（計画の「変えない」を改めた。公開の面は変わらない）**　実際の YouTube で計ると映像の位置の移動に約 5 秒掛かり、ずれを直せなかった。断片の MP4 の移動が毎回先頭から全ての断片の見出しを読んでいたので、入れ物の索引（sidx。`Mp4SegmentIndex`）で目当ての区画だけを読む（取得 1 回・分離器で約 0.1 秒。索引が無い・壊れていれば今までどおり辿る）。もう 1 件は、1 度繰り返した動画の位置を移してから終わりまで流すと `currentTime` が頭へ折り返す欠陥。
    - **確認（2026-12-22、Windows 11、作業ツリー）**　一時の計測で `aqz-KE-bpKQ`（720p60）を OS の復号器で流した: 通常の再生のずれは 3 ms、5 分の所への移動は 0.5 秒以内に絵と音が出てずれ 0.24 秒、一時停止・画面の外から戻る・2 倍速・繰り返しの継ぎ目・終わりも期待どおり。403 の URL の解き直しも実物で起きて続きが読めた。ゲームの中の V-6 は rc.8 で確かめる。
    - **制約**　画質は 720p まで（読む位置の上限 512 MB の中に収める。長い動画は上限で止まる）。YouTube の側の変化で再び取れなくなる余地は残る（V-6 の記録に日付を書く）。
- **監査で見つけたエンジンの 4 件（直した。rc.7 に入っている）**　[§1.9](#scaling-audit) の 1 行目。修正前に落ちる試験を先に書いた（`WrappedLineCostTest`・`HttpImageRetentionTest`・`SiblingMoveTest`・`GlFenceTimeoutTest`・`VkFenceFailureTest` の 14 件。回帰カタログに 4 行）。公開の面は変わらない。`77a458ed` に足した作業ツリーで、エンジンの 4 モジュールの全件 5,346 件・`costGate`・`memoryAndLatencyGate` が合格、WPT の段の全件は増減 0。
- **rc.6 の不合格（直した。rc.7）**　上の 4 件の「入れられない節を、子を外す前に断る」検証が、これから外す今の子まで数え、`<html>` のある文書で `document.replaceChildren(<html>)` が断られた。MOD の木の往復の試験 3 件が rc.6 で落ちて見つかった（コミットの前に MOD の試験を回していなかった）。DOM の標準は今の子を除いて検証する。外す子を除き、渡した節の要素を合わせて数える（`SiblingMoveTest` に 2 件。修正前に落ちる）。
- **2026-12-22 07:00 の操作（判定に数えない）**　IntelliJ の開発起動が版の指定の無い構成で動き、エンジンはローカル Maven の `2.0.0`（05:50 の公開。rc.7 の修正のうち監査の 4 件を含まない）だった。見つかった 3 点:
    - **V-4（直した。MOD だけ）**　スピーカーを結ぶと、どこからも音が鳴らなかった。別の MOD が差し込む文脈が無いと、結んだスピーカーを全て捨てていた（`McVideoTest#linkedSpeakersPlayWithoutAnExternalContext`。修正前に落ちる）。下の 2 件はエンジンを変えるので、候補を出し直す。
    - **E-3 の進みの帯（仕様どおり）**　`state_test` の progress は見本の値で、かまどの精錬とは繋がっていない。仕様書に書いた。
    - **V-5 の Google Drive（直した。エンジン）**　Drive は 1 MiB の取得ごとに 0.55〜0.9 秒掛かり、続きの塊を映像の包みが尽きかけてから復号のスレッドで取っていたので、境目ごとに止まった。取得に 1 度失敗すると動画が終わった。`ReadAheadSource` が続きの 2 塊を裏で先に取り、1 度でも読めた入力の途中の失敗は 0.25 秒・1 秒の間を置いて取り直す（最初の失敗は取り直さない）。見本の 50 秒分を実時間で読む計測で、止まりは 7 回（0.12〜0.31 秒）から 0 回（包みが届くまで。ゲームの中では未確認）。覚える量は 1 本に最大 4 MiB 増える。
    - **V-4 の続き（直した。エンジンと MOD）**　音はビューを描く拍にだけ送るので、画面に背を向けると止まった。描かずに音だけを進める公開の口 `View#stepMedia` を足し、MOD の `UnseenScreenAudio` がフレームの終わりに、描かれなかった画面のうち音の届く距離（10 ブロック）に聞き手がいるものだけ進める。頁の描画・色の変換・テクスチャの転送はしない（映像の復号は続く）。動画は 1 度描いたときに開くので、まだ見ていない画面の音は始まらない。
- **2026-12-22 08:34 の操作（rc.8・開発起動）**　ログで `bulix-core 2.0.0-rc.8` を確認。利用者が V-3（配布の項目を開発起動で）・V-4（結んだスピーカーと、見ていない画面の音）・V-5 の Google Drive を合格と報告した。`media_test` を開いていたのは 13 秒で、Drive の 1 分の確認は未実施。配布 JAR の起動（`runPackagedClient`）は rc.8 で未実行なので、配布の項目は残る。
- **2026-12-22 08:41〜09:00 の操作（rc.8・配布 JAR）**　利用者は「配布も OK。後退がなければ全項目を確認した」と判断した。ログでは利用者の rc.8 の配布起動は無いので、代わりに機械（PostMessage の入力・PrintWindow の撮影・音量 0・ワールドの複製）で確かめた。以前の版で人が見た合格を rc.8 に引き継ぐのは、この利用者の判断による。
    - **期待どおり**　D-1・D-3・E-1・E-2（a）・E-3・E-4・G-1・V-1〜V-3 と V-8 の映像・V-5・L-1・L-3・L-4、C-5。Drive は 65 秒の間の 4 回の撮影で絵が進んでいた（止まりの有無は撮影では分からない）。ログの ERROR・例外・`Video open failed` は 0 件。
    - **見つけて直した欠陥（MOD だけ。`594609f8`）**　D-1 の品名が、頁を開き直すと出なくなった。届いたサーバーの木に無い属性を外すときに MOD の付けた `title` も外れていた。rc.7 以前からの欠陥で、エンジンは変えていない。新しい JAR で開き直しても出るのを確かめた。
    - **rc.8 の配布 JAR では回していない**　音を耳で聞く確認（V-1〜V-3・V-7）、IME の変換（C-2）、ホイール（C-4）、YouTube（V-6。`allowYtDlp` は利用者の同意が要る）、L-2 の動画が頭から流れ直す瞬間、E-2（b）。C-1・C-3・D-2・G-2 は開発起動の項目で、rc.8 では未実行。いずれも利用者の判断で以前の版の合格を引き継ぐ。
- **2026-12-22 09:58〜10:00 の操作（rc.9・配布 JAR）**　rc.8 との差は値の文法の照合だけなので、機械で主な画面だけを確かめた（世界の複製・音量 0）。ログの版は 3 成果物とも `2.0.0-rc.9`。世界の面、showcase、品物の一覧と品名（開き直した後も出る）、`state_test` のクリックと入力（サーバーへ届く）、データパックの頁、画像、動画の進みが期待どおり。ログの ERROR・例外は 0 件。残りの項目は rc.8 以前の結果を引き継ぐ。
- **見つけた別件（動画の再試行）**　世界に入ったまま外部メディアの設定を入れ直しても、切っている間に開けなかった動画は頁を開き直しても黒いまま（サーバーの頁は文書が残り、失敗した動画を開き直さない）。世界に入り直せば流れる。
- **見つけた別件（PageDown）**　フォーカスの無いスクロール領域は、地を押した後も PageDown で動かない（Chrome は押した所の箱を動かす）。手順書の C-5 の注記の誤りは直した。
- **見つけた別件（small-caps）**　`smcp` を持たない書体で `font-variant: small-caps` を合成せず、普通の文字のまま描く（Linux の WPT で見つけた）。
- **見つけた別件**　高さを指定した `<button>` の文字が縦の中央に来ない（Chrome は中央。ブロックの `align-content` が無い）。BX-367 の合否とは別に扱う。

**持ち越した確認**　BX-361G の OS からの実ドロップ（Win32 OLE・Wayland）と Wayland・macOS の実窓はこの機械（Windows）で回せず、BX-367G の Linux と環境別に追う。[ゲーム内の操作一覧](18_public_api_design_2026-12-24.md#bx-367-7)のうち人の手でしか回せないもの（IME の実変換・音・Shift＋クリック・ホイールほか）は BX-368、BX-361H の言語条件を合わせた Linux の合格一覧は BX-367G で確認する。

<a id="exceptions"></a>

### 3.2 凍結した例外

BX-277 と BX-314 の移行は完了した。下表は `static-state-classification.txt` にあるプロセス共有の一時的な記憶。追加せず、最後の読み手を移した段で削除する。

| 例外 | 中身 | 消す段 |
| :--- | :--- | :---: |
| `CssSyntax#VALUE_CACHE` | 値の文字列から字句の木を引く（256 件・512 字まで）。単純撤去では `costGate` の 7 行が 5〜24% 退行。型付き値、style 属性、単位と色の解決、補間、変形、変数置換、メディア条件の各読み手を字句の木に移してから外す | BX-323B・BX-329 |

<a id="fixes"></a>

### 3.3 BX-315　CSS の生成・照合・無効化

BX-312・BX-316〜BX-318・BX-327・BX-328 は完了。CSS の追加は `PropertySpecs` を起点にする。BX-313A の整数、BX-323A/BX-323B の視覚値、BX-329 の補間は、文法・生成先の格納型・算出値・シリアライズ・下流の読み手を一組で検査する。生成物への手修正を禁止する。

<a id="bx-334"></a>

#### BX-334　兄弟を対象にする `:has()` の探索

**完了**　兄弟の探索範囲と無効化をそろえ、単純な `~` の再探索を `SiblingHasScan` で削減した。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-334)

<a id="bx-348"></a>

#### BX-348　CSS の構文・値・カスケードの不整合

[§1.7](#wpt-audit) の段 1 で、実装済みの名前だけで書かれた構文・値の系統（323 件）を直す。進め方と完了の判定は [BX-343〜BX-347・BX-350 の共通](#bx-319-wpt) に従う。

- **系統**　CSS2/syntax 66（`@charset` 34・文字コード 8）、CSS2/css1 56、css-variables 55（宣言・参照・`@supports` の中の参照）、css-color 60（古いシステム色の別名 deprecated-sameas 23）、css-values 29、css-conditional 20、css-cascade 9、CSS2 の lang・属性の既定値のセレクタ。
- **文法の変更**　`PropertySpecs` と文法の表を起点にし、生成物を手で直さない。文法を変えたら `WptParsingRatchetTest` に加えて `:core:wptTiers` も回す（文法の厳しさの変更は reftest を落とすことがある）。

**完了条件**　BX-343〜BX-347・BX-350 の共通に加え、構文・算出値の合格（§4.3）が後退しない。

<a id="bx-370"></a>

#### BX-370　規則の追加・照合・一括の削除を変わった量に比例させる

**対象**　値は [§1.9](#scaling-audit)。

- **規則の追加**　`EngineView.buildPending` がシートの変化で `invalidateAll` を呼び、`V3Frame.frame` はシートの参照が違えば全体を組む。`StyleAnimator` は補間の元を参照の一致で見るので、解き直した同じ値を別の変化と読んで初めから始める。
- **子孫結合子**　`SelectorMatcher.matchesChain` が段ごとに祖先を全て試し直す。**id の問い**　`querySelector` は id だけのセレクタでも文書順に走査する。
- **一括の削除**　`setInnerHTML`・`NodeText`・`replaceChildren` が先頭から 1 つずつ外し、そのたびに `ChildList` が残りの位置を付け直す。

**手順**

1. 補間の巻き戻りを先に直す（見た目の誤り）。元の参照でなく補間の宣言と終わりの値で同じ変化かを見る。CSS Transitions §3・CSS Animations §4 の例を試験にする。
2. 足した・消した規則の対象のセレクタから、既にある無効化セットで解き直す要素を絞り、台帳へ `RESTYLE` を入れる。絞れない規則（`:has()`・`@layer` の順の変化など）だけ全体へ退く。
3. 子孫結合子は「この祖先より上では合わない」と分かった段から上の結合子へ戻る（Chrome の `SelectorChecker` の失敗の種類と同じ考え）。1 回の照合の中だけで使い、記憶を足さない。
4. id だけ・id で始まる問いは文書の索引から引く。木につながっていない範囲は今の走査のまま。
5. 子の全ての削除は 1 度に外して通知を 1 組にする（DOM §4.2.3 replace all。`MutationRecord` は 1 件）。

**検証**　件数を 4 倍にした `ItemCountScalingTest`・照合の訪問数・`FrameOracle`（増分と全再計算の一致）・WPT の `css/selectors`・`css-transitions`・`dom/nodes`。

**完了条件**　1 規則の追加で解き直す要素が当たる要素の数に、削除と照合が件数・深さに比例する。補間が巻き戻らない。

### 3.4 BX-319　配置の正しさとレイアウト費用

<a id="bx-332"></a>

#### BX-332　行内の子断片から未解決の配置情報を渡す

**完了**　原子的インライン内の未解決の子も、配置確定後に `Pending.lift` で包含ブロックへ一度だけ渡す。描画順と効果は BX-313C で対応した。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-332)

<a id="bx-333"></a>

#### BX-333　Grid の占有表現・dense 配置・auto-fit

**完了**　`GridOccupancy` で dense の探索を改善し、全列が空の auto-fit でも線番号を維持して空の列と間隔を折り畳む。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-333)

<a id="bx-335"></a>

#### BX-335　前回の子断片を探す処理

**完了**　`PriorChildren` で親の整形中に前回の子を照合し、並べ替え時の先頭からの再探索を解消した。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-335)

<a id="bx-336"></a>

#### BX-336　全体の文字サイズ変更と短寿命の確保

**完了**　必要な字形を使って成形を省き、語の幅を範囲で取得する。Arial の交互測定で 171 → 27.9 ms。GL の走査は BX-355 で扱う。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-336)

<a id="bx-349"></a>

#### BX-349　局所操作で解き直す要素と組み直す箱

**完了**　再計算する要素数が全測定場面で Chrome と一致。hover の要素単価、幅変更時の行の前処理、スクロールの固定費は BX-355 に引き継ぐ。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-349)

<a id="bx-319-wpt"></a>

#### BX-343〜BX-347・BX-350 の共通（WPT の不整合）

[§1.7](#wpt-audit) の系統を段ごとに直す。件数は直れば合格しうる上限で、目標の値にしない。

- **再現が先**　系統ごとに代表の 1 例を、独立に決めた期待値（位置・大きさ・色）の単体テストにする。`-Pwpt.diag` の画像で試験と参照の差を確かめ、書体（Ahem・システムの書体）や画像の読み込みの差と分ける。
- **直し方**　最初に情報が失われた境界で直す（§5 の 2）。規則が 1 つ（Unicode の分類、仕様の式）なら表や式の決定元を 1 か所にする。
- **判定**　直した後に `:core:wptTiers` の全件を回し、新規合格と後退を別々に記録する（相殺しない。偶然の合格が外れたら §4.1 のとおり試験と参照の画像を残す）。`WptSmokeTest`・ゴールデン・`FrameOracle` を緑に保ち、`regression-catalog.txt` に 1 行足す。

**完了条件（各段）**　段に挙げた系統ごとに、原因と直した境界、WPT の増減を記録する。残った系統は原因を書いて次の段か機能計画へ回す。後退 0。

<a id="bx-344"></a>

#### BX-344　流れの外の箱の静的位置と縦書きの絶対配置

- **完了分**　静的位置、縦書きの UA 余白と寸法を修正した。WPT 段 1 +302・段 2 +6・後退 0。[実装記録](14_completed_stages_2026-12-21.md#bx-344)
- **残り（原因つきで回す）**　縦書きの abs-pos は 76 件が残る: `-icb-` 24 件は `<object>` で HTML の文書を埋め込む（未実装の要素。機能計画）、ルートが vertical-rl の約 25 件は初期の包含ブロックが横書きのまま（ルートの書字方向をビューポートへ伝え、スクロールの原点を右にする。[BX-346](#bx-346) の書字方向の伝播）、`orthogonal-root-resize-icb` 7 件はリサイズの後の直交するルート。css-align/abspos（`justify-self`・`align-self` を inset のある箱に効かせる）と flex・grid の静的位置の揃え（`flex-abspos-staticpos-align-self` ほか）は [BX-347](#bx-347)。`OutOfFlow.layout` の rtl は包含ブロックでなく箱の `direction` で判断する近似が残る。

<a id="bx-345"></a>

#### BX-345　行と文字の整形の不整合

- **系統（1,105 件）**　`::first-letter` の句読点 303（Unicode の Ps・Pe・Pi・Pf・Po を最初の文字の前後に含める）、改行の規則（css-text/i18n の line-break の開き・閉じ括弧類 117、line-breaking 23、word-break、hyphens）、空白の処理（css-text/white-space 96・CSS2/text 21）、text-align・text-transform・shaping、行の高さ（CSS2/linebox 46）、生成内容・カウンタ・マーカー（CSS2/generated-content・lists・css-lists・css-pseudo）。css-overflow/line-clamp の 24 件は `-webkit-line-clamp` を使う。`-webkit-` の互換は段に入れない方針（tiers.txt）なので、分母から外すかは BX-263 ② で決め、この段では直さない。
- 行分割が変わると画素のゴールデンが変わる。書き直しは人が確かめる。

**完了分**　①〜⑰で WPT 段 1 は 11,288 → 12,162（+874）、段 2 は +1、後退 0。[段ごとの増減](14_completed_stages_2026-12-21.md#part-4)・[原因と検証](12_implementation_notes_2026-12-17.md#bx-345)

偶然の合格の入れ替わりは 3 本（①`first-letter-background-image`・⑥`font-size-adjust-zero-2`・⑪`marker-content-012`。原因は記録 12）。
**残り（原因つき）**

- **空白**（css-text/white-space の不合格 48 本）　`textarea` 21 本（`textarea-*` 11・`trailing-space-and-text-alignment` 10。中身を行に組まず描画が 1 行の文字として描くので、部品の中身を流れの文字にする変更と合わせる）・`text-wrap: balance` 7・タブ 5（`tab-stop-with-float` 2・`break-spaces-tab-005`・`-006`・`pre-tab-001`）・`trailing-ideographic-space-break-spaces-002`・`-004`・`white-space-intrinsic-size-024`・`-025`（`<img>` の固有の大きさ）・`white-space-pre-wrap-trailing-spaces-021`（ぶら下がる空白を持つインラインの箱の溢れ）。CSS2/text の white-space の 34 本は本文の既定の書体のアセントが 1em を超える書体の環境の差で、不具合ではない。
- **改行**（⑰ の後）　`line-breaking-012`・`-017`（文字の中の float が行を割る。float を区間の境目〈`InlineItems.SPLIT`〉にして行を分けているので、行を組む側が行の中に float を置く構造に変える。CSS2/floats ほかにも同じ形の不合格がある）・`-023`（ジャワ文字は UAX #14 で AL で書体も無い）・`-atomic-nowrap-002`。`text-wrap: nowrap`（`text-wrap-nowrap-001`。`text-wrap-mode` を `white-space` と別の値に持ち `white-space` がショートハンドでない。[BX-348](#bx-348) で `white-space` を `white-space-collapse`・`text-wrap-mode` のショートハンドにする）。`line-break: anywhere` 5・word-break の残り（多くは `<script>` で幅を決める）は未調査。
- **行の高さ**（CSS2/linebox 5 本）　`vertical-align-applies-to-008`（見た目は参照と同じで差は未調査）・`-baseline-003`（参照の `colgroup` の無い `<col>` の幅を表が読まない。[BX-350](#bx-350)）・`-negative-leading-001`（負の行間の箱の重なり）・`inline-formatting-context-013`（参照の既定の書体の strut が 20px を超える書体の環境の差）・`-011`（字形の 1 列のはみ出し）。
- **生成内容とマーカー**　`::marker` の UA の `font-variant-numeric: tabular-nums`・`unicode-bidi: isolate`（`font-variant-numeric` を独立のプロパティとして持たない。`marker-font-variant-numeric-*`・`marker-unicode-bidi-*`）。`::before`・`::after` を `display: list-item` にしたマーカー（`after-`・`before-content-display-003`・`nested-marker`。層の鍵に疑似要素の道を入れる変更と合わせる）。`display: inline flow-root list-item`（`inline-block-list`）。`li-value-reversed-021`（作者の `list-item` の増分を `style` 属性だけに書く）。shadow DOM の slot をまたぐ順 3 本。`list-style-type-string-006`（参照の側の誤りと見る）・`-001a`・`-001b`（数字の字形の副画素のずれ）・`marker-content-012`（inline-block の中の字形の副画素。描画の側）。`text-overflow-string-*` 9 本は未調査。ブロックの `align-content`（css-align/blocks 8 本・`outside-marker-with-align-content`）は揃えの段（[BX-347](#bx-347)）。
- **`::first-letter`**　`first-letter-with-quote`（`<q>` の引用符を生成しない）・`first-letter-hi-001`・`-002`（デーヴァナーガリーの結合子音のまとまり）・`font-synthesis-*-first-letter` 3 本・`first-letter-exclude-inline-child-marker`・`first-letter-background-image`（背景画像の右端の覆い。BX-323B）。

<a id="bx-350"></a>

#### BX-350　表と表の中の display

- **系統（367 件）**　`*-applies-to`（CSS2 の backgrounds・borders・fonts・normal-flow などの「全ての要素に効く」を display の値ごとに試す。`table`・`table-column`・`table-*-group`・`table-caption` が多い）、CSS2/tables（table-anonymous-objects 42・fixed-table-layout 14）、css-tables。
- 表の中の箱（列・列の群・行の群）の背景と枠の描く順、無名の箱の生成を CSS 2.2 §17 に合わせる。描く側の変更は BX-321 の型（`SceneLayer.values()`）を読むだけにする。

<a id="bx-346"></a>

#### BX-346　ブロックの寸法・比率・直交する書字方向

- **系統（886 件）**　CSS2/normal-flow 255（min / max の height・width、%、置換要素）、css-sizing（aspect-ratio 99・contain-intrinsic-size 30・intrinsic-percent-replaced 17）、CSS2/margin-padding-clear、float、css-writing-modes の直交する流れの寸法（sizing-orthog 系）・body からの書字方向の伝播 20・フォーム部品 58、css-overflow、css-ui（box-sizing 19・outline 12）。
- 寸法と基準線の式は `BoxSizing` と `Baselines` に集める（§4.4）。整形ごとに式を写さない。

<a id="bx-347"></a>

#### BX-347　flex と grid の揃えと最小の大きさ

- **系統（581 件）**　css-grid/alignment 141（揃えによる大きさの変化 44・auto の margin・self-baseline 23）、css-flexbox 220（最小の幅・高さ 23・比率を持つ画像 19・ベースライン）、css-grid の grid-items 51・subgrid 33・layout-algorithm 26、css-align。
- 揃えの値（`safe`・`first`・`last` ほか）は実装済み。値ごとの式と、揃えが寸法の解決（stretch の有無）に戻る所を確かめる。

<a id="bx-343"></a>

#### BX-343　段 2 の断片化・包含・錨の不整合

- **系統（452 件）**　css-break 137（overflow-clip 13・transform 13・flexbox 23）、css-contain 123（contain-layout-ink-overflow ほか）、css-anchor-position 119（段組の中の錨 12 ほか）、css-multicol 34、css-ruby 17。
- size 封じ込めの内在サイズ（中身を数えない・`contain-intrinsic-size`）は未実装（`contain-intrinsic-*` は算出値だけ）。BX-345 ⑦ でキャプションの幅が最小内容幅を数えるようになり、偶然合っていた `contain-size-011` が落ちた。ruby の注記（`<rt>`）の配置は未実装。`793eda80`（BX-323C ①）で `display: ruby` が block から inline になり中身を描くようになって、試験と参照の両方が描かなかった偶然の一致で合っていた `ruby-base-different-size`・`ruby-bidi-004`（段 2）・`letter-spacing-212`（段 1）が落ちた（2026-12-15 に二分探索で特定。描いた絵で確かめた）。注記の配置を入れてこの 3 本を戻す。
- css-shapes（`shape-outside` 202）と css-text-decor の未実装のプロパティは機能の追加なので、ここに入れない（[機能計画](17_feature_plan_2026-12-24.md)）。

<a id="bx-352"></a>

#### BX-352　変更の直後の位置の問い

**完了**　論理スレッドの問いは未反映の変更を確定してから答え、変更がなければ組み直さない。要素の位置は全層の索引を作らず親からの道で引く。[実装・検証記録](14_completed_stages_2026-12-21.md#bx-352)

<a id="bx-354"></a>

#### BX-354　flex・grid・表を塊ごとに使い回す

**完了**　表・flex・grid は塊ごとに配置結果を使い回し、画面外の塊を組まない。低性能 PC での再測定は [§4.6](#targets) に残る。[実装・検証記録](14_completed_stages_2026-12-21.md#bx-354)

<a id="bx-356"></a>

#### BX-356　文書の全体（ビューポート）をスクロールする

**完了**　ルート・body の `overflow` をビューポートへ伝え、内部のスクロールと同じ経路に統合した。軽い頁での根の再描画費用、変形した箱のはみ出し範囲と窓外からの描画には制限が残る。[測定と制限](14_completed_stages_2026-12-21.md#bx-356)

<a id="bx-369"></a>

#### BX-369　配置と箱の組み立てに残る件数・深さの比例を外す

**対象**　値は [§1.9](#scaling-audit)。どれも表示は正しく、件数か深さで急に遅くなる。

| 件 | 場所 | 直し方 |
| --- | --- | --- |
| float の横の BFC の入れ子 | `FloatAvoid.place` | 全幅で整形してから残り幅で整形し直すので、段ごとに倍になる。先に残り幅を求めて 1 回で始め、高さは float の下端をまたぐかだけに使う |
| 割れない長い語 | `InlineLineBuilder.breakWithin` | 行ごとに残り全部の書記素の境目と幅を求める。境目は語で 1 度、幅は行に入る範囲だけを測る |
| 塊の鍵の無い流れ | `BlockFlow`（`b.build(null, …)`） | 流れの中で鍵を作れる区間を塊に分ける。§2.3 の `FlowChunk` の鍵のまま、`null` の塊を無くす |
| flex の項目の自動の最小の大きさ | `BlockFlow` の内在サイズ（報告） | 変わっていない子の `MinMaxSizes` を引き、変わった子だけを測る |
| ビューポート単位を使う `--*` | `Style.inheritedUsesViewport`・`BoxTreeCompiler` | 使った変数の値が変わった要素だけを解く |
| 親の背景だけの変化 | `BoxTreeCompiler`（`usesInherit`）・`ua.css` の `inherit` | 継承を求めた欄が変わったときだけ子を解き直す。style 属性の `inherit` を見落とす恐れ（報告）を先に試験で確かめる |
| カウンタとスクロール | `BoxTreeCompiler`（`nonLocal.wholeTree()`） | 箱の木に効かない `SCROLL` だけの台帳では全体を解かない |

**手順**　1 件ごとに、落ちる試験（数と確保量）→ 修正 → `FrameOracle` → 1 コミット。効果の大きい順に、入れ子の float、割れない語、カウンタ、残りの順で進める。判定用の印や新しい記憶は足さない。

**番人**　`ItemCountScalingTest` は同じ形の行を並べた文書だけを見る。「塊の鍵の無い流れ」「長い段落」「入れ子の深さ」を足し、二乗と指数の増加を検出する。

**完了条件**　1 件の変更で整形・解き直しする箱と確保量が総数に比例しない（決定 DO）。深さと文字数には 1 乗。WPT の合格一覧の後退 0。

### 3.5 BX-321　描画・シーン・合成・補間

#### BX-313 ① の設計と到達点

包含ブロックと要素の間に重ねの文脈がある場合、経路上で最も内側の該当する層へ OOF を渡す。位置と overflow のクリップは包含ブロックに従い、途中のスクロール量を戻す。経路上のチャンクは窓外でも組み、層の再利用時には経路も比較する。詳細は [当時の設計 §3.5](11_rearchitecture_plan_audit_2026-12-13.md#oof-design)。

経路を作る前の消失は BX-332、Top Layer は BX-313A、深い位置の順序と祖先効果は BX-313C、入力との整合は BX-313D で解消した。

<a id="bx-313a"></a>

#### BX-313A　Top Layer の所属・順序と CSS 整数を分ける

**完了**　Top Layer の所属と順序を `InteractionChains` に集約し、CSS 整数を浮動小数点から分離した。順序・精度の不一致は 0。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-313a)

<a id="bx-313h"></a>

#### BX-313H　GPU 作業テクスチャの再利用と回収

**完了**　`GpuWorkLayers` で物理寸法と使用範囲を分離。リサイズ負荷で作業層は 96 枚から 3 枚、静止後は 0 枚になった。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-313h)

<a id="bx-313b"></a>

#### BX-313B　OOF の振り分けと計算量

**完了**　`OofRouter` の兄弟探索と確保を線形にした。比較と確保の上限は子 1 個あたり各 16（§4.2）。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-313b)

<a id="bx-313c"></a>

#### BX-313C　描画順と位置・クリップ・効果・スクロールを分離する

**完了**　包含ブロックに従う位置とクリップを、描画順・祖先効果から分離した。重ねの文脈を作らないスクロールコンテナの外に包含ブロックがある OOF は、その箱の後で描き、中身を層にしない。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-313c)

<a id="bx-323a"></a>

#### BX-323A　合成が消費する視覚値を先に型付きにする

**完了**　変形・フィルター・クリップ・画像を宣言時に型付きにし、合成と費用判定で共有する。残る視覚値は BX-323B で扱う。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-323a)

<a id="bx-313d"></a>

#### BX-313D　描画・当たり判定・ホイールの順序を共有する

**完了**　当たり判定とホイールが描画の逆順と同じクリップを使う。ホイールは点の下の候補を手前から試すため、手前の箱が背後への入力を遮らない場合がある。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-313d)

<a id="bx-313i"></a>

#### BX-313I　背景フィルタの依存範囲を使った部分描画

**完了**　背景効果が読む範囲を差分に反映。交差しない 2 例で初回後の全面描画はどちらも 160 回中 0 回。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-313i)

<a id="bx-313e"></a>

#### BX-313E　保持を拒否した理由と再評価の入力を揃える

**完了**　保持の拒否理由と再評価の条件を `RetainRefusal` に集約。CPU・GL・Vulkan で過去の入力による誤拒否を解消した。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-313e)

<a id="bx-313f"></a>

#### BX-313F　スクロール保持を共通プロトコルへ移す

**完了**　スクロールの中身を補間と同じ保持経路に移し、専用の旧 2 型を削除。層の出入りの再描画は BX-313K で局所化した。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-313f)

<a id="bx-313j"></a>

#### BX-313J　資源予算と低メモリ時の回収

**完了**　複数ビューの資源予算をまとめ、描画スレッドで未使用資源を回収する。低性能機と Minecraft 同時実行時の配分は §4.6 の測定で決める。MOD の統合時も内部型への依存を増やさない。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-313j)

<a id="bx-313g"></a>

#### BX-313G　重複走査と CPU/GPU 境界を整理する

**完了**　動く層の探索結果を共有し、CPU と GPU の費用を分けた。画面端のぼかしと祖先クリップ内の混合も修正した。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-313g)

<a id="bx-323c"></a>

#### BX-323C　要素定義の登録表と原始的な描画命令（決定 DM）

**完了**　要素の判定元を `ElementDefinition` に集約。配置・描画のタグ名の読みと描画命令の部品固有の種類はともに 0。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-323c)

<a id="bx-313k"></a>

#### BX-313K　スクロール・補間・字形の描く費用

**完了**　スクロール・字形・画像と色の処理を改善し、層の出入りでの全面描画を 360 フレーム中 35 → 1 回に減らした。静止中の GL の走査と、縮小画像を事前に持つ費用対効果は要検討。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-313k)

<a id="bx-323d"></a>

#### BX-323D　確定したフレームから DOM への参照をなくす

**完了**　節番号と識別子を箱の作成時に固定した。描画・配置からの DOM の読み書きは 0。確定後の DOM 変更が旧フレームに反映される問題を解消した。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-323d)

<a id="bx-323b"></a>

#### BX-323B　視覚値の残りと描画命令を整理する

**実装済み**　背景・マスク・枠・影と置換内容を型付きにし、旧 `events` を削除した。画像は箱の組み立て時に選び、寸法・描画・当たり判定で共有する。SVG の `<image>` と画像の敷き詰めまで対応した。[実装・検証記録](12_implementation_notes_2026-12-17.md#bx-323b)

**残作業（②）**

1. **HTML の変形の基準**　[BX-329](#bx-329) ③ と合わせて HTML の箱の `transform-box` を解く。枠と余白のある箱で基準の違いが現れる例を作り、通常時と補間途中の描画、当たり判定、CSSOM の矩形を照合する。SVG の既存の基準も維持する。
2. **旧形式の撤去**　（`transition` の欄は BX-329 ③ で削除済み。描画の再解析は 0）[§3.2](#exceptions) の `CssSyntax#VALUE_CACHE` は利用元ごとに字句の木を渡し、最後の読み手を移してから削除する。
3. **異なる出所の画像**　画像の取得元と文書の出所を区別できる情報がエンジンと試験側の両方に必要。情報を持てるようになったら、異なる出所での `image-orientation: none` を無視し、同じ出所では指定を尊重する。WPT の `image-orientation-none-cross-origin*` 4 本と同一出所の対照例で、向きと固有寸法を確認する。出所を判定できるまでは未解決として残す。

**検証範囲**　MOD の `data-ghost-item` の目視と流体の敷き詰めは [BX-368](18_public_api_design_2026-12-24.md#bx-367-7) で確認する。ホスト画像（`item:` など）の敷き詰めは格子の範囲に 1 枚を描く制限がある。

- **WPT の系統（2026-12-14 追加。[§1.7](#wpt-audit)、736 件）**　CSS2/backgrounds 218（background-position 105・background 39）、css-backgrounds の background-size 100（vector 系）、css-masking の mask-image 63、CSS2/borders・css-borders（border-image・幅）、css-images のグラデーション 36・image-set 21、css-transforms・filter-effects・compositing の実装済みの名前だけの不合格。型に移すときに値の解決（位置の %・`background-size` の比率・繰り返し）の決定元を 1 つにし、[BX-343〜BX-347・BX-350 の共通](#bx-319-wpt) の手順で確かめる。

**完了条件**　描画での CSS 再解析と旧命令の不要な欄が、BX-329 で消す補間の分（`BoxAnimation`・`transition`）を除いて 0（タグの読みは BX-323C で 0）。画像の候補を選ぶ所が 1 か所で、DPR 1・2 の寸法・描画・当たり判定が同じ候補を使う。視覚機能 1 件の手編集は 4 ファイル以内。背景・マスク・フィルタの WPT を改善し（§1.7 の系統ごとに原因と増減を記録）、3 者の画素を比較する。

<a id="bx-329"></a>

#### BX-329　補間の所有者をビューごとに一つにする

**完了**　補間の所有者をビューに 1 つに統合し、描画時の CSS 再解析を解消した。論理と描画が同じ補間表を参照し、当たり判定は描画時刻に合わせる。[①〜⑦ の実装と検証](14_completed_stages_2026-12-21.md#bx-329)

**BX-321 完了条件**　§4 の共通判定と各段のテストに合格し、保持プロトコルと補間の所有者は各 1 つ。旧スクロール保持、旧命令の不要な欄、描画時の CSS 再解析、確定したフレームから DOM への読み書き、描画・当たり判定の要素の名前の読みと描画命令の部品の種類、既知の差分漏れ、§3.2 の例外をゼロにする。補間途中の `FrameOracle` と `memoryAndLatencyGate` の `animate` も確認する。 BX-313H/BX-313I/BX-313J の資源回収・背景効果の局所描画・長時間試験の結果も揃える。

<a id="bx-371"></a>

#### BX-371　論理と描画の待ち・画像の復号と転送

**対象**　[§1.9](#scaling-audit) の「コード」の項目。遅いフレームの原因になる待ちを扱う。平均の時間は BX-355 が受け持つ。

- **滑らかなスクロール**　`SmoothScrolls.advanceTo` は `flushInvalidation` の中だけで進み、量を CSS px の整数へ丸める。論理のスレッドが塞がる間は動かない。
- **ローカルの画像**　`ItemRaster.image` → `ImageProvider.Standard.load` が描画の途中でファイルを読んで復号する。`decoded` は 128 枚を超えると全部を捨てるので、129 枚以上を描く面では毎フレーム復号し直しうる。
- **画像の記憶の上限**　`HttpImageFetcher` は文書が使っている画像を数に依らず持つ（rc.7 で収束を優先した）。大きい画像が多い頁のヒープに上限が無い。
- **GPU**　`GpuCanvas.pushRectImage` は画像ごとに `drain()`、`GpuEffects` は `clip-path` か 2 段以上のフィルターで範囲を絞れない、`VkSwapchain` は提示のたびに `waitFence`。64 枚の画像の LRU と、GPU の装置の喪失（`VK_ERROR_DEVICE_LOST`）からの作り直しが無いこと（報告）も確かめる。

**手順**

1. 論理を 200 ms 塞いだときのスクロールの止まりと、画像 200 枚の頁の最初の描画の最大のフレームを、時計を差し替えた試験と実窓の計測で数にする。
2. スクロールの減速を、確定したフレームに載せた曲線として描画の側で進める（BX-329 の補間と同じ形）。論理へは進んだ量を返す。全てを描画のスレッドで受ける入力は [機能計画 BX-211](17_feature_plan_2026-12-24.md) のまま。
3. ローカルと `data:` の画像も取得のスレッドで復号し、届いたら台帳の `REPLACED` で知らせる（HTTP と同じ 1 本の経路）。上限は復号した画素のバイト数にし、資源の勘定（`ResourceAccount`）へ入れる。寸法は画素を手放しても残す。手放した画像を描くときだけ復号し直す。
4. GPU は同じ状態の画像をまとめて描き、提示の待ちを面ごとのコマンドプールで無くす。

**検証**　`FrameOracle`・GL と Vulkan の画素の試験・`ResourceSoakTest`・§4.6 のスクロールと画像の場面（遅いフレームの p99）。

**完了条件**　論理が塞がっていてもスクロールが進む。描画のスレッドの復号が 0。画像の画素が予算に収まり、使っている画像が予算を超えても取得と復号が収束する（`HttpImageRetentionTest`）。

<a id="bx-355"></a>

#### BX-355　Chrome 比 1.15 倍を超える残りの場面

§4.6 の GA の条件に届いていない場面を受け持つ。BX-313K・BX-349 は件数と大きな内訳を削って完了したが、次が残る（値は §4.4）。

- **解く 1 要素の費用**　hover の styleLayout（§1.6）。**行の前処理**　varied-list の幅（§1.6）。**動く項目の走査**　静止のアニメーションと全体の font-size の GL。**描き直す面積**　showcase の幅・style・hover の CPU と DPR 2。**ほか**　ホイール、CPU のスクロール、large-list の挿入。

1. BX-353 で直した計測と、低性能 PC の初回の値で場面を測り直し、効く順に並べる。1.15 倍以下になった場面は外す。
2. 場面ごとに、要素・項目・画素・待ちの「数 × 1 件の費用」に分ける。件数が Chrome と同じでも、1 件の費用は別に見る。
3. §2.3 に鍵を足す案（算出値の共有、行の前処理の保持）は、文字の編集では行内の箱が必ず替わるので、箱の参照を鍵にせず文字の節と書式を単位にする。スパイクで効果と保持ヒープを測って採否を決め、採るなら先に表へ書く。

**完了条件**　§4.6 の全対象場面が 1.15 倍以下。届かない場面は内訳と理由を示し、作者の判断を仰ぐ（条件を黙って緩めない）。`costGate`・`memoryAndLatencyGate` が退行しない。

<a id="ga"></a>

### 3.6 BX-169　測定基盤・ホスト・v2.0.0 GA

<a id="bx-331"></a>

#### BX-331　比較方法と低性能環境の基準を先に固定する

**完了**　`BenchScenarios` と `AuditLoads` で負荷と測定区間を固定した。[比較手順](../../../core/src/bench-crossengine/README.md) に従い、実効 DPR・行の位置・移動量・画面外更新の差を BX-353 で再確認する。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-331)

<a id="bx-353"></a>

#### BX-353　計測の補強と低性能 PC の初回の測定

**完了**　DPR・矩形・画素を照合してから比較する。開発機 71 場面と低性能 PC の初回測定を実施した。[実装・検証記録](14_completed_stages_2026-12-21.md#bx-353)・[再測定と判定](#targets)

<a id="views"></a>

#### BX-337　ビュー単位のサービスと寿命（前倒し）

**完了**　サービスと書体登録をビューごとに分離し、購読の寿命をマウントまたは文書に結び付けた。2 面間の混入は 0。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-337)

- `Mount` と購読の現行の寿命は [BX-364A](18_public_api_design_2026-12-24.md#bx-364a) に従う。

<a id="bx-338"></a>

#### BX-338　静止時の起床と入力の滞留（前倒し）

**完了**　期限と通知で起床を制御し、静止後の不要な起床を解消した。移動中の境界イベントを保つため、連続する入力の統合は見送った。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-338)

<a id="bx-339"></a>

#### BX-339　core と MOD の結合を断つ（前倒し）

**完了**　双方の試験資料と検査を分離した。Gradle のプロジェクト依存と同梱は [BX-367E](18_public_api_design_2026-12-24.md#bx-367-5) で外した（MOD は単独のビルド・jarJar）。[実装記録](12_implementation_notes_2026-12-17.md#bx-339)

<a id="bx-340"></a>

#### BX-340　Minecraft 固有のものを MOD へ移す（前倒し）

**完了**　Minecraft の要素・スタイル・書体・設定を MOD に移した。ゲーム内の操作は [BX-368](18_public_api_design_2026-12-24.md#bx-367-7) で確認する。[実装記録](12_implementation_notes_2026-12-17.md#bx-340)

<a id="bx-341"></a>

#### BX-341　Bulix への改名と成果物の構成（前倒し）

**完了**　エンジンの 5 成果物を Bulix に改名し、座標とモジュール名を固定した。MOD の名前とパッケージは維持する。[改名と検証](14_completed_stages_2026-12-21.md#bx-341)

<a id="bx-342"></a>

#### BX-342　エンジンを別のリポジトリへ切り出す

**開始条件**　BX-339〜BX-341、BX-359〜BX-364（BX-361D〜BX-361H を含む）、BX-366・BX-365H・BX-365G・BX-365I と [BX-367G](#candidate-results) の合格。相手のチェックアウトなしで両側を検査できることを目標にする。[分割予行](#split-rehearsal) の結果を分割後の合格に流用しない。

| 順 | 作業 | 検証・完了条件 |
| --- | --- | --- |
| BX-342A　履歴と候補の保全 | 元の参照と候補一式を保全し、別クローンで `git filter-repo` を試す。初期の混在した `src/`、`b4d519bc` の core 移動、`75f21844` の MOD 移動、旧 `core-glfw`、`17bbf538` の改名を追う。旧 DLL はパスとオブジェクト ID で識別し、当時のライセンス・帰属表示と移行するコードを照合する | `CssParser.java` などの初期履歴、旧新コミット対応表、不要なバイナリと MOD 資産の有無、容量を確認。候補の repo・manifest・記録を `build/` の外から取得できる。履歴変換前のハッシュを保存。**済み**（下の記録） |
| BX-342B　テスト・文書・CI | MOD の設定ファイルの存在確認を MOD に移し、エンジンでは組み込み禁止を維持。相対リンクと旧リポジトリの絶対 URL を更新。エンジンに計画書・`ci-linux.ps1`・配布枝生成を置き、MOD に確認用パックと `mod-manual*` を移す。CI の実行者の制限が今のリポジトリの番号（`repository_id == '1418302315'`）に固定されているので、両側の番号に直す（直さないと新しい側の全ジョブが飛ばされ、何も検査しないまま失敗も出ない）。両側の CI、wrapper、改行・除外設定を整える | `build.yml`・`full-tests.yml`・`ci-linux.sh` から相手のソース前提を外す。MOD は固定成果物を取得し照合。利用者向け HTML は各側の原稿から生成し、Pages の URL と導線を確認する。**済み**（下の記録） |
| BX-342C　正式分割 | エンジンを `bulixengine/bulix`、MOD を EnderFrameLib へ。候補の 9 ファイルを Bulix の Release へ置き、[つなぎの 3 ファイル](#bx-342b)と CI の条件の旧番号を消す。名前・`publishForMod`・公開設定を整理し、既存候補を上書きしない。MOD は jarJar の単一経路を維持 | 保存した元の参照と照合し、切り出し後の両コミットと取得先を記録。独立 CI は `includeBuild`・依存置換・手元の Maven に依存しない。**済み**（下の記録） |
| BX-342D　独立検証 | 各リポジトリ単独で全件試験と CI。MOD 本番・テスト・開発用の内部参照 0、`ModJarPackagingTest`、`runGameTestServer`・`runPackagedGameTestServer` を確認 | 内包先・版・サービス発見・資源読込・二重収録 0。依存や起動条件の変更で影響を受ける実機操作も再試験し、BX-367 と別に結果を保存。**済み**（下の記録） |

**BX-342A の記録（2026-12-22・済み）**　置き場所は開発機のリポジトリの隣の `bulix-archive`（中の `README.md` に復元の手順。この機械の外には写していない）。

| 確認 | 結果 |
| --- | --- |
| 元の参照 | 全参照の bundle（1,091 コミット、`dev` = `5d4f8038`、SHA-256 `3dcd6245…`）。複製して `fsck` の異常 0・コミット数一致 |
| 候補 | rc.1〜rc.9 の 1,431 ファイルが `build/candidates` と一致。公開物は 9 版とも `manifest.tsv` と 25 / 25 一致 |
| 切り出しの予行 | bundle から `git filter-repo` 2.47.0。1,085 → 1,053 コミット（MOD だけの 32 は消える）、24.78 MiB。最新の木は今の木から `mod/` と `scripts/mod-manual*`（BX-342B で `mod/scripts/` へ移動）を除いたものと完全に一致（4,382 ファイル）。`CssParser.java` は 2026-10-14 まで辿れる。2 回の予行で共通のコミットの新しい番号は同じなので、本番までに `dev` が進んでも対応表は足すだけでよい |
| 除いたバイナリ | `lunex_video.dll`（blob `b5d789e5`・`cca88058`・`ece6784a`）、`.lwjgl/` の `freetype.dll`（`e6622579`）・`lwjgl.dll`（`ae441145`）、`core/build/`。変換後の履歴に DLL は 0 |
| ライセンス | 最初は LGPL-3.0 の宣言（`gradle.properties`）、2026-10-18 に GPL-3.0 の本文、2026-11-28（`91223875`）からエンジンは Apache-2.0。作者は全コミットで本人だけ。過去の版のライセンスの文書は履歴に残す。本番ソースに移植・派生の表示は見つからなかった |
| 秘密情報 | 鍵・トークンの形の検索で一致したのは WPT の試験名（`mask-…`）だけ |

<a id="bx-342b"></a>

**BX-342B の記録（2026-12-22・済み）**　エンジンの本番ソース・POM・NOTICE は変えていないので、候補は rc.9 のまま。

| 対象 | 形 |
| --- | --- |
| MOD のエンジンの取り方 | `mod/engine.lock.tsv` が版と 9 ファイル（JAR・POM・GMM）の大きさと SHA-256 を固定する。`mod/scripts/engine-repo.sh` が取って照合し、1 つでも違えば置き場所を作らない。取得先の既定は Bulix の Release、`BULIX_SOURCE` で替える |
| MOD の検査 | `mod/scripts/check.sh`（組み立て・試験・両方の GameTest。`build/mod-jar.tsv` に SHA-256）。MOD の CI は同じスクリプトだけを呼ぶ。実機の確認用の世界とパックは `mod/scripts/manual*` |
| CI の条件 | エンジンは `1506292885`（bulix）と `1418302315`（分割前）、MOD は `1418302315`。実行者は `actor_id` で見る（bulix の所有者は組織なので、所有者の名前と比べると全ジョブが飛ぶ）。知らないリポジトリでは `repository` のジョブが落ちる。番人は `CiWorkflowGuardTest`・`ModCiWorkflowGuardTest` |
| 参照の禁止 | `ModIsolationTest#engineToolsAndCiDoNotNeedTheMod` が、エンジンの道具と CI が `mod/` を使わないことを見る。例外は**つなぎの 3 ファイル**だけ: `.github/workflows/mod.yml`・`scripts/mod-standalone.sh`・`scripts/ci-linux.d/mod.sh` |
| 文書 | MOD の説明と規約は `mod/README.md`・`mod/CONTRIBUTING.md` へ。エンジンから MOD へは、分割の前後で変わらない Pages の URL で張る。MOD からエンジンへは `bulixengine/bulix` の URL（**BX-342C で push するまで切れている**）。ガイドのサイトは側ごとの `site.json` から作る |
| 単独の検査 | 今の木から「エンジンだけ」「MOD だけ」を別の場所へ取り出して実行。エンジンは `build` と `core` 直下の番人、MOD は `check.sh`（試験と GameTest 6 ＋ 6、内包の 3 JAR は rc.9 と一致）。サイトはエンジン 10 頁・MOD 11 頁でリンク切れ 0 |
| 残り | 今のリポジトリの Pages は BX-342C まで公開し直さない（エンジンだけの内容で上書きしないため、公開のジョブは bulix でだけ動く） |

**BX-342C の記録（2026-12-22・済み）**

| 対象 | 結果 |
| --- | --- |
| エンジン | `bulixengine/bulix` の `dev` = `035f6ce4`（1,057 コミット。既定の枝）。`main` は alpha で作る。番号は[新旧の対応表](15_commit_map_repository_split_2026-12-22.txt)。以後の番号はこのリポジトリのもの |
| MOD | `nishiyu24/EnderFrameLib` の `dev` = `53c364b3`。履歴は書き換えず、`0ed69a3c` の上の普通のコミットで MOD だけにした。中身は分割前の `mod/` と同じ |
| 候補の公開（分割のとき） | Bulix の Release `v2.0.0-rc.9`（プレリリース。元は `4232bbe5` = 旧 `cb4ee9e0`）に MOD の要る 9 ファイルと `manifest.tsv`。公開先から取り直して 9 / 9 一致。残り 16 ファイルは手元の保全先だけにある |
| 成果物の同一性 | 分割後のソースから rc.9 を組み直し 25 / 25 一致。MOD の JAR は分割の前後で同じ（`16792ad1…`） |
| 試験 | エンジン: Windows 全件・`ci-linux.ps1 -Full`（5,261 件、失敗 0）・bulix の CI（`035f6ce4`）合格。MOD: 公開した Release だけで `check.sh` 合格（GameTest 6 ＋ 6） |
| 見つけた結合 | `RegressionCatalogTest` が MOD のソースを読んでいた（BX-342B の単独の検査は一部の試験だけで、見逃した）。MOD の 37 行を MOD の側の同名の一覧と番人へ移した |
| 発行前の MOD の確認 | `check.sh --engine <置き場所> <版>`。分割前の `mod-standalone.sh` の代わり |
| Pages | bulix に `dev` だけ・本人の承認つきで有効にした。公開は承認のたびに 1 回 |
| 手元 | 今のフォルダはエンジン。MOD は隣の `EnderFrameLib` |

**BX-342D の記録（2026-12-22・済み）**　公開したリポジトリを新しい場所へ clone し、手元のチェックアウトを使わずに確かめた（エンジン `64205d30`、MOD `53c364b3`、Windows 11）。

| 確認 | 結果 |
| --- | --- |
| エンジンの全件 | core 4,891・gl 261・vulkan 111・desktop 101・lwjgl 3、失敗 0。bulix の CI は `build`・`full-tests`（全件・WPT の全件・計測）とも合格 |
| MOD の全件 | 512 件（`ModJarPackagingTest` を含む）、GameTest は開発・配布とも 6 / 6。エンジンは公開した Release から取得。CI 合格 |
| 参照と二重収録 | 内部の型の参照 0（本番・試験・開発用）。JAR にエンジンのクラスの展開 0・開発用の見本 0、内包は rc.9 の 3 JAR だけで範囲は `[2.0.0-rc.9]`。ビルドは `mavenLocal`・`includeBuild`・依存の置換を使わない |
| 実機（配布 JAR） | 起動時の版は 3 つとも rc.9、ERROR 0。ショーケース・PNG と SVG・同梱の動画・品物の頁を表示し、開発用の `/efdev` は無い |
| 実機（開発） | 指定なしの `runClient` が固定した rc.9 で起動、ERROR 0。コンテナ・Canvas の見本・ショーケース・動画を表示 |
| 回していない | 音・IME の変換・ホイール・YouTube。JAR が分割前と同じ SHA-256 なので BX-368 の実機の操作の結果を引き継ぐ |

<a id="alpha-prep"></a>

**alpha の準備（2026-12-23・済み）**　手順は [CONTRIBUTING の「公開」](../../../CONTRIBUTING.md)。

| 項目 | 結果 |
| --- | --- |
| NOTICE と許諾 | MOD の部品（yt-dlp・JNA・MDK）の記載を外し、同梱する第三者のデータと生成物 6 件（Brotli・Unicode・WHATWG・OpenGL・Vulkan・Wayland）の許諾を `THIRD_PARTY_LICENSES.txt` にまとめ、15 の JAR に入れた。rc.10 までは許諾文が無かった。`CandidateInspector` が JAR ごとに見る |
| ビルドの設定 | 各モジュールの試験・計測・デモを `dev.gradle` へ分けた。`:core` の公開設定の重複と旧 OSSRH（`MAVEN_REPO_URL`）を消した。タスクの一覧は分割の前と同じ |
| `main` の生成 | `scripts/MakeDistribution.java` が許す一覧 `scripts/distribution/files.txt` で 1,498 ファイルの木を作る。その木だけで組んだ 25 ファイルは `dev` のものとバイト一致。`dev` の前の版との差は NOTICE と許諾文（とそのハッシュを書く `.module`）だけ |
| 公開 | `main` の `release.yml` が署名し、`scripts/CentralBundle.java` が欠け・和・署名の形を検査して Central Portal へ送る（公開は人が押す）。手元では使い捨ての鍵で署名 25 件の検証と bundle の作成、送信は手元の受け口まで。**Central への実際の送信と GitHub での `release.yml` は未実施** |

検証（2026-12-23、Windows 11・Temurin 21・25 と WSL の Ubuntu）: Windows の全モジュール 5,476 件・失敗 0（スキップ 27）、`verifyPublishedModules`、`costGate`・`memoryAndLatencyGate`（両 OS）、`ci-linux.ps1 -Full` が合格。1 回目の全件で落ちた `ScrollCostTest`（スレッドの CPU 時間の 15.6 ms 刻みで両者が並ぶ揺れ）は、GPU へ出す図形の数（141 対 5）と交互の計測で判定する形に直した（空き・全コアの負荷で各 20 回、失敗 0）。

残り: 利用者が User Token・署名の鍵・`maven-central` の環境を用意する。JAR の中身（NOTICE・許諾文）が rc.10 と違うので、alpha の版は [再判定規則](#candidate-results) に従って確かめる。

**文書の整備（2026-12-22）**　利用ガイド・技術資料・実機手順を HTML に移した。[公開手順](../../../scripts/docs-site/README.md) に従って生成する。対応表の生成元と Java 探索先を改名後のパスに合わせ、探索 0 件を検出する。コピー上で第1〜4節を再生成し、第5・6節の保持を確認した。配布資源の `fidelity-dump.html` にも新しい文書名を反映した。発行済み rc.3 は変更せず、この更新を含めて発行するときは別版として再判定する。

**並行可能な保守**　複数エンジンのキャッシュ・初期化順、子レイヤーでのサービス発見、試験的な `inspect` の利用、MOD 内の既知の循環 2 組は継続調査とし、分割条件に追加しない。

<a id="bx-351"></a>

#### BX-351　公開の面の欠陥と夜間の検査

**完了**　DPR の伝播、動画の解放と起床、文字の切り捨てと DOM 深さ制限を修正し、夜間 WPT の全件比較を追加。修正時の WPT 合格数は増減 0。 [実装・検証記録](12_implementation_notes_2026-12-17.md#bx-351)

<a id="bx-357"></a>

#### BX-357　本番 Java の重複実装を削除・整理する

**完了**　17 件を統合し、3 件は一部を理由付きで維持した。未判定・統合後の旧実装は 0。[採否と記録](14_completed_stages_2026-12-21.md#bx-357)。本体の一致は `java scripts/FindDuplicateMethods.java build/duplicates.tsv` で再集計する。旧調査と BX-367 事前レビューの原文は分割前の `2a6b3aa9` に残る。

<a id="bx-372"></a>

#### BX-372　番人と CI の抜け・変更の広がりを減らす

**状態（2026-12-23）**　完了。実際の CI（`6043baae7`）で 3 つのジョブが成功し、Windows の数を表 `ci-aborted-tests.txt` に固定した。

| 件 | 直した形 |
| --- | --- |
| CI の範囲 | `build.yml` を 3 つのジョブに分けた: Linux の core、装置（GL・Vulkan を CPU の実装で、窓を画面なしの Wayland で）、Windows（core・desktop）。中断した試験の数はモジュールと理由ごとに表へ固定し、増えると `CiAbortedTests` が落とす |
| `ArchitectureHealthTest` | 持ち場ごとに 5 つへ分けた（`ModuleDependencyGuardTest`・`LayoutPaintGuardTest`・`EngineStateGuardTest`・`PaintPipelineGuardTest`・`RemovedTypesGuardTest`）。番人 66 本は減らしていない |
| 綴りを固定する番人 | メソッドの命令と定数プールで、呼び出し先の型を見る。窓の描画側の番人は、本体を別のメソッドへ移した後は何も見ていなかったので、口から届くメソッドをたどる形に直した |
| 整形文脈の終わり | 大きさの確定・流れの外の箱・はみ出しを 1 つの部品にまとめ、`LayoutFragment` は名前で値を決めて作る |
| `common` の依存 | 数え直すと 83 型・循環 5 組（25 型）。循環を切り、`document` ← `view` ← `input` ← `host` の一方向の 4 パッケージに分けた。向きは `PackageCycleRatchetTest#commonLayersLookOnlyDown` が見る |
| 段の番号だけの注釈 | 一括では直さない。触った所から、番号でなく理由を書く（続ける） |

**検証（2026-12-22）**　手元の Windows: core 4,922（中断 6）・core-gl 261・core-lwjgl 3・core-vulkan 111（中断 1）・core-desktop 103（中断 20）、`costGate` 62 項目、`memoryAndLatencyGate`。WSL の Linux Full: 5,406（中断 70。GPU か画面が無くて中断したのは Vulkan の 1）と両方の性能検査。MOD は今のソースのエンジンで `check.sh --engine`（GameTest 6 / 6）。`core-desktop` の 2 件は分ける前のパッケージ名を期待していて落ち、直して両 OS で取り直した。

**実際の CI（2026-12-23、`6043baae7`）**　Linux: core 4,951・core-gl 261・core-lwjgl 3・core-vulkan 110（中断 1）・core-desktop 62。Windows: core 4,959（中断 14）・core-desktop 70（中断 32。GL 3.2・Vulkan・Wayland が無い分）。初回の CI で落ちた動画と窓の試験は、デコーダに直に聞く・GStreamer を入れる・Xvfb を初期化し直させないことで直した。

**完了条件**　CI が GL・Vulkan・Windows を実際に走らせたことを数で示す。整形文脈の終わりの処理が 1 か所。番人の数と検出する変異は減らない。

<a id="review-1224b"></a>

#### 外からの点検 2（2026-12-24）　報告された 5 件

利用者が受け取った点検の報告を写したもの。**5 件とも手元で再現し、報告された原因も合っていた**（再現のプログラムは `build/review-next/ReleaseChecks.java`。`build/` の下なので Git には入らない）。局所の直しをせず、原因の構造を直す（利用者の決定。2026-12-24）。

| 番 | 重さ | 症状（Chrome 159 との差） | 原因 | 直し |
| ---: | --- | --- | --- | --- |
| 1 | 重大 | `<div contenteditable><b>ab</b></div>` で Home → 右矢印 → Enter が `IndexOutOfBoundsException: Index -1`。Chrome は `<b>a</b><div><b>b</b></div>`。`<span>`、ブロックの中の `<b>` でも同じ | `DomMutations` の `splitPointToChild` が、分けるブロックの直接の子でない文字の節を返し、添字 -1 を使う | 済み（[BX-381](#bx-381)）。分割を平文の位置の上に作り直した（`EditSplit`）。どの位置の Enter も例外にならない |
| 2 | 重要 | `abcdef` の先頭の `ab` を末尾へドラッグして `cdefab` にした後、Ctrl+Z 1 回で `cdef` になり文字が消える（Chrome は `abcdef`）。`input` と `contenteditable` の両方 | `DragTextEdit` が、元の削除と先への挿入を別々の履歴に積む | 済み（[BX-381](#bx-381)）。操作 1 回が履歴 1 つ。1 回で文字も元の選択も戻る |
| 3 | 重要 | 透視投影で near 0.001・far 100,000 にすると、正面 z = -2 の箱は描かれるのに `pick` とクリックが失敗する（far 1,000 では成功） | `Raycaster3D` が遠い面を単精度の逆行列から戻すときに精度を失い、レイを作れない | 済み。レイ・`project`・`unproject` を、描くための行列の逆でなくカメラの軸と画角から倍精度で求める（`CameraSpec`） |
| 4 | 中 | `ab<img>` で画像の後ろへ移ると、画像の右端は x = 98.89 なのに `EditState.caret()` が x = 0。打った文字は正しい所に入る。IME の候補窓の位置にも効く | `DomCaretGeometry` が画像の後ろの点の座標を持たない | 済み（[BX-381](#bx-381)）。物も行の中身に数え、キャレットを物の端に置く（`EditLines`） |
| 5 | 中 | 材質の取っ手を持ったまま `scene.dispose()` → `material.dispose()` の順に閉じると、設定した画像が回収されない（逆の順なら回収される） | `MaterialImpl` は場面が終わると `alive()` が偽になり、`map = null` に届かない | 済み（[BX-382](#bx-382) の組 1）。取っ手は中身を場面から借りるだけにし、場面が終わると全ての取っ手から一度に外れる。閉じる順に依らない |

<a id="review-1224c"></a>

#### 外からの点検 3（2026-12-24）　報告された 2 件

発行の前の追加の点検。前の 5 件は直っていると確認され、新しく 2 件が挙がった。**2 件とも手元で再現し**（`build/review-bbe/Rc11Checks.java`。Git には入らない）、直した。

| 番 | 重さ | 症状 | 原因 | 直し |
| ---: | --- | --- | --- | --- |
| 1 | 重大 | `abcdef` の先頭の `ab` を別の欄へ引き、落とす前に `Q` と打つと、`c` まで消えて `def` になる。Ctrl+A の後の `Q` なら空になるか、`contenteditable` では例外になる | 引き始めの範囲を `SourceSelection` に写し、変わった中身へそのまま当てていた。選択の正本（欄か文書の選択）が別にあるのに、2 つ目を持っていた | 写しを消した。ドラッグが持つのは運ぶ文字と元の対象だけ（`DragTextEdit.Picked`）で、消すのは落とす時の今の選択、それも文字が運んだものと同じときだけ。違えば写し（`copy`）になる。引いている間のキーと文字は頁へ渡さない（HTML §6.11.5） |
| 2 | 重要 | `contenteditable` を編集した後に編集禁止にし、別の欄で Ctrl+Z を押すと、禁止した要素の中身が変わる | `HostEditor.writable()` がいつも真だった。書いてよいかの規則が、欄と編集の根で別々に書かれていた | 規則を `TargetEditor.writable` の 1 つにした（欄は `:read-write` と同じ `TextControls.isMutable`、編集の根は今も根か、どちらも文書の中か）。履歴は、対象のどれか 1 つでも書けない操作をとばして残し、また書けるようになれば戻せる |

**Chrome 159 の実測と、報告の確かめ**　報告のとおり、Blink は元の範囲を持たず、落とす時に「同じ文書・選択にフォーカス・編集できる範囲選択・コピーのキーでない」を見て、今の選択を消す（`DragIsMove`・`DeleteSelectionAfterDraggingWithEvents`）。道具 `scripts/contenteditable-drags.mjs` で 418 の場面（移動・コピー・取り消し、引いている間と落とす途中の入力・選択・DOM の変更・除去・編集禁止、受け手による中止と変更、複数の対象の履歴）を実機で動かした表と照合する（`ContentEditableDragsTest`）。

**Chrome に合わせなかった所**　223 の場面で違え、理由を操作ごとに `drag-differences.txt` に書いた（16 種）。基準は、文字が失われない・同じ文字が 2 度入らない・標準に書いてあることを優先する、の 3 つ。主なもの:

- 途中で別の文字が選ばれたら、Chrome はその文字を消す。Bulix は消さず、写しにする。
- 挿入を止めたか、入れられなかったとき、Chrome は元の文字を失う。Bulix は戻す。だから、`beforeinput`（`insertFromDrop`）を止めて自分で入れる頁では、元の文字も残る。
- 片方だけ編集禁止にした移動の取り消しで、Chrome は書ける側だけを戻し、文字が消えるか 2 つになる。Bulix は操作ごとに戻すか、何もしない。
- 編集のイベントは編集の根へ送る（Input Events。前は一番内側の要素へ送っていた）。

**同じ調べで直したこと**　写しただけの移動でも `dragend` が `move` と伝えていた。欄の中の移動の途中でスクリプトが値を替えると、何も変えない取り消しが 1 回分を使っていた。`input`（`deleteByDrag`）の受け手が選び直した文字を、挿入が上書きしていた。`DraggedTextTest` は、どんな割り込みの下でも消えるのが運んだ文字だけで、取り消しが半分だけ戻らないことを、乱数の 1,200 の場面で見る。

**残した違い（既知）**　編集禁止か `disabled` にした要素はフォーカスを保つ（HTML は描画の前に外すと定める）。Ctrl+Z は、編集できる対象にフォーカスがあるときだけ効く。

<a id="bx-381"></a>

#### BX-381　編集の位置を 1 つの型にする（済み。2026-12-24）

**理由**　画像か編集できない要素だけの行の隣の Backspace が前の段落ごと消す・切り取りが写した要素を残す（BX-367 で直した）・太字の中の Enter が例外になる・移動の取り消しで文字が消える（[点検 2](#review-1224b)）は、どれも「キャレットの位置」を選択・平文・削除・分割・座標が別々に DOM から求めていたのが原因。

**形**（今の型は §2.4 の「編集」の 2 行）

- 位置は平文 `EditText` の添字 1 つ。レイアウトの入力の箱 `BoxNode` の純粋な関数で、空白がまとまるか・何がブロックか・何が 1 つの物かを、レイアウトが読むのと同じ値で決める（タグの表を別に持たない）。だから、見える文字と平文の文字は 1 対 1 になる。
- 座標（上下・Home と End・クリック・キャレットの矩形）は、描いた行 `LineFragment` から作る 1 つの表 `EditLines` だけが持つ。空の行と、右から左の文字の間の物の向きは、行が自分で答える（`LineFragment.Marks` の `end`・`rtl`）。
- 変更は 3 つ（`EditDelete`・`EditInsert`・`EditSplit`）。どれも、変える前に平文と箱から必要なことを全部読み、その後は DOM へ書くだけ。書いている途中の DOM を読み直して判断しない。
- 操作 1 回が履歴 1 つ（`EditHistory.Unit`）。変更そのもの（節の出し入れ・文字の差し替え）を並べて持つので、節は同じ実体のまま戻る。欄も編集の根もビューに 1 本の履歴に積み、ドラッグの移動・貼り付け・IME の確定も同じ口を通る。
- 型の参照は一方向（段落 → ブロック → 平文 → 行 → 編集 → 受け口）で、循環は番人が落とす。`DomCaretGeometry`・`DomDelete`・`DomMutations`・`DomSpanDelete` は消した。

**確かめ方**　続けた操作 3,904 通りの Chrome の表と、理由つきの差の一覧（[BX-375](18_public_api_design_2026-12-24.md#bx-375)）。乱数の並びと操作の性質の試験 `EditPropertyTest`（どの編集も平文では 1 か所の置き換え・取り消し 1 回で節と選択まで元どおり・増分の平文が作り直しと同じ）。`EditHistoryTest`（どの 2 つの編集の対象の間の移動も 1 回で戻る）。1 回の編集の時間は文書の大きさに依らない（段落 20・500・2,000 で同じ桁）。

**残した違い**　編集の平文はブロックの中の行だけをつなぐ・表のセルを越えてつながない・消した字の見た目を次に打つ字へ引き継がない・ドラッグで移すのは文字だけ（Chrome は要素ごと）。理由は一覧の各行に書いた。

<a id="bx-382"></a>

#### BX-382　持ち主と解放の規則を共通にする

**理由（2026-12-24）**　BX-381 と同じ点検で、終わった 3D の場面の形のメモリ・閉じたビューの最後のフレーム・装置が覚え続ける閉じたバッファと画像・外した板という、解放の漏れが続けて見つかった。いつ手放すかを種類ごとに手で書いていて、1 か所の書き忘れが漏れになる。

**規則**

- 中身は持ち主ごとの 1 つの物に集め、終わりはその物ごと手放す（替えるときは新しく作る）。欄を 1 つずつ消す口は持たない。足した欄の消し忘れが、そのまま漏れになるため。
- 閉じるのが要る物（GPU・ネイティブのメモリ・スレッド・購読）は、開いた所で持ち主の `OwnedResources` に渡す。組み立ての途中の失敗も普通の終わりも同じ経路を通り、作った逆順に 1 度だけ閉じ、1 つの失敗で残りを止めない。GPU の物は使い終わりを待ってから壊す。
- 利用者が持ち続けられる取っ手は、中身の代わりに券 `Lease` を持つ。持ち主が終わると、全ての券から中身が外れる。
- 終わった後の呼び出し: 値の読み口は最後の値か空、中身の要る呼び出しは `IllegalStateException`、片付けとリスナーを外すことは黙って済む。

| 組 | 範囲 | 状態 |
| ---: | --- | --- |
| 1 | 利用者の取っ手（ビュー・出力・状態・文書と要素・拡張・3D の場面と物・形・材質・画像・動き）を持ったまま、ビューを閉じる・文書を替える・場面を終える | **済み（2026-12-24）**。型は §2.4 の「持ち主と解放」 |
| 2 | 生きた文書の中で外した要素（下の表） | 途中。外したときの手順・文書への所属・一覧の並べ替え・状態の値の束縛は**済み（2026-12-24）**。残りは下の「残り」 |
| 3 | 装置（GL・Vulkan）・描画器・窓・復号器・通信路の、途中の失敗と閉じる順。持ち主・閉じる順・閉じた後の扱い・試験の 1 つの表と、表に無い閉じられる型を落とす番人 | 未着手 |

**組 1 の確かめ方**　`ClosedHandlesTest`: 取っ手 45 種を持ったままビューを 6 通りの順に終え（場面だけなら 15 種を 4 通り）、そこから届く物が中身の量に依らないことを、中身を 3 倍にした実例との比で見る（直す前は 41 種のうち 37 種が中身へ届いた）。GC で実際に消えることと、前の文書に触っても今の文書が動かないことも見る。要素を持てばその文書の木は残り、フレームの写し・当たりの結果・動きの素材は中身を持つ値のまま（どちらもブラウザの形）。3D の登録の途中の失敗は `GeometryPoolTest`・`GltfMotionTest`。

閉じたビューを持ち続けたときに残る量は、`showcase` 0.74 → 0.002 MB、`voidwave` 1.91 → 0.007 MB、2,000 行の一覧 2.34 → 0.009 MB（`d7e7299f8` と比べた実測。書体なし・描画なし）。開いているビューの重さは変わらない（1.84 → 1.82 MB、3.79 → 3.80 MB、2.58 → 2.58 MB）。ヒープの検査は準備のビューの残りを基準に含めていて、その分 `heap:` の行が約 0.14 MB 増えて見えたので、含めない測り方に直した（上限は変えない）。

**組 2 の実測（2026-12-24）**　「作る → 触る → 外す」を 40 回くり返して残った要素の数。最後の行のほかは BX-381 より前（`d7e7299f8`）からあり、数も同じ。

| 残り方 | 操作 | 握っている所 |
| --- | --- | --- |
| ~~使うほど増える（40 / 40）~~ → **0** | 状態の値を読む要素（`{{k}}`・`data-list` の行ほか） | 直した（下の「状態の値の束縛」） |
| 使うほど増える（40 / 40） | スクロールした箱（`smooth`・`sticky` を含む） | `ScrollState` の表の鍵は弱いが、量の写し `ScrollOffsets` が節を強く持つので消えず、次の写しにもまた入る |
| 同上 | 観測者（`MutationObserver`・`ResizeObserver`・`IntersectionObserver`）の対象 | 生きている観測者が対象を強く持つ（標準では、対象が観測者を持つ） |
| 上限あり（7〜8 個） | ホバー・フォーカス・入力・一覧ほか | `InteractionState` が、外した木ごとの状態の表を 8 つまで残す |
| 上限あり（1,000 操作） | 編集の根の中で外した段落 | 取り消しの履歴（BX-381。元へ戻すのに節が要る。Chrome も同じ数。前は中身の全体の写しを積んでいた） |

**外したときの手順（済み。2026-12-24）**　節が親の子の並びから外れる所は 1 つ（`DocumentLink.detached`）なので、HTML の removing steps もそこに置く（`DocumentState.removed`）: フォーカスを body へ戻し、ホバーと押下を残った親までに縮め、最前面から外す。前は、フォーカスのある要素を外しても `document.activeElement` がその要素のままだった。イベントは標準のとおり送らない（Chrome 159 の実測では `change`・`blur`・`focusout` を送る。標準は、外した要素への送信をしないと定める）。

調べる途中で見つけた 2 つも、同じ規則で直した。

- **HTML から作った節が自分の文書を知らなかった**: 文書を書くのは DOM の口で作った節だけだったので、Range と選択が中身の変更に付いて動かず（`insertData`・`removeChild` の後も元の数のまま、外した節の中に残る）、外した節の `getOwnerDocument()` は null だった（編集の途中で受け手が要素を外すと例外になる）。「並んだ子はいつも親の文書を持ち、外しても持ち続ける」を、子を並べる所の規則にした。`splitText` も DOM 標準の順（足す → 範囲 → 文字を替える）で書き直した。
- **一覧（`data-list`）の更新が、残る行も一度外して付け直していた**: 残る行の `:focus` の見た目が消え、行の中の開いたダイアログが閉じた。`ChildList.arrange` が並びだけを替え、残る行は外さない。

**状態の値の束縛（済み。2026-12-24）**　束縛は節が持つ 1 つの物 `NodeBinding`（書かれた `{{…}}`・最後に写した値・一覧の行）にし、読み解いた形は `BindingPlan`、写すのは `ReactiveDomBinder` だけにした。節の外の控え（`TemplateDeps`・`Bindings` の表）と、知らせずに書く口（`InlineStyleOverlay`・`BindingPatchTable`・`DomUtils` の書き込み）は消した。

- 値は DOM の API と同じ口で書く。前は、状態の値が変えた属性・文字・行が `MutationObserver`・要素の振る舞い・一部の規則に届かなかった。`setId` も同じ。数の `style` も属性に書く（専用の列より遅くはならない。手元の測りで棒 1 本 131.9 → 85.2 µs、20 本 201.0 → 68.5 µs。正式な A/B はまだ）。
- 後から足した・動かした・束縛を変えた節にも、次のフレームか寸法の問いの前に写す。スクリプトや利用者が書いた物は、束縛の値が変わるまで残る。
- 途中で見つけて直した物: チェックボックスを押すと `value` が書き換わる・欄の値が囲む `form` の `:valid` に届かない・翻訳を差し込まないビューで `{{i18n:…}}` が名前に置き換わる。
- 確かめ方: `BoundDomTest`・`TypedValueTest`・`BindingSyntaxTest`、乱数の場面で「変わった名前だけを写す = 作り直す」を見る `BindingPropertyTest`。全件の `:core:test` は 5,267 件・失敗 0。**性能の検査（costGate・memoryAndLatencyGate）と他のモジュールの試験は、この変更の後にまだ回していない。**
- MOD の試験 1 件（`ReactiveStateStoreTest#testNumericStyleBindingsReachLayoutThroughThePatchTable`）は、数の `style` が属性に見えないことを確かめているので、rc.11 を取り込むときに直す。

**組 2 の残り**　節に付いた状態は節の側が持ち、節と一緒に離れて一緒に回収される。節を鍵にした表を、文書やビューの側に置かない。測り直した残り（40 回中）は、スクロールした箱 40・観測者の対象 3 種とも 40・最後に触った 1 つ（`InteractionChains.scratchChain`・`InputSessionState.lastClickNode`・`Tooltips.candidate`）。一度に 400 行を外す測りでは 0。

- スクロール量: 外したときの手順で部分木の量を捨てる（Chrome も外すと 0 に戻す。`Element::RemovedFrom`）。`ScrollState` の弱い表は要らなくなる。
- 観測者: 登録は対象の節が持ち、観測者は対象を弱く持つ（DOM 標準 §4.3 と Blink の形）。知らせる順は作った順、外した部分木には次の知らせまでの登録（transient）を付ける。`IntersectionObserver` の `root` も弱く持つ。
- 対話の状態: 番号の空間 `NodeIds` が自分の節の表を持つ。`InteractionState` が外した木の表を 8 つまで控える仕組みは消す。
- **見つけたがまだ直していない不具合**: 要素を外している間に `checked`・`disabled`・`open`・`indeterminate` を消すと、戻した後も `:checked` などが当たったままになる。属性で決まる状態を `StateFlags` にも二重に持つため（`overridden` と `DomEdits#syncAttribute`）。二重の側を無くして直す。`StateFlags` の算出スタイルの欄は、もう誰も書かない残りなので一緒に消す。

**完了条件**　表と実装が一致し、全ての行に試験がある。使うほど増える残りが 0。`memoryAndLatencyGate` の上限は変えない。

<a id="bx-262"></a>

#### BX-262　公開 API の整備と互換性の確認（決定 DQ）

[公開 API 設計](18_public_api_design_2026-12-24.md) に公開範囲・契約と試験を、[§3.1](#mod-progress) に進捗を置く。拡張なしの標準動作と、同じエンジン上の独自要素を使うビューの分離を維持する。

- **alpha 前**　[BX-367](18_public_api_design_2026-12-24.md#bx-367) で初回公開に必要な変更を終え、同じ候補で分割可否を判定する。[BX-342](#bx-342) で独立 CI と正式な jarJar 同梱を再確認する。
- **alpha 前（形を決める）**　[BX-373](18_public_api_design_2026-12-24.md#bx-373) で、後から互換を保って変えられない時刻・入力・例外の形を決める。動作の契約は [BX-374](18_public_api_design_2026-12-24.md#bx-374)。
- **alpha 後**　[BX-358](18_public_api_design_2026-12-24.md#bx-358) で配布済み alpha に対するバイナリ互換性とソース互換性を別々に確認して beta を出す。[旧 BX-262 の対応表](13_public_api_implementation_2026-12-21.md#legacy)

#### GA までの残作業

| 段 | 内容（残作業のみ） | 前提 | 状態 |
| :--- | :--- | :---: | :---: |
| **BX-251** | **alpha**: Central Portal への公開・GPG の署名・sources と javadoc の jar を CI から 1 回通し、`dev` → `main` の生成スクリプトで配布用の枝を作って `2.0.0-alpha.1` を出す（手順は記録 09 の「公開の手順」。Minecraft 固有のものの移動は BX-340、改名は BX-341 へ前倒しした） | BX-337〜BX-341・**[BX-342](#bx-342)**・BX-351・BX-329・**BX-359〜BX-365・[BX-373](18_public_api_design_2026-12-24.md#bx-373)・[BX-374](18_public_api_design_2026-12-24.md#bx-374)・[BX-375](18_public_api_design_2026-12-24.md#bx-375)・[BX-381](#bx-381)・[BX-382](#bx-382)**（**BX-361A〜BX-361C 必須**。既存の WPT 修正、BX-355、GA 後の BX-214G は待たない） | 準備は済み（[記録](#alpha-prep)）。送信と公開は未着手 |
| **BX-358** | **beta**　[実際に配布した alpha と次の候補の照合](18_public_api_design_2026-12-24.md#bx-358)、移行例と互換性方針の確定、beta 公開 | BX-251（alpha） | 未着手 |
| **BX-258 ④⑤** | **Wayland 仕上げと既定切替**: `fractional-scale-v1`＋`viewporter`・`text-input-v3` IME・`wl_data_device` クリップボードを実装し（`xdg_popup` は Track P へ延期）、Linux 既定 `WindowSystem` を Wayland（未対応環境は GLFW へフォールバック）へ切り替える | BX-258 ①〜③（済） | 一部済（①〜③ 済） |
| **BX-263 ②〜⑥⑧** | **WPT スプリント・安全検証**: BX-315・BX-319・BX-321 の基盤刷新上で WPT 段 1 を実測し GA 目標合格率を確定・引き上げ（②。引き上げの中身は §1.7 の系統の段 BX-343〜BX-347・BX-350・BX-348・BX-323B）、対応 CSS 一覧と既知の制限を自動生成（③⑧）、Jazzer ファズ（④）、残り資源上限と `FontSources` パス制限・`SECURITY.md` 整備（⑤⑥）。合わせて BX-216 ⑤ の MOD 実機操作を確認 | BX-331・BX-315・BX-319・BX-321 | 一部済（①⑤一部⑦ 済） |
| **BX-264** | **最終ゲート固定と v2.0.0 GA**: MOD の依存を Maven Central の公開版にする（切り出しは BX-342）、macOS 窓なし CI（BX-260 残）、バイトコード呼び出しグラフによる死蔵メソッド棚卸し、BX-331・BX-353 で条件を揃えた Chrome 比の確認（§4.6。下げる仕事は BX-355）と低性能 PC 実機試験、第三者ライセンス・最小文書・長時間安定性を満たし RC → **v2.0.0 GA** 公開 | BX-251・BX-342・BX-358・BX-258・BX-263 | 未着手 |

<a id="gates"></a>

## 4. 検証と KPI

<a id="checks"></a>

### 4.1 各段の共通判定

| 検証 | 判定方法 |
| --- | --- |
| 仕様上の期待値 | 修正前に失敗する例を固定し、位置・色・画素数・ヒット先・操作可否を独立に指定する。全面と増分の両方が同じ誤りを返す場合も検出する |
| 配置の保存 | テスト内で入力の配置対象 → 解決した包含ブロック → 対象断片 → シーンの対応を照合する。正当な列分割、非表示、窓外の省略を区別し、対象の消失・重複を 0 にする。`routeMisses` は補助指標 |
| 増分更新 | `:core:test`、`-Dverify.oracle=true`（`-P` では有効にならず、既定と CI では無効）、`FrameOracle` と部分描画・全面描画の比較。変更の往復、別履歴から同じ最終状態、スクロール・補間の中間時刻も含める |
| バックエンド | CPU・GL・Vulkan の画素と各基準画像を確認。差があれば対象、許容条件、原因を個別に記録する。未実行の環境を合格扱いにしない |
| WPT | 常時スモークに加え、対象仕様と段の合格一覧を比較。新規合格と後退を別々に確認し、相殺しない。偶然の合格を外す場合は試験と参照の画像、独立した期待値、残課題を残す |
| 性能 | `:core:costGate` と `:core:memoryAndLatencyGate` の既存上限を維持。時間の主張には同一環境の交互 A/B 中央値を使う。初回構築、定常フレーム、差分更新、保持ヒープを分ける |
| 計算量・資源 | 件数を倍増したときの訪問数、初期容量、確保バイト数を検査する。全体の組みは二次増加 0、1 件の変更は組み直す数と確保量が総数に比例しないことを見る（決定 DO）。GPU は使用中・完了待ち・再利用可能の内訳と回収後の残量を比較する |
| 境界と所有権 | 再利用の鍵・寿命・全再計算テストを §2.3 と `cross-frame-state.txt` に登録。層の依存、可変 static、削除対象、MOD 統合を確認する |
| 公開 API | [BX-262](18_public_api_design_2026-12-24.md) の契約試験、署名・依存方向・JS 対応表・2 面の分離を確認する。BX-367 は[下の記録](#candidate-results)で分割を判定する。分割後は独立 CI と jarJar、beta 前は配布済み alpha でコンパイルしたバイナリの実行と再コンパイルを別々に検証する |

<a id="candidate-results"></a>

#### BX-367　候補ごとの検証記録と再判定

**分割判定は合格（2026-12-22）。** 候補は `2.0.0-rc.9`（2026-12-22 発行、`cb4ee9e0`。回帰の元コミットも同じ）。`2.0.0-rc.8`（`ac65bcc2`）は、正しい長い値の並びで値の文法の照合がスタックをあふれさせる欠陥（CI の `7725c938` で `ValueGrammarBoundTest` が落ちた。前からある欠陥で、深さが実行時の最適化で変わるので時々だけ落ちる）で不合格。`2.0.0-rc.7`（`9d0b4185`）は BX-368 の実機の操作 で見つけた動画の止まりと音の途切れを直して置き換えた。`2.0.0-rc.5`（`5289c91d`）は BX-368 の実機の操作 で見つけた欠陥で、`2.0.0-rc.6`（`8180c850`）は MOD 単独の試験で見つけたエンジンの退行で不合格。`2.0.0-rc.1`（`49a030a8`）と `2.0.0-rc.2`（`c3f18425`）は BX-368 で見つけたエンジンの欠陥で不合格、`2.0.0-rc.3`（`4ef36192`）は BX-368A の記述子の版で、`2.0.0-rc.4`（`822e5123`）は OS と作業木で成果物のバイト列が変わる欠陥（[BX-367G の再現性](#pre-split)）で置き換えた。事前調査で同名の `bulix-core-2.0.0.jar` に `ImageSource.load` の戻り値が異なる 2 版があり、古い公開先の POM には fastutil が残っていた。既存の出力を候補に使わない。

候補ごとに下表を作り、各結果に実行日、OS、JDK、描画装置・ドライバー、コマンドまたは操作、合格・失敗・スキップ数、未実行の理由と記録先を付ける。ソースでの回帰試験には候補の元コミット、配布物を使う試験には解決した版とハッシュを対応付ける。

| 記録する単位 | 必要な証跡 | 今回の結果 |
| --- | --- | --- |
| BX-367A〜BX-367D | 修正前後の契約試験、署名レビュー、5 モジュールの境界とサービス、GL 試験の移設前後 | BX-367A（2026-12-21、Windows・Temurin 21・CPU 描画、ソースの回帰試験）: 追加 9 件を `ead50693` に当てて 9 件とも失敗、修正後は対象 4 クラス 39 件が合格（並行試験は 4 回連続で合格）。BX-367B（同じ条件）: 公開 API だけの `VideoElementPlaybackTest` 7 件を `bd299111` に当てて 5 件が失敗（`src` の変更と外して戻す 2 件は修正前も合格）、修正後は `:core:test` 全件・`costGate`・`memoryAndLatencyGate` が合格。BX-367C（同じ条件）: 先に書いた試験を修正前のコードに当てて 4 件が失敗（`SurfaceImage` の溢れ・GPU の優先度の向き・窓の系の同順・署名の表）、修正後は `:core:test` 5,098 件（スキップ 6）・`:core-lwjgl`・`:core-vulkan`・`:core-desktop`・`:mod:test` 424 件・`costGate`・`memoryAndLatencyGate` が合格。署名の表の差分は人が確認した（[記録](18_public_api_design_2026-12-24.md#bx-367-3)）。候補の上での再実行は BX-367F。BX-367D は記述子の変異 3 つで 5 件失敗、GL 259 件は移設前後で一致（[記録](18_public_api_design_2026-12-24.md#bx-367-4)）。候補に対する共通回帰は BX-367G で確認 |
| BX-367E | 単独環境と jarJar 試作の起動・描画、確認用画面 | 2026-12-21、Windows・Temurin 21、ソース（a2498012 の上の作業ツリー）、エンジンは build/repo の 2.0.0（候補でない）。`scripts/mod-standalone.sh` でチェックアウトの外（空の置き場所と MOD の写し）に組み、MOD の試験 432 件（スキップ 0）・`runGameTestServer` 6 件・`runPackagedGameTestServer` 6 件が合格。配布 JAR の起動ではエンジンが `mods/…/META-INF/jarjar/bulix-core-2.0.0.jar` から載ることをログで確認。修正前は配布 JAR と開発起動の専用サーバーが `FindException: org.lwjgl.glfw`（`JpmsDescriptorTest` の追加 2 件も失敗）。クライアントは開発起動と `runPackagedClient` の両方で showcase を GL で描画（PrintWindow の撮影、窓の外は触れない）。コンテナ・ゴーストアイテムの見本と IME の手順は未作成（BX-368 の準備）。試作の結果で候補の合格に数えない |
| BX-367F エンジン候補 | 版・コミット・公開先・5 座標、JAR・POM・Gradle Module Metadata の SHA-256、解決結果 | `2.0.0-rc.1`、`49a030a89dfef3737ceaabfe9b683b4835ec138c`（作業木は綺麗）。`scripts/publish-candidate.sh` が 5 モジュールを `--no-build-cache` でクリーンビルドし、空の `build/candidates/2.0.0-rc.1/repo` へ 1 度だけ発行。25 ファイル（JAR・ソース・Javadoc・POM・GMM）の SHA-256 は同じ場所の `manifest.tsv`。JAR は core `776794d4…`（5,181,771 B）・gl `b32e03e5…`・lwjgl `915c3150…`・vulkan `ada8e515…`・desktop `70e0826f…`。検査（旧名・試験の資料・GraalJS・fastutil・重複・記述子・POM と GMM の依存と版・jdeps の参照）の問題 0。外部利用例と BX-361C はこの置き場所から POM と JAR だけで解いた |
| BX-367F 外部利用例 | Java 21・25 × クラスパス・モジュールパス、実窓と窓なし、装置発見・資源・入力・終了、fastutil と容量、BX-361C 全件、配布物検査 | 2026-12-21、Windows 11・Temurin 21.0.12・25・RTX 3070 Ti。窓なし 6 通り（21 の core・core＋gl＋lwjgl、25 の core＋gl＋vulkan＋desktop × 両方式）の全項目が合格（GL のテクスチャ・Vulkan の画像を描画、装置の無い構成の発見は空、資源の既定はクラスパスだけ・明示の口は両方式）。実窓 4 通り（GLFW・Win32 × 両方式）は初回表示・クリック・更新・終了に合格。ただし候補での 1 回目に GLFW・クラスパスがクリック 5 回とも届かず失敗し、続く 23 回（20 回は出来事の診断つき）は全て 1 回目で合格して再現しなかった（原因不明。次は診断の印で切り分ける）。fastutil は jdeps・POM・GMM で 0、`bulix-core`＋POM の依存は 5,560,287 B（5.30 MiB）。BX-361C は候補の上で 7 / 7（欠落・失敗・画像不一致・未実行・時間切れ 0）。GraalJS は候補の JAR・POM・GMM に無い |
| BX-367F 再判定（rc.2・rc.3） | BX-368 のエンジン修正で出し直した候補の発行・外部利用例・実窓・BX-361C | 2026-12-21、同じ機械。`2.0.0-rc.2`（`c3f18425`。core `51ee98d3…` 5,181,711 B）と `2.0.0-rc.3`（`4ef36192`。core `28b91136…` 5,184,260 B）を空の置き場所へ発行し、どちらも検査の問題 0・外部利用例 6 通り・実窓 4 通り（クリックは全て 1 回目）・BX-361C 7 / 7 が合格。gl・lwjgl・vulkan・desktop の JAR は rc.1 とバイト一致 |
| BX-368 候補 rc.4 | 発行・検査（記述子の名前と版を含む）・外部利用例・実窓・BX-361C | 2026-12-22、Windows 11・Temurin 21・25・RTX 3070 Ti。`822e5123`（作業木は綺麗）から `bash scripts/publish-candidate.sh 2.0.0-rc.4`。検査の問題 0。core `75b1566c…`（5,184,269 B）・gl `eb320bdb…`・lwjgl `2c252ee2…`・vulkan `c78b835d…`・desktop `61e67c93…`（記述子の版で 5 本とも rc.3 から変わった）。窓なし 6 通り・実窓 4 通り・BX-361C 7 / 7 が合格。実窓の Win32・クラスパスは 3 回目のクリックで届いた（1・2 回目は `pointerover` まで。運転器の再試行の範囲。他の 3 通りは 1 回目） |
| BX-368 候補 rc.5 | 発行・検査（記述子・改行・告知を含む）・外部利用例・実窓・BX-361C・OS をまたぐ再現 | 2026-12-22、Windows 11・Temurin 21.0.12.1・25.0.5・RTX 3070 Ti。`5289c91d`（作業木は綺麗）から `bash scripts/publish-candidate.sh 2.0.0-rc.5`。検査の問題 0。core `dec3f05d…`（5,183,638 B）・gl `a6647118…`・lwjgl `68198933…`・vulkan `f9fdfb6d…`・desktop `405437ac…`。窓なし 6 通り・実窓 4 通り（4 通りとも 1 回目のクリック）・BX-361C 7 / 7 が合格。WSL（Ubuntu）で同じコミットを `core.autocrlf=false` の LF の写しにし、同じ JDK で組んだ 25 ファイルが manifest と全て一致した |
| BX-368 候補 rc.8 | 同上 | 2026-12-22、同じ機械と JDK。`ac65bcc2`（作業木は綺麗）から `bash scripts/publish-candidate.sh 2.0.0-rc.8`。検査の問題 0。core `fa05c4d9…`（5,194,467 B）・gl `662febf0…`・lwjgl `a95eb4b5…`・vulkan `257d5949…`・desktop `eca199ab…`。窓なし 6 通り・実窓 4 通り（4 通りとも 1 回目のクリック。Linux の全件と同時に回した 1 回目は 1 通り目でクリックが届かず、空いた状態の rc.7 でも 2 通りで同じ失敗が出たので、確認用のスクリプトの揺れと判断した）・BX-361C 7 / 7 が合格。WSL の組み直し 25 ファイルが manifest と全て一致。公開の面は `View#stepMedia` が 1 つ増えた |
| BX-368 候補 rc.7（置き換え済み） | 同上 | 2026-12-22、同じ機械と JDK。`9d0b4185`（作業木は綺麗）から `bash scripts/publish-candidate.sh 2.0.0-rc.7`。検査の問題 0。core `a7c075c7…`（5,190,701 B）・gl `1e9e8bb8…`・lwjgl `834bd354…`・vulkan `27902404…`・desktop `a0722e60…`。窓なし 6 通り・実窓 4 通り（4 通りとも 1 回目のクリック）・BX-361C 7 / 7 が合格。WSL の LF の写しから同じ JDK で組んだ 25 ファイルが manifest と全て一致した。rc.6 も同じ項目に合格したが、MOD 単独の試験が 503 件中 3 件落ちて不合格 |
| BX-368 MOD 候補 | MOD の版・コミット・JAR の SHA-256、内包した 3 JAR とエンジン候補の一致、サービス登録・単独全件・開発用サンプル | rc.9・MOD `594609f8` と同じ中身（2026-12-22。今の候補）: 候補の 9 ファイルを照合して試験 507 件（スキップ 0）が合格。`enderframelib-2.0.0.jar` 5,845,355 B `16792ad1…`、内包した core `f7978b9c…`・gl `0342ae1b…`・lwjgl `57249fec…` は候補と一致し、配布起動の `mods/` の JAR も同じ SHA。rc.8・MOD `594609f8`（2026-12-22）: 候補の 9 ファイルを照合して試験 507 件（スキップ 0）が合格。`enderframelib-2.0.0.jar` 5,843,388 B `6b1adbf4…`、内包した 3 JAR は候補と一致し、配布起動の `mods/` の JAR も同じ SHA。その前の MOD（`ac65bcc2`）の試験 506 件（スキップ 0）が合格。`enderframelib-2.0.0.jar` 5,843,384 B `dc8f923b…`、内包した core `fa05c4d9…`・gl `662febf0…`・lwjgl `a95eb4b5…` は候補と一致。rc.7（2026-12-22、Windows 11・Temurin 21）: `EFL_BULIX_CANDIDATE=2.0.0-rc.7 bash scripts/mod-standalone.sh` が 9 ファイルを `manifest.tsv` と照合して写し、MOD（`9d0b4185`）の試験 503 件（スキップ 0）が合格。`enderframelib-2.0.0.jar` 5,837,279 B `e1ac83d0…`（V-4 の修正の後は 504 件・GameTest 6＋6、5,837,435 B `721dc3e9…`）、内包した core `a7c075c7…`・gl `1e9e8bb8…`・lwjgl `834bd354…` は候補と一致。以前の候補: rc.6 で 503 件中 3 件が失敗、rc.5 で 476 件（`2d2cdccb…`）、rc.4 で 475 件（`3f6f0a91…`。Linux の組みと違うバイト列）、rc.3 で 442 件、rc.2 で 441 件（実機の欠陥で不合格） |
| BX-368 サーバー | `runGameTestServer` の実行結果 | rc.9: 6 / 6＋配布 JAR 6 / 6（両方のログで 3 成果物が `2.0.0-rc.9`）。rc.8（MOD `ac65bcc2`・`594609f8` とも）: `runGameTestServer` 6 / 6、配布 JAR の `runPackagedGameTestServer` 6 / 6（両方で `Bulix engine loaded: bulix-core 2.0.0-rc.8, bulix-gl 2.0.0-rc.8, bulix-lwjgl 2.0.0-rc.8`）。rc.3〜rc.5・rc.7 も 6 / 6＋6 / 6 |
| BX-368 起動 （Gradle） | 候補を指定した開発起動・配布起動の解決元、内包版、配布 JAR のハッシュ | rc.5（2026-12-22、Windows 11・RTX 3070 Ti）。リポジトリの `mod/`（CRLF の作業木）で `-Pbulix.repo=build/candidates/2.0.0-rc.5/repo -Pbulix_version=2.0.0-rc.5`。開発起動（`runClient`）の追加のクラスパスは候補の置き場所の 3 JAR を直接指し（Gradle の写しやローカル Maven を経ない）、`Bulix engine loaded: … 2.0.0-rc.5`。配布起動（`runPackagedClient`）は NeoForge が `mods/` の配布 JAR（`2d2cdccb…`。単独の組みと同じ）だけを MOD として読み、エンジンはその内包から載る（起動の `-cp` には候補の 3 JAR も並ぶが NeoForge は読まない。配布の GameTest は内包からの読み込みをログで確認済み）。利用者が IntelliJ の Gradle タスクの構成で開発・配布の両方を起動し、どちらも `2.0.0-rc.5` を読んだ（2026-12-22 04:16）。世界 efcheck の世界の面と GUI の showcase を描画（PrintWindow）。IntelliJ の Gradle タスクの構成からの起動も確認済み（BX-368 の起動の確認 は完了）。rc.8・rc.9 の配布起動も、ログの版と JAR の SHA を確かめた（[BX-368 の実機の操作](#pre-split)） |
| BX-368 クライアント | [BX-365C〜BX-365F・BX-366 の各操作](18_public_api_design_2026-12-24.md#bx-367-7)の画面・入力・期待値・観測結果。配布 JAR と開発起動を区別する | 2026-12-21、RTX 3070 Ti、撮影は PrintWindow・入力は窓への PostMessage。開発起動（`-PefJei runClient`。rc.2）: コンテナの品物の移動、JEI のゴーストを選別の枠へ、R・U、IME の欄へ確定済みの日本語、入力中の E は文字、外で E を押すと閉じて中身が返る。配布 JAR（rc.2）: showcase のチェック・ラジオ、品物・ブロック・数・流体・mc-entity・頭・効果、mc-scene のドラッグ回転、HUD の変数の更新と解除、世界の面、`/ef item give`、デスクトップの窓のドラッグ、外部メディアの既定は黒、許すと Drive と CDN の動画・画像が再生。遠くの GIF が「再生できない」→ rc.3 で動くのを確認。内側のスクロール領域の PageDown は BX-365C の制限どおり効かない |
| BX-368 未実行 | 人の手でしか確かめられない操作 | rc.8 の結果と回していない項目は [BX-368 の実機の操作の 08:41 の記録](#pre-split)。以下は rc.2〜rc.3 の時点: IME の実変換、音（位置・2D・画面外から戻った時の音ずれ。音を聞けない）、YouTube（yt-dlp の同意。黒のまま）、Shift＋クリックとホイール（PostMessage では Shift もホイールも画面に届かず、素のインベントリも同じ。ホイールの経路は `PageWheelScrollTest`）、ツールチップ・`onWebDrop`、BX-365E、BX-366B Canvas、同じ URL の 2 画面、BX-366D。手順は `mod/docs/TEST_SPEC_*.html` |
| BX-368A 連携 | 動画・終了・同梱版の試験（修正前に落ちることを確認）、MOD 単独の全件と開発・配布の GameTest | 2026-12-22、Windows 11・Temurin 21。エンジンは作業ツリー（記述子に版を足した 2.0.0。候補でない）。`bash scripts/mod-standalone.sh`: MOD 475 件合格、`runGameTestServer` 6 / 6、`runPackagedGameTestServer` 6 / 6（両方で `EngineVersions` が 3 成果物の版 2.0.0 を記述子から読んだ）。`EFL_BULIX_CANDIDATE=2.0.0-rc.3` でも 475 件・6 / 6＋6 / 6（NeoForge が範囲 `[2.0.0-rc.3]` を受けた。rc.3 の JAR は版を持たないので照合は「版なし」と記録して通す）。エンジンが変わったので BX-368 の候補の確定 で rc.4 を出し直して再判定する |
| BX-367G 共通回帰 | §4.1、Linux Full、WPT の合格一覧と後退数、CPU・GL・Vulkan、性能・メモリ上限 | rc.9（2026-12-22、元コミット `cb4ee9e0`）。Windows: core 4,882（スキップ 6）・core-gl 261・core-vulkan 111（スキップ 1）・core-desktop 101（スキップ 19）・core-lwjgl 3（コミットの直前の同じソース）、`costGate`、`memoryAndLatencyGate`（`multicol-400:text` は 0.161x）が合格。`:core:wptTiers` は Windows で 3 一覧とも後退 0・新規 0、Linux で回帰 0（書体で合わない 67 本は明示）。WSL の組み直しは 25 / 25 一致。`ci-linux.ps1 -Full`: エンジン 5,258（スキップ 285）・MOD 507・Wayland・`wptJsSmoke`・`costGate`・`memoryAndLatencyGate`（0.168x）・GameTest 6＋6 が合格。`-Dverify.oracle=true` で `MutationScenario` を使う試験 257 件（`cd03979e`。エンジンは同じ）が合格。rc.8（2026-12-22、元コミット `ac65bcc2`）。Windows（同じ機械）: core 4,881（スキップ 6）・core-gl 261・core-vulkan 111（スキップ 1）・core-desktop 101（スキップ 19）・core-lwjgl 3（コミットの直前の同じソース）、`costGate`、`memoryAndLatencyGate`（`multicol-400:text` は 0.161x）が合格。`:core:wptTiers` は 3 一覧とも後退 0・新規 0。WSL の `ci-linux.ps1 -Full`（`f7dc1f42`。試験だけの変更で、組み直した 25 ファイルは rc.8 と一致）: エンジン 5,257（スキップ 285）・MOD 506・Wayland・`wptJsSmoke`・`costGate`・`memoryAndLatencyGate`・GameTest 6＋6 が合格。`multicol-400:text` は 0.243x で上限 0.250x に近い（1 回前は 0.156x。実行ごとに揺れる）。1 回目の全件は、足した試験が裏で閉じる復号の流れを待たずに 1 件落ちたので試験を直した。 rc.7（元コミット `9d0b4185`）: Windows 11・Temurin 21・RTX 3070 Ti: core 4,875（スキップ 6）・core-gl 261・core-vulkan 111（スキップ 1）・core-desktop 101（スキップ 19）・core-lwjgl 3（コミットの直前の同じソース）、`costGate` 62 場面、`memoryAndLatencyGate`（`ab-inc-vs-full:multicol-400:text` は 0.128x）が合格。`:core:wptTiers` は 3 一覧とも後退 0・新規 0。WSL の `ci-linux.ps1 -Full`: エンジン 5,251（スキップ 285）・MOD 503・Wayland・`wptJsSmoke`・`costGate`・GameTest 6＋6 が合格。候補を渡した MOD 単独も GameTest 6＋6、MOD JAR は Windows と同じ `e1ac83d0…`。`memoryAndLatencyGate` は 1 回目に `multicol-400:text` が 0.262x（上限 0.250x）で落ちた。`77a458ed` との交互 5 回は 0.159〜0.221x と 0.160〜0.218x で差が無く、単独の全体の測り直しは 0.164x で合格。 rc.5 以前の結果は旧記録 |
| BX-367G 判定 | 全必須項目の合格、候補の同一性、未実行項目と理由 | **合格（rc.9）**。rc.8 は CI の `7725c938` の失敗（エンジンの欠陥）で不合格。rc.9 は手元の自動の項目・OS をまたぐ再現・BX-368 の実機の操作 が合格（人の手だけの項目は以前の版の合格を引き継ぐ。[記録](#pre-split)）。rc.9 を含む `cd03979e` の CI は全ての手順が合格（core・GL・JPMS・Wayland・JS WPT・`costGate`・ヒープ・MOD 単独。Vulkan と時間の上限は CI に無く、手元の結果による）。Wayland・macOS の実窓と OS からの実ドロップはこの機械で回せない（[持ち越した確認](#pre-split)） |

<a id="rc10-results"></a>

**rc.10 の取り直し（2026-12-23、`3df0525e1`、Windows 11・Temurin 21・25・RTX 3070 Ti）**　公開 API を変えた BX-373・BX-374 と BX-372 を含む。

| 項目 | 結果 |
| --- | --- |
| 発行と配布物 | `publish-candidate.sh` の検査の問題 0、窓なしの外部利用例 6 通り、WPT の JS 7 / 7。core `5b8e6e52…`（5,256,349 B）・gl `c91757ff…`・lwjgl `0a6f69f1…` |
| 実窓 | GLFW（Java 21）と Win32（Java 25）× 両方式の 4 通り。全て 1 回目のクリック |
| 公開 | Release `v2.0.0-rc.10`（プレリリース）に 9 ファイルと `manifest.tsv`。JAR の NOTICE は旧い名前のまま（[その後 `dev` で直した](#alpha-prep)） |
| MOD（`84c1d614`） | 公開先から取った 9 ファイルを照合し、516 件（スキップ 0）・GameTest 6 / 6＋配布 JAR 6 / 6。CI も成功 |
| 共通回帰 | 手元の Windows の全件は、型の形を変えた影響で落ちた試験 2 件（`PlatformContractTest`・`JpmsDescriptorTest`）を直して取り直した。CI（`3df0525e1`）の Windows は core 4,959・desktop 70、失敗 0。Linux Full 5,467・失敗 0、`costGate`・`memoryAndLatencyGate`（両 OS）。独立照合つきの変異の試験 115 件。WPT の段の全件は Windows で後退 0、Linux で回帰 0 |
| OS をまたぐ組み直し | WSL の JDK が 21.0.13・25.0.5.1 で候補（21.0.12.1・25.0.5）と違うため、25 ファイル中 12 がバイト一致。残る 13 の差は、JDK の版が入る `module-info.class`・javadoc の付属の JS と、それを含む JAR のハッシュを書く `.module` だけ |
| 実機（配布 JAR。機械での操作、音量 0、世界は複製） | 日本語の入力・途中への挿入・Home・End・Delete・ドラッグで選んで置き換え・チェックとラジオ、D-1・D-3・E-1・E-2（a）・E-3・E-4・G-1・V-5（入れた側）・L-1〜L-4、世界の面と動画の繰り返しが期待どおり。ERROR・例外 0 件。C-4 のホイールは利用者が動くことを確かめた（窓への通知では届かない） |
| rc.10 で回していない（以前の版の合格を引き継ぐ。利用者の判断、2026-12-23） | 音を耳で聞く確認（V-1〜V-3・V-7・V-8）、IME の変換（C-2）、Shift を押しながらの選択、V-5 の切った側、YouTube（V-6。同意が要る）、E-2（b）、開発起動の項目（C-1・C-3・D-2・G-2・V-4）、PageDown（C-5） |

<a id="split-rehearsal"></a>

#### 分割予行（2026-12-22、判定対象外）

Windows・Java 21・Gradle 9.9.3。分割前の `41bd22fd` から MOD を除いたエンジンと `HEAD:mod` を別々に展開し、オフライン・ビルドキャッシュ無効で実行した。

| 対象 | 結果 |
| --- | --- |
| エンジン候補 | rc.3 の 25 ファイルが manifest のサイズ・SHA-256 と一致。通常版の手元の MOD も内包 3 本のバイト列は一致したが、記録した版と許容範囲が違う |
| MOD | 候補 repo と版を指定した `build` で 444 / 444（開発用の手動確認見本 2 件を含む）。内部参照 0、内包 3 本が候補と一致。MOD JAR の SHA-256 は `cfa0645541412d140c4eae27043eda24a21d4a9811b9e0b691243a4c2f31b582`。既存の 442 件の記録とは別。GameTest・実機は未実施 |
| エンジン抜粋 | `ModIsolationTest`・`DocConsistencyTest`・`EngineNameRatchetTest` の 15 件中 2 件が失敗。MOD の設定ファイル要求と、当時の 7 文書の相対リンク 42 件。全件・Linux Full・性能測定は未実施 |

**資料整理後の確認**　同日、旧調査 2 件の削除後に MOD への相対リンクを再集計した。残りは 16 箇所（ルート README 13、docs の目次 2、ARCHITECTURE 1）。現行の一体構成では上記 15 件と MOD の文書検査 1 件に合格した。分割後の再試験は BX-342D で行う。

**変更時の扱い**

- エンジンの版・成果物・依存メタデータを差し替えたら新しい固有版を発行し、元コミットの回帰試験を含めて BX-367 全体を再判定する。古い版の結果は旧記録に残す。
- MOD だけを変更した場合は 5 成果物と依存の同一性を照合し、MOD の識別情報を更新する。MOD 単独の組み立て、同梱・全件・開発用サンプル・GameTest、影響する実機操作と共通 CI を再実行する。エンジン単独の結果を引き継ぐ場合は根拠を記す。
- 試験環境や試験手順を変更したら対象の結果を取り直す。判定対象の未実行、版の不一致、説明のない試験の欠落があれば保留する。全条件がそろったら [§3.1](#mod-progress) と本欄を更新し、[BX-342](#bx-342) へ進む。

### 4.2 大量の OOF に対する確保量（BX-313B）

共通の `position:relative` の下に兄弟を並べ、各兄弟に 2×2 の青い `absolute` を 1 個置いた。400×300、dpr 1、CPU。ホスト・描画器の生成から初回描画まで、`ThreadMXBean` で呼び出しスレッドの累積確保量を測った。単位は 10⁶ バイト。

| 兄弟数 | opacity 1 | opacity .5 | 差 |
| ---: | ---: | ---: | ---: |
| 500 | 9.23 MB | 11.87 MB | +2.64 MB |
| 1,000 | 17.53 MB | 24.33 MB | +6.80 MB |
| 2,000 | 34.42 MB | 55.02 MB | +20.60 MB |
| 4,000 | 67.98 MB | 140.74 MB | +72.76 MB |

**再実行**　`CompareRunMain audit`（`AuditLoads`。BX-331）。2026-12-13 の開発機の値は opacity 1 / .5 で 500: 12.3 / 15.3 MB、1,000: 23.2 / 29.9 MB、2,000: 43.0 / 63.9 MB、4,000: 81.3 / 154.4 MB。

初回構築全体の参考値であり、差には効果の処理も含まれる。保持ヒープや毎フレームの確保上限とは別に扱う。

**BX-313B 後（2026-12-13）**　同じ負荷を新旧交互に 2 回ずつ（値は実行ごとに 1% 以内）。opacity 1 / .5 で 500: 12.2 / 14.6 MB（前 12.3 / 15.4）、1,000: 23.2 / 26.6 MB（前 23.5 / 30.0）、2,000: 44.6 / 50.2 MB（前 44.9 / 65.1）、4,000: 82.8 / 95.3 MB（前 83.7 / 156.3）。差は +2.4 / +3.4 / +5.6 / +12.5 MB で兄弟数に比例する（前は +3.1 / +6.5 / +20.2 / +72.6 MB）。比べた回数と確保した要素枠は `OofRouteCostTest` が子 1 個あたり 16 以下に固定する。`costGate` の `oof-siblings-1000 resizeexact`（兄弟の半分が不透明度 .5）は 9.31 MB / フレーム（修正前 10.78 MB）。

**シーンの組み立て（`paint-tree` の段）**　幅 380 / 390px の往復、20 フレームの p50。新旧の交互 3 回の中央値（`-Denderframe.threads=1`）。

| 兄弟数 | 経路なし（opacity 1） | 各兄弟が主（opacity .5） | 1 つの主の下の兄弟（opacity 1 / .5） |
| ---: | ---: | ---: | ---: |
| 1,000 | 9.97 → 3.12 ms | 9.14 → 4.56 ms・確保 12.71 → 9.11 MB | 7.14 → 4.41 / 10.79 → 3.43 ms |
| 2,000 | 47.45 → 12.01 ms | 23.65 → 15.14 ms・確保 33.55 → 18.52 MB | 29.88 → 7.60 / 45.61 → 10.62 ms |
| 4,000 | 267.38 → 22.07 ms | 70.83 → 28.57 ms・確保 98.35 → 37.04 MB | 125.58 → 15.21 / 267.24 → 23.53 ms |

<a id="wpt-gates"></a>

### 4.3 WPT の基準

**JS を実行する試験は別集計。** alpha 前の [BX-361C](18_public_api_design_2026-12-24.md#bx-361c) は公開 API で原文を実行できることを固定した少数の例で確認し、GA 後の [BX-214G](17_feature_plan_2026-12-24.md#bx-214g) で対象を広げる。実行した版、対象、サブテストと画像比較の成否、未実行・タイムアウトを専用の結果に残す。下表の分母・合格一覧、JS 未実行の一致、JUnit 移植分とは合算しない。

| JS を実行する試験（`:core:wptJsSmoke`。一覧 `scripts/wpt-js/src/main/resources/wpt-js/selection.tsv`） | 結果 |
| --- | --- |
| [BX-361C](18_public_api_design_2026-12-24.md#bx-361c) の固定例（WPT `76f161b`） | [現行一覧](../../../scripts/wpt-js/src/main/resources/wpt-js/selection.tsv)は同期 DOM 3・非同期 1・CSSOM 2・動的 reftest 1 の計 7 本。BX-361C 当初の[5 本の結果](13_public_api_implementation_2026-12-21.md#bx-361c)に続き、BX-361D・BX-361F で追加し、[統合時に 7 / 7](13_public_api_implementation_2026-12-21.md#bx-361f)。BX-367F の候補 `2.0.0-rc.1` の JAR の上で 7 / 7（2026-12-21。実行器は公開物だけを読む `scripts/wpt-js`） |

[summary.tsv](../../../core/src/test/resources/wpt/tiers/summary.tsv) の真合格を使用する。JS 未実行の一致、crashtest、疑いのある結果は別集計。構文テストには別の分母がある。**主の指標は、合格に数えられる種類（reftest・layout・parsing）だけを分母にした率**にする: 段 1 の 21,018 件には数えない script 2,122・reftest-script 2,553・crashtest 589 が入り、全件を分母にすると全部直しても 75.0% が上限になる（2026-12-15）。全件の率も比較のために残す。

| 区分 | 合格 / 分母 | 判定 |
| --- | --- | --- |
| 段 1（数えられる種類） | **12,316 / 15,754（78.2%）** | reftest 11,594 / 14,224・layout 421 / 902・parsing 301 / 628。GA の目標は BX-263 ② で、GA 後の目標 90% 以上もこの分母で判定する。JS を実行する結果は上記の別集計に従う |
| 段 1（全件） | **12,316 / 21,018（58.6%）** | BX-361H で要素の言語が書体の候補と `locl` へ届くようになり、走らせ手〈`WptTierRun`〉の文書の既定の言語を WPT の走らせ手と同じ英語にした: +148（新しい合格 189・落ちた 46〈全て書体の偶然の合格。うち 17 本は Linux の一覧 `platform-linux.txt` で既に落ちる〉。日本語の Windows で `lang` の無い参照だけが日本語の字形になって `lang="en"` の試験と食い違った 39 本が解消）。BX-361D の `dir=auto` と動的なシートで +6（css-text の `text-align` 6）。BX-345 ①〜⑰ で +874（11,288 → 12,162）・後退 0。その前の BX-344 で +302、BX-353 の空白の扱いで +39、BX-356 で +20 ほか。偶然の合格の入れ替わりは BX-345 の表の下の 3 本。`<script>` の印の増減は数えない。段ごとの内訳は [増減の内訳](12_implementation_notes_2026-12-17.md#plan-history) |
| 段 2 | **1,075 / 3,414**（数えられる種類では 1,075 / 2,001・53.7%） | BX-361H の既定の言語の英語化で −5（書体の偶然の合格）。BX-364B で +2（css-logical の `border-block-style-invalid`・`border-inline-style-invalid`。border の辺の style の文法）。BX-345 で +1（① css-ruby +1・③ css-text-decor +1・⑦ `contain-size-011` の偶然の合格の入れ替わり −1）。その前の BX-344 で +6、BX-356 で css-contain +3・css-text-decor −3（波線の mismatch の偶然の合格）。内訳は [増減の内訳](12_implementation_notes_2026-12-17.md#plan-history) |
| 構文・算出値 | 6,537 / 10,637 | `WptParsingRatchetTest` の記録。BX-364B で border の辺の style に `<line-style>` の文法を足して +4。BX-345 ⑰ の `word-wrap` で +9、② の `line-break` で +15。BX-344 で +16（`height`・`min-height`・`max-height`・`block-size` の内在のキーワードを算出値に残した）。BX-323B ② の `image-orientation` で +16。BX-313A で `order-computed` +2（2^24 を超える整数）。文法は全てのプロパティ（315。⑰ で `word-wrap` を足した）を維持 |
| スモーク | 833 件・42 仕様 | 2026-12-16 に選び直した（BX-323B ② で組の `clip-path-shape-002` の偶然の一致が外れたため。一覧の育った分で 756 → 833）。Linux を含む CI で継続 |
| 夜間の全件 | 一覧と比べた後退 0（Linux の書体で合わない 67 本は `platform-linux.txt` に明示） | BX-351（2026-12-15）。`full-tests.yml` の `wpt`（容器 `ubuntu:24.04`・書体 4 包み）が `scripts/wpt-nightly.sh` で毎晩。直前の HEAD でなく一覧と比べる。足した日から `gradlew` の実行権が無く、始まる前に止まっていたのを `fdfc3beb` で直した（WSL で回帰 0。GitHub での成功は push の後の夜間で確かめる） |

BX-313 ① で `clip-opacity-out-of-flow` と `clip-path-blending-offset` が改善した。`mix-blend-mode-root-element-group` は参照側の修正で従来の偶然の一致が外れ、BX-313C ② で試験側の深い OOF の順序を直して合格した（試験と参照を別々に期待色で検査。`OofPaintOrderTest`）。

| 主な対象 | 集計 |
| --- | --- |
| 段 1・配置とテキスト | CSS2 5,115/6,133、css-pseudo 66/230、css-lists 68/166、css-position 63/329、css-writing-modes 767/1,210、css-text 922/1,476、css-grid 877/1,468、css-flexbox 865/1,315、css-overflow 116/447、css-tables 128/297、css-sizing 329/634、selectors 161/770 |
| 段 1・描画 | compositing 36/67、css-backgrounds 298/490、css-borders 134/274、css-images 216/384、css-masking 293/505、css-transforms 519/915、filter-effects 169/372 |
| 段 2 | css-break 336/667、css-multicol 328/608、css-anchor-position 29/441、css-will-change 42/53、css-logical 45/89 |

<a id="structure-kpi"></a>

### 4.4 構造・性能の基準

各段の測定対象と時点を明記する。過去の条件と内訳は [記録 11](11_rearchitecture_plan_audit_2026-12-13.md) と [記録 12](12_implementation_notes_2026-12-17.md#kpi) を参照。

| 軸 | 指標 | 記録値 | 目標 |
| --- | --- | --- | --- |
| 拡張性 | CSS 追加 / 視覚機能追加 / 標準の要素の追加・修正の手編集 | 宣言 1 ファイル（新列挙なら 2）と Gradle 自動生成 / 視覚機能 8〜12 ファイル / 要素: 既存の部品を使う要素は定義 1 ファイル（`StandardElements`）と `ua.css`（`meter` で確かめた。2026-12-14・BX-323C ②。前は `progress` 9・`select` 14 ファイル）。部品の見た目の修正は部品の関数 1 ファイル、新しい部品は部品の列挙・関数・`BoxItemPainter` の分けの 3 か所を足す | 宣言元を維持 / 視覚機能 4 ファイル以内 / 要素は定義 1 ファイルと `ua.css`（BX-323C） |
| 構造 | 描画命令の部品の種類 / 要素の性質の判定元 | **0**（2026-12-14・BX-323C ②。前は `ElementType` の 10 種 `INPUT`〜`A`）/ **1**（要素定義の登録表 `ElementRegistry`。2026-12-14・BX-323C ①。前は `ElementTraits`・`BoxRole`・`ReplacedElements`・`ReplacedInput` の 4 か所） | 0 / 1（要素定義の登録表。BX-323C） |
| CSS | スタイル 7 群の文字列欄 / 数式 / 単位表 | BX-310 ① で 72/208、`CssMath` と `CssUnits` が各 1 | 複合値を型付き化し、数式・単位の決定元を維持 |
| 境界 | `css-parse` / `dom-tag` | **レイアウト・描画とも 0 / 0**（2026-12-17・BX-329 ③。前は描画の `BoxAnimation` のキーフレームの 5）。別集計の `css-helper` も **0**（前は `BoxAnimation` 4・`MotionCurve` 2・`OpList` 1。キーフレームの段と緩急を型付きにした） | 0 を維持 |
| 構造 | 保持プロトコル / 補間の所有者 | **1**（2026-12-14・BX-313F。前は 2）/ **1**（2026-12-17・BX-329 ⑦。前は 2。始動判定と混色・時間の規則は ①② で 1 か所〈`MotionParityTest` の差 7 → 0〉、③ の 1 で論理の側は不変の表 `MotionTable`、⑦ で描画の側のチャネルの曲線も書き手 `StyleAnimator` が同じ始動の時点に作って同じ表に載せ、2 本目の持ち手 `StyleMotion`・`StyleMotionLog` を消した） | 達成（BX-321 の完了条件の 1 つ） |
| 構造 | 縦書きの旧経路 / 後処理の段組切り出し / レイアウトの DOM 直接参照 | BX-319 完了時に各 0 | 0 を維持。寸法と基準線の式は `BoxSizing` と `Baselines` に集約 |
| 境界 | 描画の側からの生きた DOM の読み書き（番号・鍵を含む） | **0**（BX-323D。描画とレイアウトのクラスが参照する DOM の型のメンバーは 0。番人 `dom-read` から節の同一性の札の例外を外した。以前は `SceneLayer#key`・`HtmlNode#paintHandle` ほかを番人が見逃していた） | 0 |
| 操作 | 順序・精度・保持の履歴依存・ビュー混入 | Top Layer の順序と整数の精度は BX-313A で不一致 0（`TopLayerOrderTest`・`CssIntegerPrecisionTest`）。描画・当たり判定・ホイールの順と切り抜きは BX-313D で不一致 0（`SharedHitOrderTest`。4 文書の全点で画素の色と当たった箱が一致）。保持の拒否の履歴依存は BX-313E で 0（透明 → 不透明・逆向き・別文書・同じ鍵で変形・倍率・不透明度 0 の 11 例。CPU・GL・Vulkan で保持の採否が入力どおり、毎フレーム全面描画と画素一致）。ビュー混入は BX-337 で不一致 0（`SurfaceContextIsolationTest`。2 面 × 6 フレーム × 4 通りの全画素・翻訳・文字の幅） | 不一致 0 を維持 |
| 起床 | 静止後の照会の真・照会による仕事・知らせ（100 回） | BX-338 で呼び手・ワーカーとも 0 / 0 / 0（前はワーカーで真 100 回。`IdleWakeTest`・`AuditLoads`）。窓は静止中 1 秒ごとにしか起きず、論理のスレッドに仕事を入れない（前は 8 ms ごと）。動画・GIF のある頁から移った後・一時停止・終わった動画・止まった GIF の 100 回の照会で起床・描き直し 0、閉じない復号器 0（BX-351。前は 100 / 100・1。`MediaLifetimeTest`） | 0 を維持 |
| 購読 | 子の切替で購読が増加 | BX-337 で 100 回後と 1 回後が同数・閉じると 0（`SubscriptionLifetimeTest`）。1 回の変更で画面に無いページの導出を計算し直す回数 0（前は 100 回切り替えた後に 35） | 同数を維持 |
| **性能** | BX-293 CPU 描画器（`showcase` 900×600・`backdrop-filter` 込） | 実時間 **`13.7 ms`**（約 73 fps）・1 スレッド CPU `55.6 ms`・確保 `0.35 MB`・保持ヒープ差 `+2.9 MB` | 実時間 `≤ 15 ms`・確保 `< 1 MB`・ヒープ差 `≤ 6 MB` 維持（非退行） |
| **性能** | BX-293 GPU 重い動く層（GL 実時間 / GPU 時間） | **`0.109 ms`** / `0.106 ms` | BX-321 以降も非退行維持 |
| **計算量** | 1 件の文字の変更の 1 フレーム（560px のスクロール容器。1,000 / 4,000 / 16,000 件。CPU・1 スレッド・1 回の実行の p50） | ブロック 0.41 / 0.34 / 0.96 ms（16,000 件の確保 0.12 MB）、flex の列 0.97 / 1.42 / 11.1 ms（7.1 MB）、grid 4 列 1.45 / 2.56 / 14.0 ms（13.1 MB）、表 3.62 / 17.0 / 78.6 ms（68 MB）（2026-12-15・`0f71a918`）。表は BX-354 で **1.52 / 1.54 / 2.36 ms・16,000 行の確保 0.36 MB**（2026-12-18。HEAD 5.76 / 13.7 / 55.9 ms・62.2 MB と交互 3 回の中央値）、flex の列は **1.19 / 1.44 / 2.91 ms・0.22 MB**（前の版 1.76 / 3.08 / 9.72 ms・5.85 MB）、折り返す flex は **0.59 / 1.27 / 2.63 ms・0.23 MB**（前の版 1.14 / 2.75 / 9.20 ms・6.14 MB）、grid 4 列は **1.23 / 1.11 / 2.90 ms・0.17 MB**（2026-12-19。前の版 1.83 / 5.82 / 16.3 ms・15.5 MB）（2026-12-18〜19。`ItemCountScalingTest` が文字の変更と hover の整形・層・確保を 1,000 件と 16,000 件で比べる） | 組み直す数と確保が総数に比例しない（BX-354。時間は内訳から決める） |
| **計算量** | 文書の全体（ビューポート）のスクロール（`costGate`。`page-list` 500 / 4,000 行。`memoryAndLatencyGate`。8,000 行・カードの格子 3,000 枚） | 確保 **1,744 / 1,744 B / フレーム**（2026-12-18・BX-353。スクロールの後に `:hover` を当て直すようにし、ゲートのポインタが行の境にあるので毎フレーム 2 行の hover を解き直す分を含む。当たり判定の作業域の引き継ぎ・受け手の無い境界の事象を作らないことで +4.5 KB → +120 B。前は 1,624 B。CPU の描画器 20,611 / 20,464 B。前は 44,227 / 44,224 B。内側の箱の `large-list` は 18,147 B）。`page-card-grid-3000` **1.84 ms**（前 5.92 ms。内側の箱の `card-grid-3000` は 1.96〜2.08 ms）。`page-list-8000` **0.63 ms**（前 0.23 ms。根の段を描き直して層を重ねる床）・増分 / 全組み **0.034**（2026-12-18・BX-356 ④） | 行の数に比例しない（達成）。格子は内側の箱と同じ桁（達成）。軽い頁の床は不透明な層の下の根の段を描かないことで下げる |
| **計算量** | CSSOM の問い（560px のスクロール容器の 16,000 行の表。`setScrollTop` か 1 行の高さの変更と `getBoundingClientRect` と 1 フレーム。CPU・1 スレッド。HEAD と交互 3 回の中央値） | スクロール **0.066 ms・2.6 KB**（前 17.77 ms・9.57 MB。全層の索引と組み直し）、高さの変更 34.1 ms・49.6 MB（前 47.8 ms・54.4 MB。残りは表の組み直しで BX-354）。問いの確保は 1,000 行と 16,000 行で同じ 3.9 KB / 回（`CssomAfterChangeTest#oneQueryDoesNotScaleWithTheRowCount`。全層の索引を戻す変異で 6.3 / 100 MB）（2026-12-18・BX-352） | 問いの費用と確保が行の総数に比例しないことを維持 |
| **計算量** | Grid の dense 2,000 件の幅の往復（§4.5。交互 3 回の中央値） | レイアウト p50 **5.10 ms**・確保 **16.57 MB / フレーム**（2026-12-13・BX-333。前は 129.31 ms・196.80 MB）。dense の訪問は件数に比例（`GridOccupancyTest`） | 訪問の二次増加 0 を維持。row との差を増やさない |
| **計算量** | 前回の子の断片の照合（§4.5 の幅の往復。交互 3 回の中央値） | Grid の row 2,000 件のレイアウト p50 **2.06 ms**（前 3.89 ms）、absolute 2,000 個の包含ブロック **0.71 ms**（前 2.48 ms）（2026-12-13・BX-335）。比べる回数は子 1 個あたり 8 回以下（`PriorChildrenTest`。グリッド・flex・流れの外の箱 × 5 手） | 訪問の二次増加 0 を維持 |
| **計算量** | 流れの外の層の振り分けと差し込み（§4.2 の兄弟。交互 3 回の中央値） | 兄弟 4,000 個のシーンの組み立て: 経路なし **22.07 ms**（前 267.38 ms）、各兄弟が主 **28.57 ms**・確保 **37.04 MB / フレーム**（前 70.83 ms・98.35 MB）（2026-12-13・BX-313B）。比べた回数・確保した枠は子 1 個あたり 16 以下（`OofRouteCostTest`。4 つの形 × 500〜2,000 個）。`costGate` の `oof-siblings-1000 resizeexact` | 訪問・確保の二次増加 0 を維持 |
| **計算量** | 兄弟を対象にする `:has()` の 2,000 件の末尾の切り替え（§4.5。交互 3 回の中央値） | `:has(+ .active)` **0.20 ms**・`:has(~ .active)` **2.08 ms**（2026-12-13・BX-334。前は 11.49・49.94 ms）。`+` は持ち主ごとに 1 個、`~` の訪問と無効化の歩きは件数に比例（`SiblingHasScanTest`・`NonLocalReachWalkTest`） | 訪問の二次増加 0 を維持 |
| **計算量** | 背景効果のある差分描画（§4.5 の交差しない 2 例・160 回） | 全面描画 **0 / 0 回**（2026-12-13・BX-313I。前は 160 / 160 回）。CPU・GL・Vulkan の 17 場面で差分描画が全面描画と毎フレーム画素一致し、温まった後の全面 0（`BackdropDamageTest`・`GlBackdropDamageTest`・`VkBackdropDamageTest`） | 0 を維持。シーンの違いで全面にする理由は `::backdrop`・ビューポート・文書のスクロールほか（`SceneDamage`） |
| **計算量** | 曲線の節を引く訪問（`RealDocumentScript` の手順の合計） | voidwave **12,192**・animation_test **6,000**（2026-12-14・BX-313G。前は 28,097・8,470。本走査 21,794・11,499 は不変） | 道を層割りと共有したまま、層を保たない描画器は道を作らない |
| **構造** | GPU の行の上下を返す所 / CPU・GL・Vulkan の 3 者の比べ | **1**（`GlSurface#present`。前は 17）/ 非等方の拡縮・複数のフィルターと `clip-path`・14 段の切り抜きで CPU との差 ≤ 4、GL と Vulkan の差 0（2026-12-14・BX-313G。`VkBoundaryEffectsTest`） | 1 を維持 |
| **資源** | 予算の長時間試験（`:core:resourceSoak`。CPU の面 2・GPU の描画器 1〈RHI の記録〉・注入した時計の 60 Hz・面の生成と破棄／リサイズ／縮小と復旧／低メモリの知らせを毎分） | 30 分の試験（108,000 フレーム・面の生成と破棄・リサイズ・縮小と復旧・低メモリの知らせを毎分）で、最大 CPU 5.06 MB・GPU 3.17 MB、回収後 2.02 / 1.92 MB、分の終わり 3.49 / 2.33 MB、確保 1,124 回 / 分、返した量 1.88 MB / 分が 30 分とも同じ値。フレームの p99 4.2〜6.1 ms、縮めた上限は毎分守り、閉じた後は 0 B・面 0・テクスチャ 0（2026-12-14・BX-313J。直す前は GPU が 4 分目に 3.17 → 6.17 MB）。 | 回収後の残量と分の終わりの量が分を重ねて増えない・縮めた上限を守る・閉じた後 0（`ResourceSoakTest` は 6 分の短い版を常時） |
| **資源** | GPU 作業層（§4.5 の幅の往復。RHI の記録） | **3 枚・442,368 バイト**、静止 8 フレームで **0 枚**（2026-12-13・BX-313H。前は 96 枚・止まっても 96 枚） | 往復で増えない・静止後 0 を維持（`AuditLoadsTest`・`GpuWorkLayersTest`） |
| **性能** | 不透明度の層のカード 300 枚と散った動く部品（MOD の面 1152×768@2・GL のタイマークエリ・1,200 フレームの中央値。交互 3 回） | **部品 30 個 `0.84 ms`・10 個 `0.091 ms`・5 個 `0.084 ms`**（2026-12-12・BX-322 ⑦。BX-322 の前〈`e543cc5a`〉は 4.20・0.58・0.33 ms。描く命令 187 → 8 / フレーム） | 記録（BX-322 の完了の判定。非退行を維持） |
| **性能** | `memoryAndLatencyGate`（3 回中央値・1 スレッド） | `showcase open` 12.2 ms・`resizeexact` 7.77 ms・`voidwave` 36.5 ms・`fontsize` 31.1 ms・`inherited` 4.59 ms・`child` 1.89 ms・`scroll` 1.12/0.63 ms（文書全体の行は BX-356 でビューポートのスクロール。④ で中身を保持層にして 0.24 → 0.63 ms、カードの格子は 5.92 → 1.84 ms）・`card-grid` 3.74 ms・`animate` 13.2 ms。BX-336 後の Arial の font-size は交互 3 回で 171 → **27.9 ms** | 全行で現行ゲートの上限を維持 |
| **性能** | 段組 400 段落 / 入れ子 400 の増分対全組み | BX-309 ⑨ 後の Windows で 0.110 / 0.185。入れ子は 1,000 フレーム暖機 | 上限 0.25 / 0.30。時間・保持ヒープも現行上限内 |
| **性能** | Chrome 比（開発機） | BX-353 の 71 場面（GL 35・CPU 描画 36。表・grid・flex の 5 操作と CSSOM の問いを含む）、全スレッドの 1 フレームの CPU 時間、3 組の比の中央値。表示の照合は 71 場面とも「同じ」。2026-12-18・Chrome 159・47 分 43 秒。詳細は [BENCHMARK](../../BENCHMARK.html)（BX-331 の 25 場面の値は記録） | BX-264 で §4.6 により判定。GA は全場面 ≤ 1.15 |
| **性能** | 1.15 倍以内（cpu。34 場面） | GL: 表・grid・flex の挿入と削除 1.10・0.43・0.69、直接のスクロール 0.53・0.62・0.98、問い 0.72・0.76・0.77（問いの区間だけなら 0.23〜0.31）、grid の文字 0.98、large-list の幅 0.33・font-size 0.39・文字 0.83・スクロール 0.66・ホイール 1.13・挿入 1.13、varied-list の幅 1.05・font-size 0.77・継承 0.62・スクロール 0.74・挿入 0.80、showcase の hover 1.00。CPU 描画: 表の挿入 0.96・スクロール 0.63・問い 0.47、flex の挿入 0.83、grid の挿入 0.64・文字 0.90、large-list の幅 0.39・font-size 0.40・文字 0.51、varied-list の幅 1.04・font-size 0.79・継承 0.68。開く（定常）0.93〜1.03 | 維持 |
| **性能** | 超過場面と内訳（cpu。32 場面） | GL: showcase の幅 2.23・style 1.68・文字 1.31、表の文字 1.83、flex の hover 1.76・文字 1.61、varied-list のホイール 1.61（styleLayout 108 倍。スクロールの後の hover の解き直し）、grid の hover 1.44、静止のアニメーション 1.41、large-list の hover 1.33。CPU 描画: showcase の文字 4.00・style 3.77・hover 2.21・DPR 2 で 2.54・幅 2.11、grid の hover 2.69、large-list の挿入 2.59、flex の問い 2.23・スクロール 2.08 など（全場面は BENCHMARK）。根は 1 要素を解く費用（hover の styleLayout: showcase 19.4・grid 2.95）と描く費用（表の挿入の draw 4.05・varied-list のホイール 7.97）。table-2000 の hover の GL は未判定 | BX-355 で再測定 |
| **性能** | CPU の 1 画素の時間（BX-313K の重さ「中」の項目。900×600 に 200×200 の箱 6 つを全面・1 スレッド・HEAD `d6ebfaf8` と交互 3 回 × 3 の中央値） | 画像の拡縮（10° 回転）37.3 → **10.4 ns**・回転なし 36.0 → **8.8 ns**、縮小（9 標本）308 → **80 ns**、色のフィルター 24.5 → **3.6 ns**、雑音の画像の色のフィルター 60 → **20 ns**（2026-12-14）。`LayerCost.Weights.CPU` の画像 10・色のフィルター 2.6 | 非退行。縮小はスパイクで決める |
| **メモリ** | `varied-list-2000` / `large-list-2000` | BX-308 ② の保持ヒープ 12.43 / 2.38 MB | ヒープ 13.5 / 4.1 MB、保持画素 10 / 20 MB 以内 |
| **メモリ** | GC 停止（p99 / 最長・JFR） | `:core` 単体 **4.65 / 4.65 ms**（BX-311・`LogicWorkerProbeMain`。MOD は MC 側起因で最長 21.8 ms） | `:core` 単体 **p99 `≤ 10.5 ms`・最長 `≤ 16.7 ms`**（BX-311 達成。以後非退行） |
| **構造** | 描画時だけの双方向の並べ替え | **`0`**（2026-12-09・BX-308 ①。並べ替えは `InlineBidi`・`BidiLine` の 2 か所。描画は片を描く順にするだけ。入力欄・placeholder の 1 つの文字列は除く） | `0` を維持 |
| **構造** | 経路数 / 中間表現段数 / 1,000 行超クラス / `UNGUARDED` 状態 | **`1` / `3 段` / `0` / `0`** | 全項目現状維持（`1` / `3` / `0` / `0`） |
| **構造** | [BX-357](#bx-357) の削除・整理 | **未判定 0 件・統合後の旧実装 0 件**（2026-12-18。17 件を統合、うち 3 件は一部を理由つきで維持）。同一本体は 96 組・207 宣言（調査時 `8954b06d`）→ **80 組・170 宣言** | 未判定 0 件、統合後の旧実装 0 件を維持。機械的な一致数は参考値 |
| **構造** | 可変 static / `ThreadLocal` / 旧名ファイル | `20`（不変表を除く。BX-340 で設定の 11 欄を MOD へ移して 31 → 20。分類のうち不変表を除く行は BX-330 ③ で 63 → 59、BX-340 で設定の 14 行を移して 45。上限も締めた）/ `3` / **`0`**（BX-341 で 1,478 → 0。`EngineNameRatchetTest`） | 可変 static `≤ 20`・分類 `≤ 45`（BX-314 で不変表除外・`<=`。BX-330 ③ で 63 → 59、BX-340 で 31 → 20・59 → 45）・旧名 `0` を維持 |
| **境界** | core と MOD の試験資料・ソースの相互参照、エンジン側の Minecraft 固有名 | BX-340 で 0。BX-367E でビルドの直接参照も 0（MOD は単独のビルド。`ModHealthRatchetTest#theBuildResolvesTheEngineOnlyByVersion`・`ModIsolationTest#theEngineBuildDoesNotIncludeTheMod`） | 0 を保ち、BX-342 の分割後も各リポジトリで見る |
| **配布** | Bulix 単独の fastutil 依存 | 0（候補 `2.0.0-rc.1` の jdeps・POM・GMM。BX-367F）。依存込み 5.30 MiB（5,560,287 B。本体 5,181,771 B） | 0 を維持。依存込みは BX-365G の 5.26 MiB から本体の +47,974 B（BX-367A〜BX-367F の修正）。Minecraft 側の依存は別集計 |
| **公開 API** | 対話型の窓 | [BX-365I](13_public_api_implementation_2026-12-21.md#bx-365i) で模擬窓と Win32 の実窓を検証 | 候補 `2.0.0-rc.1` で GLFW・Win32 の実窓を両方式で確認（BX-367F。GLFW は BX-365A から開けなかった欠陥を直した）。Wayland・macOS の実窓は未確認 |
| **境界** | MOD の内部参照 | 本番・テスト・開発用コードが各 0。`HostedViews` 廃止。[旧台帳の推移](14_completed_stages_2026-12-21.md#part-6) | ソースとクラスファイルで各 0 を維持し、未配布の試験補助を使わない |
| **境界** | 公開署名・依存方向・Web IDL | 公式 4 モジュールの本番内部参照 0。公開の面の内部宣言 **0**（BX-367D で 2 型を橋 `internal` へ。台帳の内部用の行 0）。橋への参照は 7 ファイル・型の組だけ | 署名への内部型混入、許可外の参照、IDL の未登録・未検査・理由のない差を各 0 に保つ |
| **境界** | JPMS | 5 成果物が明示のモジュール。一般の export は core の公開 12 パッケージだけ、`uses` 10・`provides` 11（実装 12）が登録と一致、分割パッケージ 0、外のモジュールからの内部の名指しはコンパイル失敗、`requires static` は許可リストの 2 組（core の注釈・lwjgl の LWJGL 3 つ）だけで、LWJGL の無い層でも lwjgl が解決する（`JpmsDescriptorTest`） | 候補 `2.0.0-rc.1` の JAR を外部利用例のモジュールパスで解決・描画し、利用者の資源は明示の口で読めた（BX-367F） |
| **依存** | `:core`系 `org.lwjgl` / `com.sun.jna` / 同梱ネイティブ | `:core-lwjgl` 4 のみ / `0` / `0`（MOD も `0`） | 現状維持（GA 条件達成済み） |

<a id="measurements"></a>

### 4.5 性能監査の実測値（4ae2a43d・修正前）

開発機は Windows、Core i9-12900K、Java 21、Chrome 158。下記は回帰試験の出発点。**再実行**は `CompareRunMain audit`（`AuditLoads`。BX-331）で Grid・兄弟セレクタ・GPU 作業層・差分描画・静止の 6 種を :core だけで回し、正しい値が決まっている 4 種は期待値と直す段を表に出す。

2026-12-13 の開発機（JVM の制限なし）の値: dense 2,000 件のレイアウト p50 64.1 ms・確保 196 MB / フレーム、`i.active` / `:has(+)` / `:has(~)` 0.15 / 9.98 / 47.3 ms、作業層 3 → 96 枚（8,897,280 バイト。BX-313H 後は 3 枚・442,368 バイト、静止後 0 枚）、背景効果の全面 160 / 160 回（BX-313I 後は 0 / 0 回）、ワーカー方式の静止の照会の真 100 / 100 回（BX-338 後は 0 / 100 回）。

CPU 描画の表は `BenchScenarios` の CPU の行を `CORE_JVM="-XX:ActiveProcessorCount=2 -Xmx512m"` で回す。低性能 PC での達成値や CI の上限には使わない。MB は 10⁶ バイト、MiB は 2²⁰ バイト。Java の確保量は呼び出しスレッドで測った累積量であり、保持量とは異なる。

#### Grid と CSS

400×300、10 列の `repeat(10,1fr)`、行高 8px。親の幅を 380px と 390px で交互に変えた。CPU 描画、`-XX:ActiveProcessorCount=2`、ヒープ 512 MiB。レイアウトの p50 と、dense 時のフレーム全体の確保量を分けて示す。

| 子の数 | row | row dense | dense の確保量 / フレーム |
| ---: | ---: | ---: | ---: |
| 500 | 0.56 ms | 3.65 ms | 12.42 MB |
| 1,000 | 1.08 ms | 14.29 ms | 43.18 MB |
| 2,000 | 2.82 ms | 58.05 ms | 160.49 MB |

**別の比較試験**では JVM のプロセッサ数を制限せず、2,000 件で各 40 回暖機、35 回測定、順番を入れ替えた 3 試行の p50 の中央値を取った。

| 配置 | 本エンジンの属性変更から `flushInvalidation()` 完了まで | Chrome headless の属性変更から末尾の `offsetWidth` 取得まで |
| --- | ---: | ---: |
| row | 12.56 ms | 1.30 ms |
| row dense | 70.93 ms | 1.20 ms |

本エンジン側はシーン更新も含む。処理区間が異なるため、この表から描画速度や表示遅延の倍率を算出しない。別に、空の auto-fit 列の例では青い子の左端が本エンジンで 100px、Chrome で 0px だった（BX-333 で 0px）。

**BX-333 後（2026-12-13）**　同じ負荷（`AuditLoads.gridFlow`。JVM の制限なし）の交互 3 回の中央値で、dense の p50 は 500 / 1,000 / 2,000 件で 1.09 / 1.86 / 5.10 ms（前 7.93 / 35.52 / 129.31 ms）、確保は 4.30 / 8.36 / 16.57 MB / フレーム（前 14.56 / 52.12 / 196.80 MB）。row は別の交互 3 回で 1,000 / 2,000 件 2.03 / 5.07 ms（前 1.93 / 5.24 ms。雑音の範囲）。

**BX-335 後（2026-12-13）**　row の交互 3 回の中央値（`-Denderframe.threads=1`）で 1,000 / 2,000 件 1.73 / 3.89 → 1.64 / 2.06 ms。1,000 件から 2,000 件の伸びが件数比に近づいた（前回断片の照合の二次を解消）。確保は変わらず。

**兄弟セレクタ**は 2,000 要素の末尾で `active` を切り替え、属性変更から `flushInvalidation()` までを測定した。p50 は `i.active` 0.075 ms、`i:has(+ .active)` 12.11 ms、`i:has(~ .active)` 44.59 ms。表示が変わる要素数も異なるため、BX-334 では一致数と候補訪問数を分ける。

**BX-334 後（2026-12-13）**　同じ負荷の交互 3 回の中央値で、2,000 件の `i:has(+ .active)` は 11.49 → 0.20 ms、`i:has(~ .active)` は 49.94 → 2.08 ms（500 / 1,000 件は 0.26 / 0.22 ms と 1.74 / 2.03 ms。`i.active` は 0.20 ms で変わらず）。候補の訪問数は `SiblingHasScanTest` が件数に比例することを確かめる。

#### GPU 作業層・背景効果・起床

| 試験 | 条件 | 修正前の観測 |
| --- | --- | --- |
| GL 作業層 | 400×300。高さ 110px、`filter:blur(3px)` と `will-change:transform` を持つ要素の幅を 120〜151px まで 1px ずつ変更し、その後固定 | 1 / 8 / 16 / 24 / 32 フレームで 3 / 24 / 48 / 72 / 96 枚。32 フレームで 8,897,280 バイト、48 フレームでも 96 枚。`will-change` なしは 3 枚・1,440,000 バイト。RGBA8 の寸法換算で、ドライバの実測値は含まない。**BX-313H 後（2026-12-13）**: 1〜32 フレームで常に 3 枚・32 フレームで 442,368 バイト（物理寸法）、40・48 フレームで 0 枚（描き直さない空きを 8 フレームで閉じる）。`will-change` なしも 3 枚 → 0 枚 |
| CPU の差分描画 | 800×600 のグラデーション背景で右下の 10×10 の色だけを変更する。40×40 の `backdrop-filter:blur(5px)` を左上または画面外の y=900px に置く | 160 回中の全面描画は、効果なし 0 回、左上 160 回、画面外 160 回。参考 p50 は順に 0.16〜0.58 / 6.11 / 5.35 ms。**BX-313I 後（2026-12-13）**: 左上・画面外とも 0 回（`BackdropDamageTest` が固定）。参考 p50（単回。交互 A/B ではない）は効果なし 0.19・左上 0.14・画面外 0.10 ms |
| 静止画面 | アニメーションとタイマーがない文書で、毎回ワーカーの完了を待って `needsFrame()` を 100 回照会 | 真は呼び出しスレッド方式 0 回、ワーカー方式 100 回。実際の再描画回数とは区別する（BX-338 後は両方 0 回・照会で入る仕事 0） |

#### CPU 描画と全体再整形

`FineProfileMain`、800×600、内蔵簡易書体、600 フレーム暖機、JVM 認識プロセッサ数 2、ヒープ 512 MiB。測定は順に 400 / 400 / 400 / 350 / 150 フレーム。DPR 2 の試行では段別の確保計測も有効にした。

| シナリオ | p50 | p95 | p99 | 確保量 / フレーム |
| --- | ---: | ---: | ---: | ---: |
| large-list-2000 スクロール | 0.62 ms | 0.81 ms | 1.26 ms | 33.6 KiB |
| varied-list-2000 スクロール | 0.85 ms | 1.08 ms | 1.32 ms | 38.0 KiB |
| showcase hover | 3.75 ms | 4.43 ms | 5.00 ms | 192.1 KiB |
| showcase hover・DPR 2 | 9.57 ms | 10.43 ms | 11.03 ms | 180.7 KiB |
| varied-list-2000 文字サイズ変更 | 21.37 ms | 25.53 ms | 26.23 ms | 23.38 MiB |

文字サイズ変更の平均 21.75 ms のうち、箱の木 8.91 ms、レイアウト 10.04 ms、シーン生成 1.68 ms、CPU 描画 0.99 ms。全体再整形と局所操作は別の予算で追う。

<a id="targets"></a>

### 4.6 低性能 PC と Chrome 比の判定

**GA の既存条件**は、BX-331・BX-353 で条件を揃えた全対象場面（BX-353 で足す表・grid・flex を含む）で Chrome 比 1.15 倍以下。届いていない場面は BX-355 が受け持つ。これは互角の判定である。Chrome を上回ったと報告する場合は、同じ表示結果の同一区間で比が 1 未満になり、反復のばらつきを考慮しても差が残る場面を明示する。測れなかった場面は未判定として残す。

| 環境 | 主に確認すること |
| --- | --- |
| 開発機の制限試験 | JVM 認識プロセッサ数 2 / 4、ヒープ 512 MiB、CPU 描画。並列度の影響と確保量を継続監視 |
| 低性能 PC 実機 | 低消費電力 CPU・内蔵 GPU、1080p、60 Hz。CPU 型番、メモリ、GPU、ドライバ、電源設定、dpr を記録。CPU 描画と GPU 描画を区別。手順は [低性能 PC での計測の手順](../../LOW_END_PC_MEASUREMENT.html)（`scripts/lowend-measure.ps1`）。**初回 2026-12-18**: Surface Pro 8（i7-1185G7 4 コア・Iris Xe・2880×1920 の DPR 2・AC・バランス・Chrome 159・`143e3a45`）、71 場面・72 分。値は下の「初回の実測」と [BENCHMARK](../../BENCHMARK.html) |
| 標準機・高 DPI | 4〜8 コア機、dpr 1 / 1.5 / 2。表示面積と物理画素数の影響を分ける |
| Minecraft 同時実行 | ゲームと複数の UI を同時に動かし、UI 単体とゲーム全体の遅延・メモリを記録 |
| 長時間負荷 | Grid、兄弟セレクタ、背景効果、連続リサイズ、ビュー開閉を反復。30 分以上の推移と静止後の回収量を記録 |

**以下は暫定目標。** BX-331 で測定方法を固定し、低性能実機で場面別の費用内訳と再現性を確認してから採否を決める。既存ゲートを緩めず、制限付き JVM の数字を低性能実機の結果として扱わない。

| 指標 | 暫定目標 | 測定の範囲 |
| --- | --- | --- |
| 静止時 | 不要な描画・起床 0 | タイマー期限前、未処理入力なし |
| hover・スクロール | 各 p95 ≤ 4 ms | 定常時のエンジン側フレーム処理 |
| 通常入力・アニメーション | 入力更新 p99 ≤ 8 ms、アニメーション p99 ≤ 12 ms | CPU 側の処理。入力から提示までの p95・p99・最大値も別に記録 |
| 60 Hz のフレーム落ち | 1% 未満 | 連続して表示更新が必要な区間で、予定した表示機会に新しいフレームが間に合わなかった割合 |
| 通常操作の確保量 | 平均 ≤ 256 KiB / フレーム | 局所更新を対象とし、全体再整形・初回表示を分離。ワーカーを含む合計も測る |
| 主要場面の Chrome 比 | 各場面で中央値 ≤ 0.8 倍を目指す | 同一条件の入力から提示まで。対応する CPU・GPU の時間も個別に報告 |
| 資源と計算量 | 回収後の継続増加 0、対象の二次探索 0 | BX-313H/BX-313J の反復試験と BX-334・BX-333/BX-335・BX-313B の指定系列 |

**初回の実測（2026-12-18・上の低性能 PC。:core の toSubmit の分布、3 回の中央値）**

| 指標 | 結果 | 届かない場面 |
| --- | --- | --- |
| 表示の照合と Chrome 比 | 71 場面とも「同じ」。cpu の比は 1.15 倍以下 59（1 未満 51）・超える 6・未判定 2（Chrome が hover を 300 中 297 だけ反映）。超えるのは table の文字 1.35 / 1.24（CPU / GL）、showcase の幅 1.29・文字 1.25・style 1.23（CPU）、flex の hover 1.21（GL）。開発機より比が良いのは Chrome 側が相対的に大きく伸びたためで、:core が速いのではない | §4.4 の開発機の 32 場面と同じ根（BX-355） |
| 静止時 | 未測定（`-Audit` を付けていない） | — |
| hover・スクロール p95 ≤ 4 ms | 大半は 1.3〜2.4 ms | table-2000 の hover 9.0 / 9.3、varied-list-2000 のホイール 6.4 / 5.2（スクロールの後の hover の解き直し。styleLayout 比 60〜69 倍） |
| 入力更新 p99 ≤ 8 ms | 未達が多い | table-2000 の文字 30.8 / 32.6・子 30.2 / 30.7、varied-list-2000 の font-size 73.7 / 87.9・幅 47.2 / 50.7、large-list-2000 の font-size 16.3 / 15.4、table-2000 の hover 10.1 / 9.7、grid-2000 の子（CPU）8.2 |
| アニメーション p99 ≤ 12 ms | animation_test の静止 2.0 / 2.6 ms | なし |
| 60 Hz のフレーム落ち 1% 未満 | 未達あり | table-2000 の子 300 / 300・文字 268 / 300（Chrome 4 / 2・0 / 0。確保 約 18 MB / フレーム。[BX-354](#bx-354)）。varied-list-2000 の font-size・幅は両側とも落ちる（:core 300、Chrome 722・149）。large-list-2000 の font-size 2（Chrome 17） |
| その他 | 開く（定常）は 0.80〜1.06 倍だが、プロセスで最初の 1 回は :core 1.0〜1.5 秒・Chrome 0.10〜0.24 秒（5〜11 倍）。Iris Xe では GL の draw が同じ場面の CPU 描画より重い（table の子の draw 比 5.7 対 1.1、スクロール 2.1〜2.7 対 0.3〜0.5）。varied-list-2000 の文書の高さが 3px 違う（21,509 / 21,512。許す差 4px の内） | 最初の 1 回の開く・GL の描く命令の費用は BX-355 で扱う |

<a id="rules"></a>

## 5. 運用ルール

1. 本流の順序と進捗は §3.1、GA 後の Track P は [機能計画](17_feature_plan_2026-12-24.md) §2 に集約する。
2. 不具合は最初に情報が失われた境界で直す。表現の欠落を補うためのキャッシュや後処理を増やさない。
3. 変更検知の入口は `ChangeLedger` のみ。DOM の汚れ印・版番号を追加しない。フレームを跨ぐ状態は §2.3 と `cross-frame-state.txt` に鍵と全再計算の `@Test` を登録し、`MAX_UNGUARDED = 0` を維持する。
4. 新規のプロセス共有の可変状態、`Shortcut`、プロセス共通エポック、業務状態を持つ `ThreadLocal` を禁止する。凍結した例外は §3.2 のみ。不変の参照表は可変 static に数えない。
5. 1,000 行超クラスは 0。新規の手書きクラスは 600 行以内を目安とし、自動生成コードはこの目安から除く。総行数に上限を置かず、行数合わせの単一継承を作らない。
6. 正しさと性能は §4.1 で判定する。測定区間と環境を明記し、旧計測値・比較可能な新計測値・暫定目標を区別する。未測定の値は目標達成の根拠に使わない。
7. 新経路への切替と旧経路の削除を同じ段で行う。消す予定の型に恒久的な処理を追加しない。各段の完了条件と共通判定を満たしてから完了とする。
8. §0、§3.1 の状態、§4 の現行値を上書きし、契約変更時は §1〜3 も同期する。**実装前は対象・手順・前提・検証例・完了条件を詳しく書く。実装後は成果と残る制約を短くまとめる。** 進行中は完了分と残作業を分ける。試行の経緯、実装の詳細、過去の測定内訳はコミット本文または `archive/` に移し、該当段から参照できるようにする。

<a id="references"></a>

## 6. アーカイブおよび他文書との関係

- [公開 API 設計](18_public_api_design_2026-12-24.md) は BX-262 の実装契約。公開の時期と前提は本書 [§3.6](#ga) に従う。

- [記録 14](14_completed_stages_2026-12-21.md) は BX-367 着手前の完了行、移行結果、BX-345 の①〜⑰、配置・補間・測定・改名等の実装記録と当時の検証値。
- [記録 13](13_public_api_implementation_2026-12-21.md) は BX-359〜BX-364・BX-365A〜BX-365I・BX-366 の移行設計・実装例・試験記録と旧 BX-262 の対応表。
- [記録 12](12_implementation_notes_2026-12-17.md) は BX-334、BX-332・BX-333・BX-335・BX-336・BX-344・BX-345・BX-349、BX-313・BX-323・BX-329、BX-169 の完了分と当時の KPI、実装・検証の経緯。
- [記録 11](11_rearchitecture_plan_audit_2026-12-13.md) は BX-313 ① までの監査、旧設計、BX-315・BX-319 の完了記録、WPT・性能測定の推移。旧手順は履歴として参照する。
- [記録 10](10_plan_status_history_2026-12-09.md) は BX-308 前半までの現在地欄の履歴。
- 2026-12-07（BX-293 完了直後）までの本編全文（決定 A〜CP、BX-268・BX-277・BX-293・BX-215・BX-216・BX-258〜BX-264 の作業記録、§4.1 の旧内訳）は [`archive/09_rearchitecture_plan_2026-12-07.md`](09_rearchitecture_plan_2026-12-07.md) に原文のまま退避した。
- 旧計画（C/K/L/W 系）、`§6-1〜205` の知見（`RegressionCatalogTest` が参照する付録 3）、および過去のフェーズ詳細（付録 6・7、`archive/00`〜`08`）は [`ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md`](../ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md) から辿れる。
- GA（v2.0.0）後の機能拡張・ホスト拡張・ベンチ比較は [`ENGINE_FEATURE_PLAN.md`](17_feature_plan_2026-12-24.md) が扱う（本計画の BX-287 スクロール・BX-259/BX-258 装飾延期分も同書へ統合済み）。
- 実装全体像・性能値・対応範囲の公開文書は [`../ARCHITECTURE.html`](../../ARCHITECTURE.html)・[`../BENCHMARK.html`](../../BENCHMARK.html)・[`../COVERAGE.html`](../../COVERAGE.html) を本計画の完了に合わせて同期する。
