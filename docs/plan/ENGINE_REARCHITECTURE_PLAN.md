# EnderFrameLib エンジン再設計計画（Engine v3.5）

**更新日 2026-12-19**　対象は `:core`・`:core-gl`・`:core-vulkan`・`:core-desktop`・`:core-lwjgl`・`:mod`。Bulix v2.0.0 GA までを扱う。

[現在地](#status) ｜ [配置・描画の監査](#audit) ｜ [性能監査](#performance-audit) ｜ [構造の再監査](#structure-audit) ｜ [設計契約](#contracts) ｜ [実装順](#roadmap) ｜ [修正設計](#fixes) ｜ [重複の削除・整理](#m6a-7) ｜ [検証](#gates) ｜ [実測値](#measurements) ｜ [低性能 PC の目標](#targets) ｜ [運用](#rules) ｜ [資料](#references)

<a id="status"></a>

## 0. 現在地

**目標は低性能 PC でも入力やスクロールが滑らかに続き、同じ表示結果・同じ操作の条件で Chrome を上回ること。** 平均時間に加え、遅いフレーム、入力から表示までの遅延、長時間動作時のメモリを追う。

**次は [M8-16](#m8-16) の残り**（空白の残り・行の高さの残り・生成内容とマーカー）。M8-16 ⑦ で入らない行を始めに揃えて終わりの側へはみ出させ（rtl は左へ。以前は揃えのずれを 0 で止め、rtl の行も右へはみ出した）、表の幅がキャプションの最小内容幅を下回らないようにした（2026-12-19）: WPT 段 1 は 11,879 → **11,888**（+9。CSS2 +7・css-lists 1・css-pseudo 1）、段 2 は偶然の合格の入れ替わりで 1,079 → 1,078（`contain-size-011`。size 封じ込めの内在サイズが未実装で、前はキャプションが幅 0 に詰まって合っていた）。M8-16 ⑥ で行の高さ 0 の行の字形を描くようにした（2026-12-19。文字の層が高さ 0 だと自分を描かない層になり、字形ごと消えていた）: WPT 段 1 は 11,845 → **11,879**（+34。CSS2/linebox の line-height 32・`line-height-oof-descendants-001`・css-display 1・css-pseudo 1）、偶然の合格の入れ替わりが 1 本（`font-size-adjust-zero-2`。`font-size-adjust` は未実装で、前は行の高さ 0 の字形が消えて合っていた）。M8-16 ⑤ で `white-space: break-spaces` の割れる所を空白の後ろだけにした（2026-12-19。以前は語を最初の空白の手前で切り、空白だけを次の行へ送った）: WPT 段 1 は 11,832 → **11,845**（+13。break-spaces 11・overflow-wrap 2）、後退 0。M8-16 ④ で行末にぶら下がる空白を揃えの幅から外した（2026-12-19。`pre-wrap` の折り返した行の末の空白は無条件に、強制の改行の前の空白は入らない分だけぶら下がる。以前は空白ごと揃え、右寄せ・中央の行が空白の幅だけ内へずれた）: WPT 段 1 は 11,821 → **11,832**（+11。css-text/white-space の pre-wrap-align 6・pre-wrap 3・pre-wrap-justify 2）、後退 0。M8-16 ③ で要素の境目をまたいで割れない並びを一緒に次の行へ送るようにした（2026-12-19。以前は前の節の最後の語を置いてから次の節の頭が入らないと分かっても戻せず、`サンプル文<span>ぁ</span>` の ぁ が行からはみ出した）: 文字の項目の後ろへ割れずに続く分の幅（`LineContinuation`）を最後の語と一緒に入るかに数える。WPT 段 1 は 11,796 → **11,821**（+25。line-break の strict・normal 19・CSS2 のインラインの margin と padding 4 ほか）、段 2 +1、後退 0。M8-16 ② で行分割クラスを Unicode の LineBreak.txt から生成した全表で引き（以前は和文の括弧・約物の数十字だけを手で並べていた）、`line-break`（`auto`・`loose`・`normal`・`strict`・`anywhere`）を足した（2026-12-19）: WPT 段 1 は 11,628 → **11,796**（+168。css-text/i18n +117・line-break +38・white-space +7 ほか）、構文・算出値 +15、後退 0。M8-16 ① で `::first-letter` を描くようにした（2026-12-19。名前だけ知っていて描かなかった）: 持ち主の箱の流れで最初の文字を文字の箱と残りに分け（`FirstLetterBoxes`。前後の句読点・書記素のまとまり・ヴィラーマで続く結合子音を含め、行の無いブロック・`<br>`・原子・flex などの容器の後ろでは探さない）、文字の箱は文字を持つ箱から継ぐ。浮かせた頭文字も組む。WPT 段 1 は 11,288 → **11,628**（+340。CSS2 +319・css-pseudo +14・css-grid +3・selectors +3・css-display +1）、段 2 は 1,077 → 1,078、偶然の合格の入れ替わりが 1 本（`first-letter-background-image`。背景画像の右端の覆いで、M9-3B の背景の描画の側。[到達点](#m8-16)）。その前に [M8-15](#m8-15) を完了した（2026-12-19）: 流れの外の箱の静的位置を、行の中では行の揃え・float を避けた端・文字の後ろ（元の `display` がインラインのとき。ブロック水準の箱は行の始め、文字の後ろなら次の行）から、rtl では箱の右端を合わせて決め、OOF だけでは行を分けない。合わせて、宣言した `height:auto` を inset の間に伸ばし（置換要素は伸ばさない）、高さの `min-content`・`fit-content` を算出値で `auto` に書き換えて情報を失っていた所を消し、UA の余白を HTML の仕様どおり論理プロパティにした。WPT 段 1 は 10,986 → **11,288**（+302。css-writing-modes +241・CSS2 +36・css-position +10）、段 2 は 1,071 → 1,077、後退 0。残りは原因つきで M8-18（ルートが vertical-rl のときの初期の包含ブロック）・M8-19（abspos の揃え）と未実装の `<object>` へ回した（[到達点](#m8-15)）。その前に [M8-22](#m8-22) を完了した（2026-12-19）: 表は行の帯、flex は箱の塊ごとの項目の要約と行の区画、grid は塊ごとの要約・配置・列の寄与と行の帯を鍵で使い回し、窓の外の塊は組まない。560px の容器の 16,000 件で 1 件の文字の変更の 1 フレームは、表 55.9 → 2.36 ms、縦の flex 9.72 → 2.91 ms、折り返す flex 9.20 → 2.63 ms、4 列の grid 16.3 → 2.90 ms（前の版と交互 3 回の中央値）。低性能 PC の取り直しは実機で行う。その前に [M6g-1](#m6g-1)（2026-12-18）で Chrome との組に表示の照合を足し、71 場面が全て「同じ」で、開発機の cpu の比は 1.15 倍以下 34・超える 32・未判定 1（[§4.4](#structure-kpi)）。

| 項目 | 2026-12-19 時点 |
| --- | --- |
| 進行中 | M8-16（WPT の段）。① `::first-letter`（2026-12-19。WPT 段 1 +340・段 2 +1・偶然の合格の入れ替わり 1）と ② 行分割クラスの全表と `line-break`（同日。段 1 +168・後退 0）と ③ 要素の境目をまたぐ割れない並び（同日。段 1 +25・段 2 +1・後退 0）と ④ ぶら下がる空白の揃え（同日。段 1 +11・後退 0）と ⑤ `break-spaces` の割れる所（同日。段 1 +13・後退 0）と ⑥ 行の高さ 0 の字形（同日。段 1 +34・偶然の合格の入れ替わり 1）と ⑦ 入らない行のはみ出す向きとキャプションの幅（同日。段 1 +9・段 2 の偶然の合格の入れ替わり 1）は済んだ。残りは空白の残り・行の高さの残り・生成内容。M8-15 は完了（2026-12-19。静的位置の行の揃え・float・文字の後ろ・rtl、inset の間の `height:auto`、UA の論理の余白。WPT 段 1 +302・段 2 +6・後退 0）。M8-22 は完了（2026-12-19。表の行の帯・flex の区画・grid の行の帯の使い回しと窓、`surface_test.html` の補間する幅。低性能 PC の取り直しが残る）。M6g-1 は完了（2026-12-18。71 場面の表示の照合が全て一致、開発機の Chrome 比を §4.4 に。低性能 PC は 2026-12-18 に測り §4.6 に）。M8-21 は完了（2026-12-18。変更の直後の CSSOM の問いが次のフレームの後の値と一致し、問いの確保は行の総数に比例しない）。M6a-7 は完了（2026-12-18。統合 17 件、一部を理由つきで残したもの 3 件）。M8-23 は完了（窓より長い文書がホイール・キー・アンカー・`scrollTo` で動く。`fixed` は留まり `sticky` は貼り付く。中身は保持層で平行移動する）。M9-4 は完了（①〜⑦。補間の所有者は 1 つ、描画の `css-parse`・`css-helper` は 0）。[M9-3B](#m9-3b) の残りは HTML の変形の基準と異なる出所の画像の向き |
| 重複調査 | [調査報告](../duplication-audit/README.md) の 17 件は [M6a-7](#m6a-7) で全て判定済み（未判定 0）。再集計は 80 組・170 宣言 |
| 正しさ | [§1.8](#structure-audit) のフレーム確定後の DOM 依存と、変更直後の CSSOM の応答（[M8-21](#m8-21)）は解消。表・flex・grid の部分更新は [M8-22](#m8-22) で済んだ |
| WPT | 段 1 は **11,888 / 21,018**、段 2 は **1,078 / 3,414**。構文・算出値は 6,524 / 10,637。範囲と後退は §4.3、ruby の 3 件は [M8-20](#m8-20) |
| 性能 | §1.6 で実測した P0 は解消。hover、行の前処理、GL の走査などは [M9-5](#m9-5) で扱う。開発機の Chrome 比（[M6g-1](#m6g-1)。71 場面）は 1.15 倍以下 34・超える 32 で、超える場面は [M9-5](#m9-5)。低性能 PC（§4.6）は 1.15 倍以下 59・超える 6 で、60 Hz を割るのは table-2000 の文字・子の挿入（[M8-22](#m8-22) で表の帯を使い回した。実機の取り直しは未実施） |
| 配布 | 名称 Bulix、公開型 `BulixEngine`、groupId とパッケージ `io.github.bulixengine`（Central Portal 検証済み）。成果物 `bulix-{core,gl,lwjgl,vulkan,desktop}`。開発枝 `dev` から配布枝 `main` を生成。改名は M6a-4、別リポジトリ `bulixengine/bulix` への切り出しは M6a-5（決定 DL） |
| 配布時の依存 | Windows・Wayland の単体と MOD は LWJGL・JNA・同梱ネイティブへの依存をゼロに保つ。X11・macOS の窓は `:core-lwjgl` に隔離 |

作業順と進捗は [§3.1](#roadmap)、最新の検証値は [§4](#gates)。完了済みの設計・実測・試験は各段から [記録 12](archive/12_plan_implementation_notes.md) に辿れる。

<a id="audit"></a>

## 1. 構造監査と設計判断

### 1.1 配置・重なり・保持の再現結果

P0 は後続の統合に先立って解消する問題、P1 は GA 前に解消する問題、P2 は負荷試験で影響を確かめて対処するリスク。下表は `StandaloneHost` と `SoftwareRenderBackend` による CPU 検証。各段で再現条件を先に自動テストへ移す。

今は該当する再現条件が無い。最後の P1（行の中の直接の流れの外の箱の静的位置が行の揃え・float を含まず 0 になり、文字の後ろの箱がブロック化する）は [M8-15](#m8-15) で解消した（2026-12-19。`OutOfFlowStaticPositionTest`）。

配置の消失・Top Layer の順序・整数精度・祖先効果・保持の誤拒否は解消済み。[当時の再現条件と検証範囲](archive/12_plan_implementation_notes.md#audit) を参照。

### 1.2 コードから分かる原因と未検証のリスク

**残る制約**　重ねの文脈を作らないスクロールコンテナの外に包含ブロックがある場合、通常の流れの外にある箱（OOF）はコンテナの後に描く。窓外の行を組まずに済むよう、このコンテナの中身は層にしない。描画順・当たり判定・ホイールを変更するときは配置と描画の両方を確かめる。

<a id="decisions"></a>

### 1.3 設計決定

旧決定 A〜CP は [記録 09](archive/09_plan_v3_through_m3g.md)、CQ〜DC の経緯は [記録 11](archive/11_plan_through_m9-2-1.md) に保存した。DD〜DG は配置と保持、DH〜DK は性能監査を受けた決定。DL は MOD の分離の順序（2026-12-13）。DM は要素の扱いの決定元（2026-12-14。描画がタグ名で分岐し、部品 1 つの修正が 9〜14 ファイルに散る問題を受けた）。DN〜DP は再監査（§1.8）を受けた決定（2026-12-15）。

| 決定 | 守る契約 | 適用先 |
| --- | --- | --- |
| CQ・CR・CS | `PropertySpec` を宣言元にし、Gradle で型・検証・公開 API を生成する。文法、構造化値、色、数式、論理プロパティをカスケードと補間まで共有する | M7・M9 |
| CT・CU・CV | レイアウトは論理軸、行内の双方向処理と成形は IFC 全体、段組は再開位置から上へ組む。後から帯を切る経路を復活させない | M8 |
| CW・CX | 保持層を一本化し、描画命令を視覚情報に限定する。M3e は閉鎖済み。装飾など GA 後の作業は機能計画へ移す | M9・M6 |
| CY・CZ | 純 Java 化と両立する構造制約を保ち、同一条件の性能・正しさを各段で検証する | 全段 |
| DA・DB・DC | 論理と物理の境界、CSS の型と派生値の決定元を固定する。WPT の真合格、スモーク、全層の契約を分けて検証する | 全段 |
| **DD** | 子の最終配置から、未解決の位置指定を親へ一度だけ渡す。整形方式によらず同じ契約で検証する | M8-10 |
| **DE** | Top Layer は対話状態が所属と順序を決め、描画と入力が同じ不変値を読む。通常の z-index は整数のまま扱う | M9-2A |
| **DF** | 描画順、座標変換、クリップ、効果、スクロールの参照先を個別に指定する。各処理は同じ順序と空間情報を使う | M9-2B〜D |
| **DG** | 保持を断念した理由ごとに再評価の入力を定義する。ビューの資源と寿命を分離する | M9-2E〜F・M6a-0 |
| **DH** | CSS の候補探索、Grid の空き探索、前回断片の照合は対象数を増やして評価する。時間に加え訪問数・確保量で計算量を検証する | M7-7・M8-11〜13・M9-2B |
| **DI** | GPU の物理確保寸法と使用領域を分け、資源の作成・再利用・回収を実バイト数と処理完了で管理する | M9-2H/J |
| **DJ** | 背景を読む効果は読み取り範囲・書き込み範囲・合成順を持つ。依存がない変更は局所描画で完結させる | M9-2C/I |
| **DK** | フレーム要否の照会で仕事を作らない。同じ操作・表示結果・計測区間で Chrome と比較し、低性能実機で評価する | M6a-1・M6g-0・M6h |
| **DL** | MOD の分離は境界を先に断ち、リポジトリは条件がそろってから分ける。core のテスト・計測は `mod/` を読まず、MOD が使う core の内部の型は台帳の上限で減らすだけにする。Minecraft 固有の CSS は MOD がカスケードの利用者の層（user origin）として渡し、書体・資源の名前空間・設定はホストの口で渡す。改名は M9 を待たず、短く並行作業を止めて行う。旧決定 AN の「切り出しは GA で」を置き換える | M6a-2〜5・M6a・M6h |
| **DM** | 要素の扱いは要素定義の登録表 1 つから引く。標準の要素もホストの要素（`ElementProvider`）と同じ形で 1 件ずつ登録する（役割・置換・既定の操作・フォーム・見た目の部品）。定義は箱を作るときに 1 度だけ引いて箱に写し、レイアウト・描画・当たり判定は要素の名前を読まない。部品は原始的な描画命令だけを出し、描画命令と描画器は部品を知らない。CSS の既定は `ua.css` に置く。登録表にしないものは、CSS の値とレイアウト（仕様が整形文脈ごとのアルゴリズムで、プロパティどうしが読み合う。プロパティの定義は決定 CQ）、HTML の木の組み立てと表現の属性（仕様の表の写し）。部品を影の木と `ua.css` で作るのは GA の後（機能計画 P5g） | M9-3C・M9-3B |
| **DN** | 確定したフレームは生きた DOM を読まず、書かない。要素の番号と作者の `id` は箱を作るときに確定して箱とシーンへ写し、`id` だけの変更も箱の変化として伝える。要素へ戻すのは入力を受け取る論理の側だけ。当たり判定は、描いた時刻の変形で答える | M9-3D・M9-4 |
| **DO** | 増分の費用は変わった量に比例させる。件数を増やした検証は、二次増加だけでなく「1 件の変更で組み直す箱・断片・シーンの層と確保量が総数に比例しない」ことも見る。残してよい総数に比例する処理は、塊ごとに集計した数の足し合わせだけ（決定 DH を補う） | M8-22・全段 |
| **DP** | 論理のスレッドの上の CSSOM の問い（`getBoundingClientRect`・`offset*`・`scroll*`）は、未反映の変更を確定してから答える（決定 CE ③ のとおり）。1 件の問いのために全体の索引を作らない | M8-21 |

### 1.4 CSS 回帰の監査結果（2026-12-08）

① 構造化値と ③ 派生値の残りは M9-3A/B、⑧ 補間は M9-4 で扱う。② 論理座標、④ 制約の入力、⑤ WPT 合格の分類、⑥ HTML 寸法と Bidi は M8 で対応した。⑦ 増分描画の既知の比較漏れは M9-1 で修正した。新たに確認した保持拒否の問題は §1.1 に分けた。

### 1.5 原則違反の監査結果（2026-12-10）

- ①〜④ 段組は M8-7 で `Fragmenter` に移行。⑦〜⑩ 単位・文字列の再解析・再利用の鍵・ベースライン等は M8-8/9 で是正した。
- ⑤ 描画に残るタグ参照は M9-3C ① で 0（決定 DM）、⑥ プロセス共有の例外は §3.2 の期限、⑪ UA シートの Minecraft 固有定義は M6a-3 で解消した。
- ⑫ 行の片の一括配列化は見込める削減が約 0.19 MB だったため見送った。⑬ 記録と現況の混在を避けるため、運用は §5 に従う。

<a id="performance-audit"></a>

### 1.6 性能監査と追加の仕様違反（2026-12-12）

測定条件と数値は [§4.5](#measurements)。**実測**は対象場面で観測した結果、**コード**は実装から分かる問題やリスクを示す。行番号は監査対象のコミットに対応する。

| 優先度・段 | 根拠 | 問題と調査箇所 |
| --- | --- | --- |
| 解消済み | [監査記録](archive/12_plan_implementation_notes.md#perf) | 計測条件、GPU 作業層、Grid、兄弟セレクタ、前回断片の照合、背景効果、スクロール、資源予算、成形、局所再計算を改善。残る場面は下記で追う |
| P1 [M9-5](#m9-5) | Chrome 対照 | 2026-12-14 の draw 比は直接のスクロール（GL）0.89〜1.05、ホイール 2.51〜2.70、静止中のアニメーション 3.53。M8-13 後の font-size（GL）は 3.03・1.52。残る費用は [M9-5](#m9-5)、条件は §4.4 |
| 測定済み [M6a-1](#m6a-1) | 入力負荷 | 静止後の不要な起床は解消。726 入力で最大滞留 716 件、最古の待ち 37.9 ms。主因はレイアウト。件数上限と入力の間引きは導入していない |
| P2 未割り当て | CPU 実測 | 層を保たない CPU の群の層（フィルター・混合）は画面の外の中身を描かないので、画面の縁のぼかしは外の中身を引けない（M9-2G で縁の画素の繰り返しにそろえた）。σ ≥ 96 の箱の近似は式との差 6〜11 |
| 解消済み | [M6a-6](#m6a-6) | 属性と文字の切り捨てを廃止。入力上限（既定 32 Mi 字）を超えると解析を断る |
| P1 [M9-5](#m9-5) | Chrome 対照（M8-14 で発見） | 要素あたりの解き方の費用: showcase の hover は解き直す要素が Chrome と同じ 2 つで、styleLayout は :core 0.14 ms・Chrome 0.007 ms（18.7〜20.7 倍。large-list の hover 1.89 倍も同じ根）。計測の窓（暖機 600 フレーム）では照合・カスケード・算出値の組み立て・補間の開始の判定が JIT の途中の段で動き、20 万フレーム回した後は 13〜14 µs（Chrome の約 2 倍）。前のフレームの算出値を使い回す（Chrome の matched properties cache。親の `Style ==` と掛かった規則の組を鍵に算出値を共有する）なら §2.3 に鍵を足す判断が要る。1 要素の仕事を削るだけで届くかはスパイクで決める |
| P1 [M9-5](#m9-5) | Chrome 対照（M8-14 で発見） | 行の前処理のやり直し: varied-list の幅の変更は :core 16.8 ms・Chrome 7.9 ms（2.12 倍）。幅が変われば 2,290 箱を組み直すのは Chrome も同じだが、レイアウト 17.1 ms の 81% は語の切り出し・語の幅・改行の機会の分類・行の高さの書体の選び（`TextRun.scan`・`TextRun.Metrics.of`）で、文字と書体が同じでも幅が変わるたびにやり直す。Chrome は inline items と成形の結果を幅に依らず持ち、改行だけをやり直す。IFC の箱 `==` を鍵に前処理を持つなら §2.3 と保持ヒープの予算（varied-list 13.5 MB）の判断が要る。以前の比 1.21 は、計測の駆動の間引きで殆どのフレームが幅を変えていなかった値（M8-14 で計測を直した） |
| P2 [M9-5](#m9-5) | Chrome 対照（M8-14 で発見） | 何も解き直さないフレームの固定の費用: 直接のスクロールは解き直し 0・組み直し 0 で、styleLayout は :core 5〜6 µs・Chrome 3 µs（1.97〜2.07 倍。60 Hz の 1 フレームの 0.04%）。箱の木と配置の入口の費用（台帳と規則の事実の読み・作業域の片付け） |
| 再現せず | [M9-2E](#m9-2e) | CPU の保持層で混合する子が消える事象は再現せず。`RetainedEffectsParityTest` で継続確認 |

<a id="wpt-audit"></a>

### 1.7 WPT の不合格の分類（2026-12-14）

`:core:wptTiers` の結果（2026-12-13・M9-2C ② の後）のうち、数える対象（JS を持たない reftest と layout。段 1 は 15,126 件・合格 9,315 件）の不合格を、テストと読み込むスタイルシートが使うプロパティ・セレクタ・@ 規則・関数の名前で分けた。名前の対応は `PropertySpecs` を正とした（`COVERAGE.md` の §3.3・§3.4 は古く、`safe`・`first`・`horizontal-tb` などを無いものに挙げる。作り直しは M6g ③）。値の単位、場合ごとの規則は分けていない。

| 区分 | 段 1 | 段 2 |
| --- | ---: | ---: |
| 実装済みの名前だけで書かれた不合格（既存の機能の不整合。値・規則の欠けを含む） | **4,563（79%）** | 452（53%） |
| 未実装のプロパティ・関数・@ 規則・セレクタを使う | 742 | 378 |
| SVG を含む・部分対応の名前を使う | 502 | 15 |
| 不合格の計 | 5,807 | 845 |

段 1 の不整合は少数の規則にまとまる。段ごとの割り当て（件数は直れば合格しうる上限。偶然の合格の入れ替わりを含む）:

| 段 | 主な系統 | 件数 |
| --- | --- | ---: |
| [M8-15](#m8-15) | 縦書きの絶対配置（abs-pos-non-replaced-vlr / vrl 224・-icb- 28）、CSS2/positioning、各整形の abspos、css-position の行の中の箱。§1.1 の P1 と同じ静的位置の誤りかを確かめる | 548 |
| [M8-16](#m8-16) | `::first-letter` の句読点 303、改行の規則（line-break の括弧類 117 ほか）、空白の処理 117、行の高さ、生成内容・カウンタ・マーカー | 1,105 |
| [M8-17](#m8-17) | `*-applies-to`（表の中の display ごとに全ての要素に効くかを試す 291 件。位置指定の分は M8-15 に数えた）、CSS2/tables（無名の箱 42・固定の表 14） | 367 |
| [M8-18](#m8-18) | CSS2/normal-flow 255（min/max の寸法）、aspect-ratio 99、contain-intrinsic-size、直交する書字方向の寸法、margin・float、css-overflow、css-ui | 886 |
| [M8-19](#m8-19) | css-grid/alignment 141（揃えによる大きさの変化 44 ほか）、css-flexbox 220（最小の大きさ・比率の画像・ベースライン）、grid-items・subgrid | 581 |
| [M9-3B](#m9-3b) | CSS2/backgrounds 218（background-position 105）、background-size 100、mask-image 63、枠・border-image、グラデーション、変形・フィルタ | 736 |
| [M7-8](#m7-8) | `@charset`・文字コード、CSS1、css-variables 55、css-color 60（古いシステム色の別名 23）、css-values、css-conditional、css-cascade | 323 |
| [M8-20](#m8-20) | 段 2: css-break 137・css-contain 123・css-anchor-position 119・css-multicol 34・css-ruby 17 | 452 |

残りは CSS2/bidi-text ほか 17 件。段 2 の css-shapes（`shape-outside` 202）と css-text-decor の未実装のプロパティは機能の追加で、[機能計画](ENGINE_FEATURE_PLAN.md) の範囲。分母のうち JS を走らせる script 2,122 件・reftest-script 2,553 件と crashtest 589 件は真合格に数えないが、段 1 の 45.7%（9,607 / 21,018）の分母には入る（主の指標は数えられる種類だけの率。§4.3）。数える対象の reftest と layout だけなら 61.6%。

<a id="structure-audit"></a>

### 1.8 構造の再監査（2026-12-15）

`0f71a918` を 2 つの独立した調査で調べた。**実測**は `StandaloneHost`・CPU 描画で再現したもの、**コード**は実装から分かるもの。時間は 1 回の実行の p50 で、交互 A/B ではない（伸び方だけを根拠にする）。再現のプログラムは残らないので、各段の初めに下の条件を自動テストへ移す。

| 優先度・段 | 根拠 | 再現条件と観測 |
| --- | --- | --- |
| 解消済み | [M9-3D](#m9-3d)・[M9-4](#m9-4) | フレーム確定後の DOM 変更、ID だけの更新、変形の補間と描画時刻の当たり判定を修正 |
| 解消済み | [M8-21](#m8-21) | 変更の直後の問い（高さを 20 → 70 に変えて読むと 20、足したばかりの要素は 0）と問いの費用（全層の索引の作り直し。16,000 行の表で `setScrollTop` と 1 フレームが 17.8 ms・9.6 MB → 0.066 ms・2.6 KB） |
| P1 [M8-22](#m8-22) | 実測 | 1 件の文字の変更が子の総数に比例（560px のスクロール容器。値は §4.4）。flex・grid・表は全体が 1 つの `FlowChunk` で鍵が無く、`FlexFlow`・`TableFlow` は全項目を、`SceneEmitter` は画面の外の子まで組み直す。ブロックの流れは塊で使い回す。表と flex は M8-22 で解消（2026-12-18。grid が残る） |
| 解消済み | [M6a-6](#m6a-6)・[M9-3B](#m9-3b) | DPR の伝播、候補画像の選択、動画の寿命、DOM の深さ上限を修正 |

[再現条件と計画の見直し](archive/12_plan_implementation_notes.md#structure-audit) を参照。描画時の CSS 再解析は M9-4、計測対象の追加は M6g-1、Chrome 比の未達場面は M9-5 で判定する。

<a id="contracts"></a>

## 2. アーキテクチャ原則と中間表現の契約（Engine v3.5）

### 2.1 8 つの設計原則（目標を含む）

1. **入力と出力の完全分離（不変の `LayoutFragment`）**: レイアウトは `(BoxNode, Style, ConstraintSpace) → 不変の LayoutFragment` の純粋関数とし（切り出した断片は `ConstraintSpace` の印 `BreakToken` を持ち、値等価で鍵に入る。断片化の再開の入力 `BlockBreakToken` は段組の容器の 1 回の組みの中だけで受け渡し、記憶にも次のフレームにも持ち越さない）、可変な途中状態を断片木に残さない。
2. **群で共有する型付き不変スタイル（M1 基盤＋構造化値）**: 継承性・利用箇所ごとの不変群（`InheritedStyle`・`BoxGeomStyle`・`VisualStyle` 等）を維持しつつ、生文字列の再パースを廃して構造化値・構造化 `CssColor`・簡約済み `calc()` を持つ。
3. **階層的・数値 ID の `DisplayScene`**: `SceneEmitter` が `(LayoutFragment, 最新の BoxNode)` から親相対の `DisplayScene` を構築し、動的値（スクロール・補間・`will-change`）は `PropertyTrees` に分離する。描画は DOM を読まない（要素の番号と `id` も箱で確定した値を読む。決定 DN。M9-3D）。
4. **単一のメモ化言語・プロセスグローバル状態ゼロ**: 変更検知の入口はビューに閉じた追記専用の `ChangeLedger` のみ。DOM の汚れ印（`DIRTY_*`）や版番号カウンタを禁止し、状態は全て 1 ビュー（`EngineView`）に閉じる。
5. **単一レンダラ・論理と描画の完全分離**: `:core` の単一経路（RHI + CPU）に統一し、`LogicLoop` が確定した不変 `RenderFrame` のみを描画スレッドが参照する。
6. **宣言的単一ソース＋Gradle 統合コード生成（M7 新設）**: CSS プロパティ定義を `PropertySpec` へ一元化し、スタイル群・型付き公開 API・検証・シリアライズの重複手編集をなくす。HTML の要素の扱いも要素定義の登録表 1 つから引く（決定 DM・M9-3C）。
7. **論理座標・IFC 全体成形・`BreakToken` 断片化（M8 新設）**: レイアウト内部を論理軸で統一し、インラインは IFC 全体で Bidi・空白・成形を解き、断片化は列ごとに前の列が返した再開の入力（`BlockBreakToken`）から上へ組む（`ColumnFlow`・`Fragmenter`。決定 CV）。
8. **型付き `DrawOps` と単一保持合成プロトコル（M9 新設）**: 描画命令から DOM/UI 荷物と部品の種類を除いて視覚プリミティブへ純化し、保持層プロトコルを `RetainedLayers` / `LayerStore` の 1 本へ統合する。

### 2.2 5 層の単方向アーキテクチャ（目標）

| 層 | 所有するもの | 境界 |
| --- | --- | --- |
| L5 ホスト・ビュー | `EngineView`、`LogicLoop`、入力、時刻、ホストサービス | 論理側が不変の `RenderFrame` を確定し、描画側へ渡す |
| L4 シーン・合成・描画 | `DisplayScene` 内の描画順と `PropertyTrees`、型付き命令、保持層 | 最新の箱と断片を受け取る。CPU・GL・Vulkan は共通の合成契約を使う |
| L3 レイアウト | 論理座標、`ConstraintSpace`、断片化、内在サイズ | 不変の `LayoutFragment` に未解決の配置情報を含める |
| L2 DOM・CSS・箱 | `ChangeLedger`、不変スタイル、`BoxNode`、`BoxExtras` | 対話状態から表示に必要な値を確定する。描画中に DOM へ戻らない |
| L1 基盤 | テキスト成形、メディア、ラスタ、3D、RHI | 上位のビューやレイアウトに依存しない |

現行の `PropertyTrees` は Scroll と Transform を持つ。Clip と Effect の参照を独立させるのは M9-2C。スクロール保持は M9-2F で補間の層と同じ保持層に統合した。

### 2.3 中間表現と記憶の予算

DOM の後、バックエンドの前に置く中間表現は **3 段（`BoxNode` → `LayoutFragment` → `DisplayScene`）** のまま維持する。表外の鍵や持ち越しを足す場合は先に本表と `cross-frame-state.txt` を更新する。M8-22 は flex・grid・表にも `FlowChunk` の鍵を持たせる。表の行の帯は L3 の行に書いた（2026-12-18）。flex・grid は着手の初めに書く。

| 層 | 中間表現 / 記憶 | 記憶の鍵 | 備考・更新予定 |
| :---: | :--- | :--- | :--- |
| **L2** | `BoxNode`（`layout` ビュー共有） | 凍結 `ChangeLedger` の `touches`＋親継承群 `==`＋`InheritanceRecipe` | 希少欄は `BoxExtras`（M7-4c。どれも持たない箱は共有の `NONE`）。項目の印は文脈の符号 `context` |
| **L2** | —（`StyleSource#sharing`） | 1 回の箱の木組立の間だけ `(親 Style ==, MatchedRules, hidden, 寸法容器 ==)` | 組立終了時に破棄（持ち越しなし） |
| **L3** | `LayoutFragment` / `ChunkedFlow` | `(BoxNode ==, ConstraintSpace 値等価, BreakToken 値等価)`・`FlowChunk.slots`(4)・`MinMaxSizes` は `(BoxNode ==, MinMaxContext 値等価)`（1 箱 2 文脈まで。文脈は箱自身の書字方向と宣言だけで鍵の欄に絞る〈直交フローの根は全欄・ブロックの寸法に % を持つ箱は使えるブロック寸法・他は捨てる〉。部分木の中身から親へ伝える印は読まない。M8-8 ③）。前回の候補は親の前回の断片の子の並びから `(節 ==, 疑似要素)` で引く（1 回の親の整形の作業域 `PriorChildren`。M8-12）。表の行の帯は `(BoxChunk ==, TableBand.Input 値等価)`（列の線・間隔・% の基準・方向・書字方向・使う枠線・上書きの行の高さ）。塊は行グループの子の塊と、行グループの外に続く行の塊。`rowspan` は行グループの端で切り、帯の外へ届く `rowspan` を持つ帯は次の帯とまとめて鍵を持たない。帯の要約 `TableBand`（格子の位置・列の寄与）は同じ塊で文脈が同じなら前回のものを使う（`FlowChunk#facts`。border-collapse の表は使わない。M8-22）。flex は箱の塊ごとの項目の要約 `FlexRun`（基準の大きさ・仮の主軸の大きさ・最小と最大・column の幅と内容の高さの断片。鍵 `(BoxChunk ==, FlexRun.Context 値等価)`〈内容の幅と高さ・方向・折り返し・`align-items`・legend・書字方向・ビューポート〉）と、塊から始まる行の区画（折り返さない容器は塊の全ての項目）の断片 `(BoxChunk ==, FlexSegment.Input 値等価)`〈区画の要約の参照 `==` と始まり・終わりの位置・区画が読む主軸の大きさ〈折り返す容器と row だけ〉・柔軟な長さを解いた主軸の大きさ〈解く余りがあるときだけ〉・容器で 1 つの置く値 `Place`〈行の交差軸の大きさとベースライン・揃えの余り〉・横の始点〉。縦に積む位置は流れの `chunkY` が持つ（前の項目が伸びた区画は組み直さない）。前回の要約との対応は塊の並びの突き合わせ（追えないときだけ表）。`order` を使う容器は並べ替えた 32 項目ずつで鍵を持たない。grid は箱の塊ごとの項目の要約 `GridRun`（項目・線の指定を解いた位置とまたぐ数・共有する軸。鍵 `(BoxChunk ==, GridRun.Context 値等価)`〈線の名前・明示的なトラックの数・legend・書字方向〉）、塊の配置 `GridPlaced`（鍵 `(GridRun ==, GridPlaced.Key 値等価)`〈自動配置のカーソル・前の塊から終わりのカーソルの後ろへはみ出す占有・前の暗黙のトラックの数・固定する軸の数・流れの向き〉。`order`・dense・自動配置の主軸の明示の位置・`auto-fit`・サブグリッドとして測る容器は鍵を持たず、全てを 1 つの占有表で置く）、列の寄与 `GridCols`（鍵 `(GridPlaced ==, GridCols.Key 値等価)`〈寄与の文脈・行の定義・間隔〉。1 本の列だけの項目はトラックごとの最大へ畳み、またぐ項目とサブグリッドは項目のまま）、塊から始まる行の帯（前の塊の項目がまたがる行は次の帯とまとめる）の断片 `(BoxChunk ==, GridBand.Input)`〈帯の列の寄与の `==`・始まりと終わりの位置と行・容器の値 `GridBand.Frame`〈列の寸法と位置・内容の幅と高さ・間隔・揃え・方向・書字方向・ビューポート〉・帯の行の定義〉。行を全体で解く容器（鍵の無い配置・列の向きの自動配置・高さの確定・fr と % の行・サブグリッド・直交する項目・高さの上限と下限で内側の高さが内容と違う）は帯を 1 つにし、内側の高さも鍵に入れる | 書字方向・`edgeBasis`・置換要素文脈を含む。`percentHeightBase` と `availableBlockSize` は読む子だけに渡す。直交根と `@position-try` はリサイズで無効化。段組の再開入力 `BlockBreakToken`、`Fragmenter#nestMemo`、`ColumnFlow` の試行結果はその組み立て内だけで使う |
| **L4a** | `DisplayScene` / `PropertyTrees` | 断片と最新の箱の同一性、`FlowChunk` の同一性、窓・更新範囲、受け取った経路の `OofRoute.same` | 到達範囲 `SceneLayer.reach` も共有。M9-2A/C では Top Layer の順序と継承する空間参照が変われば該当出力を更新する。フレーム内 ID だけで前回と照合しない。経路を次の子の箱で分けた表 `OofRouteTable` と差し込みの作業域 `OofOrder` は 1 つの層の子を組む間だけ（M9-2B。記憶ではない） |
| **L4b** | `RetainedLayers` / `LayerStore` | `Layerization.Shape`（キー列・スケール列）、DPR、`LayerDamage`。背景は要素 ID ごと。`RetainRefusal` は直近 1 件の理由・形・入力（背景色、根の分離、予算の空き）・範囲を持つ | 形が値等価で入力が同じ、かつ差分が全面でなく拒否範囲に重ならない間だけ拒否を再利用。置き場には拒否を記録しない |
| **L4b** | `ScrollLayerization` | 変形の木の層割り・スクロール量が 0 でないコンテナの層の列・根の層を参照一致で 1 層だけ記憶。`ScrollLayering.together` もここで判定 | 中身の鍵はコンテナの補間の鍵の符号を反転。窓は 64px 単位と 1/256 画素の端数で表し、`LayerStore.shift` でずらす。`ScrolledContent` はフレーム内限定 |
| **L4a** | 背景効果の依存範囲（M9-2I） | 変わった効果: 新旧のシーンの層と当該フレームの空間参照（`SceneDamage` が対にした層・下りない部分木は子孫の印 `backdropBelow` の道）。変わらない効果: 走査器の記録 `BackdropRecord`（M3g-9。要素 ID ごとの読む範囲） | 新しい記憶は足さない。記録は描き直した範囲に掛かるものを持ち越さない（消えた・動いた要素の古い記録を残さない）。読む幅の式は `LayerEffects.backdropReachOf` の 1 か所 |
| **L4b** | 作業テクスチャ（`GpuWorkLayers`。M9-2H。予算は毎フレーム `min(既定 512 MiB, 面の予算の空き)`。M9-2J） | 物理寸法（使う範囲を 64px 刻みで切り上げ。主の描画先と同じ寸法はそのまま）。形式は RGBA8 の描画先だけ | 使用中・空き・GPU の完了待ちを分けて持つ。使う範囲を毎回 `GpuTexture.use` で設定し、前の画素を前提にしない（グループを開くたびに消す）。空きは 8 フレーム使わなければ閉じ、閉じた層は `framesInFlight` のフレームの後まで会計に残す |
| **L4b** | 資源の勘定（`ResourcePool`・`ResourceAccount`。M9-2J） | 鍵なし（値の会計だけ: 描画器ごとの分類のバイト・最大・確保と回収の回数・削られた印） | 予算はホストが作ったもの（プロセスに 1 つの状態ではない。渡されない面は自分だけの上限の無い予算）。書くのと返すのは描画器の描くスレッドだけで、予算は持ち主を起こすだけ |
| **L5** | 起床条件（M6a-1） | ビューごとの未処理入力、確定フレーム、補間、次の期限 | 論理側が状態を公開する。照会は読み取り専用 |
| **L4c** | `HostContentCollector` | `(PropertyTrees ==, 聞くホスト ==)` | 実装済み |
| **L1** | `TextMemo` | 書体 `==`、文字列、整形指定 | 成形結果または未成形の幅を保持。語は範囲で引き、外れたときだけ文字列を作る |
| **L1** | `DeclarationMemo` / `RuleSet` / `paintMemo`・`Style#transitions` | （プロパティ添字、字句） / `RuleSet ==` / `Style ==` | 遷移の組はスタイルごとに 1 回解く |
| **L1** | `OtShaper.FaceLayout#lookups` | `OtShaper.Request` 値等価（文字体系、言語、GSUB の札と値、GPOS の値） | 面ごと 64 件で空にする。`Plan` は必要な字形の集合を持つ。lookup ごとの要約と GDEF のマーク集合は書体表の不変の値 |
| **L1** | `SelectorQueryCache` | セレクタの文字列 | 文書の `InteractionState` が持ち、256 件で空にする |

*(注: `RELAYOUT` 時の `StyleSource.history`・アンカーの `ANCHOR` 履歴・`StackingMotion` の `MOTION` は「記憶」ではなく論理側が `BoxNode` へ渡すフレーム入力であり、描画側はその不変値を読むだけである。)*

### 2.4 今の実装の要点

境界ごとの入力と責務を示す。詳細は [実装・検証記録](archive/12_plan_implementation_notes.md#contracts) を参照。

| 経路 | 現行の実装と注意点 |
| --- | --- |
| モジュール | `:core`・`:core-gl`・`:core-lwjgl` は Java 21。`:mod` は Java 21・NeoForge 1.21.1。`:core-desktop` と `:core-vulkan` は Java 25 |
| MOD との境界 | 依存は `:mod` → `:core` 系。互いのファイルをパスで読まない。Minecraft 固有の定義・資源・設定は MOD に置く。内部型の利用は `mod-internal-imports.txt` で追い、M6f で公開 API に移す |
| フレーム | `EngineView` → 凍結した `ChangeLedger` → `LogicLoop` → `V3Frame` → `RenderFrame`。ホストは `RenderFrame.at` で描いた値を `EngineView#noteDrawn` で通知し、カーソルと当たり判定がその時刻の変形を読む |
| 補間 | 持ち手はビューに 1 つ: 書き手 `StyleAnimator`（`core.css`）がスタイルの解決の段で始動を決め（始動判定は `TransitionStarts`）、再スタイルで動かすプロパティの項（要素・疑似要素ごとの遷移とキーフレーム。端は型付きの `MotionValue`）と描画の側のチャネル（不透明度・変形・文字色・背景色）の曲線 `MotionCurve`（`ChannelCurves` が作る）を同じ時刻で 1 つの不変の表 `MotionTable` に載せ、フレームの確定で公開する（`InteractionState#motionTable`。どのスレッドからも読める）。フレームの外の組み立てが始めた補間は次のフレームの時刻に始める（保留の開始）。描画・重ねの文脈は公開した表を時刻で引き（`ViewMotion` → `MotionFrame`・`StackingMotion`）、文書から外れた節の項と曲線は捨てる（M9-4） |
| 画像・SVG | 取得側が復号し、箱を作るときに `ViewImages` から画像を選び、`ReplacedInput`・`LayerImages`・`SvgSnapshot` に写す。寸法・描画・当たり判定で候補を共有。画像の到着や参照先の変更で参照元を更新する。EXIF の向きは保存寸法と分ける |
| ビューポート | `FragmentPipeline#restyleWith` がルートと寸法に依存する要素を更新。DPR だけが変われば候補画像とシーンの描画項目を更新し、メディア条件が変われば全体を再計算する |
| ビューポートのスクロール | 箱を作るときに `ViewportOverflow` がルートの `overflow`（`visible` で `contain: paint` が無ければ body の値）をビューポートへ伝え（`visible` は `auto`、`clip` は `hidden`。`Style#viewportX`・`viewportY`）、伝えた要素の使用値は `visible`。文書の根の箱（`BoxRole.DOCUMENT`）はビューポートの大きさのスクロールコンテナで、量は内側の箱と同じ `ScrollState` に文書の節の 1 項目で持つ。番号 0 の根の層は `DisplayScene#scrollerOf` が節で引く。根の子の `fixed` は `ScrollTree.place` が留め、深い位置の `fixed` は `OofRouter` が基準 `OofBase` を付けてビューポートから置く。中身は内側の箱と同じ保持層（M9-2F）で、鍵は `ScrollLayering.VIEWPORT_CONTENT_KEY`、層にできるかは `ViewportContent#eligible` が値で決める（ビューポートに留まる `fixed` の層〈`ViewportContent#pinned`〉が中身の全部の後に描かれること）。留まる層は走査が中身の節の外に置く（`SceneTraversal#outsideContent`）。層にできない文書と、ほかに保持層のある文書は見える帯の全面の描き直し。口は `Document#getScrollingElement`・`getScrollX`・`getScrollY`・`scrollTo`・`scrollBy` とキー（`ScrollInput#key`）。`scroll` イベントは受け手のある箱にだけ作る。ホストは `EngineView#setViewportScrollbars` でスクロールバーを隠せる（WPT の撮影は隠す） |
| スタイル | `PropertySpecs` → 生成した型・文法 → `CompiledDeclarations` → 不変のスタイル群。`Storage.VALUE` は `TypedValues` で宣言ごとに 1 回解く。寸法に依存する長さは式で持ち、各型が箱の寸法で px に解く。整数は `long`、auto は `Style.NO_INTEGER` |
| 節の識別 | 箱は作るときに節の番号（`BoxNode#number`・文書の外は `paintHandle` が 0）と鍵（作者の `id` か節が持つ派生鍵 `~番号` の文字列の参照。文字の節は番号から作る）と使い捨ての節の印を写し、箱を使い回す照合（`sameIdentity`。生成した箱も持ち主で照らす）に入れる。レイアウトの入力の照合には入れない（読み手は最新の箱を読む）。`SceneLayer` の `nodeId`・`key()`・`paintHandle()` と補間の鍵 `StackingMotion#keyOf` は箱から読む。層の `node` は論理の側だけが使う不透明な参照（番号の再利用で取り違えない）。スクロール量の写し `ScrollOffsets` は論理の側の `common.ScrollState` が番号を写して作り、描画は番号で層を引いて `node ==` で照らす。補間の表 `MotionTable` のチャネルの曲線は番号の鍵と節の参照を持ち、節の番号が鍵と違えば（外した・番号を振り直した）読まない（M9-3D・M9-4 ⑦・決定 DN） |
| 箱 | `InvalidationSets` と `InvalidationScope` で変更範囲を決める（`:has()` の先行する兄弟は `+` の段の数 `precedingSpan`。M7-7）。兄弟を対象にする `:has()` の照合は相対セレクタの形で候補を絞り、単純な `~` は 1 回の組み立ての作業域 `SiblingHasScan` を使う。希少な入力は `BoxExtras` に閉じ、置換要素には `ReplacedInput.Kind` を渡す。`::first-letter` は持ち主の `BoxExtras.firstLetter` から、箱を作るときに流れ（`flow`）で最初の文字を文字の箱と残りに分ける（`FirstLetterBoxes`。道の上の箱は流れだけ替えた写しで元の箱 `original` を持ち、`children` と DOM の対応は変えない。M8-16） |
| レイアウト | `LogicalBox`、`BoxSizing`、`Baselines` が軸・寸法・基準線を決める。段組は `ColumnFlow` と `Fragmenter`。アンカーの位置指定と物理座標の変換境界を維持する。Grid の自動配置は `GridOccupancy`（lane ごとの 64 位置のビット列。dense は幅・位置ごとに入らない lane の次を覚える）。空の `auto-fit` は全て空でも潰し、線は潰す前の番号で解いて写す（M8-11）。前回の子の断片は `PriorChildren` で引く（グリッド・流れの外の箱・段組のスパナー。順に当たれば 1 回、外れたら鍵の表を 1 度。ブロックの流れは `BlockFlow.Cursor`、表は `TablePriors`、flex と grid は容器の整形の作業域 `FlexChunks`・`GridChunks`〈前回の塊の要約の突き合わせは共通の `ChunkPriors`〉。M8-12）。表・flex・grid は箱の塊ごとの要約と区画（表の行の帯 `TableBand`、flex の項目の要約 `FlexRun` と行の区画 `FlexSegment`、grid の要約 `GridRun`・配置 `GridPlaced`・列の寄与 `GridCols` と行の帯 `GridBand`）を `FlowChunk` にして、容器全体の結果は要約の足し合わせで決める（M8-22）。grid の自動配置は塊ごとに前の塊の終わりのカーソルとはみ出す占有から続ける |
| 行と書体 | `InlineItemsBuilder`、`InlineBidi`、`InlineLineBuilder` が行を作り、`OtShaper` が成形する。描画側で再度並べ替えない。折り返しの機会は `LineBreaker`（UAX #14）で、字のクラスは ASCII の表と Unicode の LineBreak.txt から生成した区間の表 `LineBreakClasses`（`line-break.txt`。生成は `scripts/GenLineBreakTable.java`）で引き、`line-break` の厳しさ（`StyleFacts#lineBreak`）で CJ・IN と和文の約物の扱いを変える（M8-16）。要素の境目をまたいで割れない並びは、行を組む側が文字の項目の後ろへ続く分の幅（`LineContinuation`。間の箱の端を含み、末のぶら下がる空白を除く）を最後の語と一緒に入るかに数えて、まとめて次の行へ送る（戻して組み直さない）。行末にぶら下がる空白（最後に置いた語の末の分）は揃えと両端揃えの幅に数えない（折り返した行と畳む空白では無条件、保つ空白の強制の改行の前では入らない分だけ）。成形は要求ごとの `OtShaper.Plan`（lookup の並びと、当たるために並びに要る字形: 1 字で当たる lookup の最初の字と GDEF のマークの和＋2 字以上を照らす lookup ごとの 2 つの集合）で、どの lookup も当たらない並びを成形せず字ごとの経路で測る（大きさに依らない）。掛ける側は lookup ごとの要約 `GlyphDigest` に無い字で副表を引かない（M8-13）。書体の記憶 `positionMemo` の値は成形した並び `ShapedText` か成形しない並び `Plain`（幅と、描く側が求めた送り位置）で、行を組む側は語の範囲のまま引く（`FontFace#advance(text, start, end, style)`） |
| OOF | 子の断片の未解決の位置指定は、親が子を置いた位置で `Pending.lift` して一度だけ上へ渡す（行の原子は `InlineSpans.liftAtoms`。決定 DD）。描画先が異なれば `OofPath` → `OofRouter` → `OofRoute` で渡す（5 項以上は表 `OofRouteTable`、差し込みは `OofOrder`。M9-2B）。道はインラインの箱・原子・sticky を通り `display: contents` を飛ばす（置くのは `OofHosting`）。間の層が動く項は位置の基準 `OofBase` を持ち、たどる側が置いた層の子の原点を `OofBases` で渡して `ScrollTree.place` が置く（M9-2C ①）。置く層は道の上の重ねの文脈か、後に位置指定の中身を描くかもしれない兄弟がある最も内側の段（`OofRouter.laterMayPaint`。フレックス・グリッドの項目は常に）。道の途中の OOF は、その箱が置かれた層を通る道に組み替える（M9-2C ②）。現行の制限は §1.1 |
| Top Layer | 所属と順序は対話状態 `InteractionChains` だけが決める（積むたびに通し番号。文書から外すと出る）。箱の `BoxExtras.topLayer` に写し、`SceneLayer` は所属の印と順の数（Top Layer の層では表示順の番号）を持つ。描画と当たり判定は `SceneLayer.compareStackOrder` で同じ順に並べる。`ua.css` の最大 z-index は無い（決定 DE） |
| 描画命令 | 部品は図形・文字・枠に分解する。置換内容は `ItemContent`、SVG の画素は `RasterImage`、切り出しは `ImageCrop` に持つ。属性表 `events` と文字列への埋め込みは廃止。背景・マスクの敷き詰めは格子を持つ 1 項目 |
| 描画と合成 | CPU は `DamageRegion` の重ならない領域ごとに描く。GPU は `GpuLayerBatch` で重ならない不透明度だけの兄弟をまとめ、`GpuWorkLayers` で物理寸法を 64px 単位にそろえて再利用する。GL の上下反転は画面への出力時だけ |
| 部分描画 | `SceneDamage` と `BackdropRecord` が背景効果の参照範囲を反映する。スクロールと補間は同じ保持経路を使い、層の出入りでも新旧の範囲を更新。拒否と再利用の条件は §2.3 |
| 背景とマスク | キャンバスの背景はルートを基準にビューポートへ描く。根が合成効果を持つ場合は根のグループ内で描く。空のマスクは子孫も隠し、`mask-composite` の add 以外は CPU で合成する |
| 層割りと費用 | `MovingLayers`（変形の木の値）が曲線の節の層と祖先の印を持ち、層割り `Layerization` は同じ値から曲線の道（`Paths`。層割りを求められたときに 1 度だけ下りる）を読み、曲線を持たない保つ層（スクロールの中身・`will-change`）の錨への道は `LayerPaths` に持つ（走査はどちらの道も描く範囲の外で飛ばさず、保つ層の中身は層の描き直す範囲でたどる `childCull`。M9-2K）。保つ値打ちは層ごとの型付きの入力 `LayerWorth`（`LayerCost` の画素の種類 9 と項目の数）に置き場の重み `LayerCost.Weights`（CPU・GPU。`LayerStore#costWeights`）を掛けて決める（`Layerization#promoted`）。`SceneLayer` の印は自分を描く `hasSelf`（大きさか外側の影）と節を出す `hasNode`（それか効果・変形・補間）に分け、走査と効果の判定は `hasNode` を読む（M9-2G） |
| CSSOM の問い | `BoxLayoutQuery` は面 `Frame`（シーンと木とシート）を問いごとに `EngineView#queryFrame` から受け取り、シーンも索引も持たない。論理のスレッドの上（呼び手のスレッドで回す論理が空いていれば呼び手も。`LogicLoop#read`）では、台帳にスクロール量以外の変更・全体の組み直しの要求・採用した規則の変化があれば、フレームと同じ経路 `buildPending` で組んでから今の面を渡す。MutationObserver・`scroll` イベント・時刻で進む補間・確定はフレームに残し、観測者への知らせは次のフレームが 1 度渡す（`notifyLayout`）。ホストは `builtAhead` を起床の条件に入れる。ほかのスレッドには確定したフレームの面を渡す。要素の位置は `SceneQuery#locate` が根から節の番号の範囲（`SceneChunk#nodeLo`・`SceneLayer#nodeLo`）で絞った道で引く（組んでいないチャンクは箱の木で絞る）。CSSOM のスクロールの口はホイールと同じスクロール量だけの更新（M8-21） |
| 起床と論理のキュー | `LogicLoop` は入れた仕事の数（`pendingWork`。フレームの頼み `postFrame` は数えない）・長さ・待ち時間・処理時間（`stats`）を持ち、値を読むだけの問い（`read`）は仕事を入れない。仕事を片付けるたびに（どちらの実行器でも）ホストが起床の条件 `Wake`（今フレームが要るか・いちばん早いタイマーの期限とその時計）と答え（フォーカス・IME のキャレット）を公開し、`onWake` の口で眠っている窓を起こす。`needsFrame`・`untilWakeMs` は描画の側・`pendingWork`・`Wake` だけを読む。窓（`WindowedView`）は要るときだけフレームを頼み、`WindowApp` は窓のうちいちばん早い起床まで眠る（上限 1 秒は知らせの漏れへの保険）。画像と書体の到着も知らせる（M6a-1） |
| ビューの文脈と寿命 | `EngineSurface` が持つ `EngineContext` を論理・並列処理・非同期取得・描画で共有する。書体の目録は不変、登録と解決はビュー単位。UI の購読は mount または文書の `AbortSignal` で終了し、導出状態は購読者がいる間だけ元を購読する |
| 資源の予算 | 面は `EnderEngine.resourceBudget` の予算（`common.EngineBudget` が `core.paint.budget.ResourcePool` を包む）に描画器ごとの `ResourceAccount` を開き、作り直した描画器も同じ予算で数える。置き場の上限は `ResourceAccount#headroom`（CPU の見積もりは `cpu.screen` に数えた画面を除いて比べる）、削られたら `starve`。GPU の会計は `GpuResources`。返すのは `RenderBackend#reclaim`（描くスレッド・フレームの外。`EngineSurface#frame`・`WindowedView#tick`・`render` の初め）。描画先・アトラス・画像・合成のタイルは返さない分類で、返す求めの理由にしない。GPU の描画器は作り直す CPU の部品へ字形の記憶を引き継ぐ（M9-2J） |
| 要素の定義 | `ElementRegistry#of` が標準とホストの定義を引き、`BoxNode.def` → `SceneLayer.def` と渡す。既定のスタイルは `ua.css`。配置・描画・当たり判定はタグ名を読まない |
| 当たり判定・ホイール | `SceneHitTest` が描画の逆順を走査し、ホイールではスクロール候補を列挙する。`ClipScope` は通常の子に親、絶対・固定配置に包含ブロックのクリップを渡す。Top Layer は継承しない。スクロールバーの順は `ScrollbarOrder.firstEscaper`、入力固有の条件は候補の選択時に判定 |

<a id="phases"></a>

## 3. 再編成ロードマップ（唯一の優先順位表）

### 3.0 完了済みフェーズ要約

| Phase | 内容・主な成果 | 退避先 |
| :--- | :--- | :--- |
| **M0〜M2c** | 新ゲート先行設置、`Style` 型付き不変群化、不変 `LayoutFragment` 導入、旧 `LayoutBox` 経路削除（経路数 `1`） | `archive/07`・付録 7 |
| **M3a〜M3d** | MOD 旧レンダラ削除、`DisplayScene`＋`DrawOps`＋`SceneWalker` 統一、`multicol` 断片化、`PropertyTrees` と `StyleMotion` | 付録 7・`archive/09` |
| **M4・M5** | `EngineView` 分離と `UiView` 解体、DOM 整理・`HtmlNode` 分割・1,000 行超クラス `0`・非局所変更時の再利用 | 付録 7・`archive/09` |
| **M3g** | 層割り `Layerization`・64×64 疎/L1 タイル合成・ゼロ確保 `PixelBlend`/縮小 `Blur`/`GradientRamp`・効果内側層・`backdrop-filter`・GPU 保持層・`will-change`（showcase 実時間 `13.7 ms`・保持ヒープ差 `+2.9 MB`・WPT 回帰 4 本修正） | `archive/09` |
| **M3f（1〜6,9a/9b）** | 汚れ印・版番号・可変 static 除去・スタイル共有・`LogicLoop` 論理/描画スレッド分離（`:core` と `:mod`） | `archive/09` |
| **M6b・M6e・M6i・M6c/d/j 完了分** | 純 Java SFNT 書体、動画 SPI と分離器＋OS デコーダ（DLL 削除・FFM 版）、`WindowSystem`、Win32 FFM（DPI/IME/`app-region`/`WindowControls`/WGL）、Vulkan FFM、`:core-lwjgl` 化、Wayland CPU/自前枠/EGL/Vulkan | `archive/09` |
| **M3f 残・M7-0** | 補間継続、取得側での画像復号、GC と構造ゲートの適正化 | 記録 11 |
| **M7・M8-1〜9** | CSS 生成・無効化、論理座標、行・書体、段組、グリッド・表。2026-12-11 に当時の M8 ゲート通過 | 記録 11 |
| **M9-1・M9-2 ①** | 祖先クリップ、根の合成、影、カリング、差分、GPU での兄弟の合成、OOF を途中の重ねの文脈へ渡す処理 | 記録 11・§2.4 |

<a id="roadmap"></a>

### 3.1 残作業の優先順位

**番号順に実施する。** 「独立」の段は並行可能。M6a-2〜5 は表の順を守り、改名は段の途中に挟まない（決定 DL）。M8-22 は表・flex・grid の WPT 修正に先行する。alpha の前提は [§3.6](#ga) に従い、M6a-7 は追加の公開条件にしない。共通判定は [§4.1](#checks)。

| 順 | 段 | 成果と完了の判定 | 状態 |
| ---: | --- | --- | --- |
| 1 | [M6g-0](#m6g-0) | 比較条件・再現文書・測定区間を固定し、開発機で初期値を採る | 完了（2026-12-13） |
| 2 | [M8-10](#m8-10) | 子断片の配置情報を親に渡す。対象の消失・重複が 0 | 完了（2026-12-13） |
| 3 | [M9-2A](#m9-2a) | Top Layer の所属・順序を一元化。CSS 整数の精度を保持 | 完了（2026-12-13） |
| 4 | [M9-2H](#m9-2h) | GPU 作業層の寸法別再利用・予算判定・回収を一元化 | 完了（2026-12-13） |
| 5 | [M8-11](#m8-11) | Grid の dense 探索を改善し、空の auto-fit 列とグリッド線を修正 | 完了（2026-12-13） |
| 6 | [M7-7](#m7-7) | 兄弟を対象にする `:has()` の無効化と候補探索を改善 | 完了（2026-12-13） |
| 7 | [M8-12](#m8-12) | 前回断片との照合を共通化。順序変更時も先頭からの再探索を解消 | 完了（2026-12-13） |
| 8 | [M9-2B](#m9-2b) | 経路の振り分けと計測。兄弟数に対する二次探索・二次確保を解消 | 完了（2026-12-13） |
| 9 | [M9-2C](#m9-2c) | 位置・効果と描画順を分離。深い OOF、インライン、sticky の欠落を修正 | 完了（2026-12-13） |
| 10 | [M9-3A](#m9-3a) | 合成と費用判定に必要な視覚値を型付きにする | 完了（2026-12-13） |
| 11 | [M9-2D](#m9-2d) | 描画・ヒット・ホイールで順序とクリップの決定元を共有 | 完了（2026-12-13） |
| 12 | [M9-2I](#m9-2i) | 背景効果の依存範囲を伝播し、無関係な全面再描画を解消 | 完了（2026-12-13） |
| 13 | [M9-2E](#m9-2e) | CPU/GPU の保持拒否と再評価を共通化。入力の履歴による誤った拒否を解消 | 完了（2026-12-13） |
| 14 | [M9-2F](#m9-2f) | スクロールを共通の保持層に移し、旧 2 型を削除 | 完了（2026-12-14） |
| 15 | [M9-2J](#m9-2j) | CPU・GPU と複数ビューの資源予算、低メモリ時の回収を統合 | 完了（2026-12-14） |
| 16 | [M9-2G](#m9-2g) | 重複走査を削減。CPU/GPU 別の費用モデルと座標境界を確定 | 完了（2026-12-14） |
| 17 | [M9-3C](#m9-3c) | 要素定義の登録表を作り、標準とホストの要素を同じ形で登録する。描画・当たり判定・レイアウトの要素の名前の読みと、描画命令の部品の種類を 0 にする（決定 DM） | 完了（2026-12-14） |
| 18 | [M9-2K](#m9-2k) | スクロール・補間・字形の描く費用（Chrome 比の draw）を内訳から削り、`scrolllive` の退行を戻す | 完了（2026-12-14） |
| 19 | [M8-13](#m8-13) | 文字サイズ変更の一時確保と計算を測定し、支配的な箇所を削減 | 完了（2026-12-15） |
| 20 | [M8-14](#m8-14) | hover・幅・文字の変更で解き直す要素と組み直す箱を減らす（Chrome 比の styleLayout） | 完了（2026-12-15） |
| 21 | [M9-3D](#m9-3d) | 確定したフレームから DOM への参照をなくす。番号と `id` を箱で確定し、`id` だけの変更も伝える（決定 DN） | 完了（2026-12-15） |
| 22 | [M6a-6](#m6a-6) | 公開の面の欠陥: DPR の伝播、動画の寿命と起床、文字の切り捨て、夜間の WPT 全件 | 完了（2026-12-15） |
| 23 | [M9-3B](#m9-3b) | 視覚値と描画命令を型付きにし、画像の選択を一元化する | ほぼ完了。HTML の `transform-box` と異なる出所の画像の向きが残る |
| 24 | [M9-4](#m9-4) | 補間をビューに集約し、描画時の CSS 再解析を解消する | **完了**（2026-12-17。①〜⑦。描画の再解析 0・補間の所有者 1） |
| 25 | [M8-23](#m8-23) | 窓より長い文書の全体（ビューポート）をスクロールする。ルート・body の `overflow` をビューポートへ伝え、ホイール・キー・アンカー・`scrollTo` で動かし、`fixed` を留め `sticky` を貼る。内側のスクロールの箱と同じ保持層・当たり判定の道に乗せる | **完了**（2026-12-18。①〜⑤。中身の保持層で `page-card-grid-3000` 5.92 → 1.84 ms） |
| 26 | [M6a-7](#m6a-7) | 重複実装を削除・整理する。17 件の採否を記録し、統合した処理の旧定義と呼び出しを残さない | **完了**（2026-12-18。17 件を統合、うち 3 件は一部を理由つきで維持。96 組 → 80 組） |
| 27 | [M8-21](#m8-21) | CSSOM の問いが未反映の変更を確定してから答え、全体の索引を作らない（決定 DP） | **完了**（2026-12-18。表 16,000 行の `setScrollTop` と問いと 1 フレーム 17.8 → 0.066 ms） |
| 28 | [M6g-1](#m6g-1) | 計測の補強: 実効 DPR・画素・位置の照合、表・grid・flex の場面、低性能 PC での初回の測定 | **完了**（2026-12-18。71 場面の照合が全て一致。低性能 PC は同日に初回の測定、§4.6） |
| 29 | [M8-22](#m8-22) | flex・grid・表を塊ごとに使い回し、1 件の変更の費用を総数から切り離す（決定 DO） | **完了**（2026-12-19。16,000 件の 1 件の文字の変更は表 2.36 ms・flex 2.91 ms・grid 2.90 ms。`surface_test.html` の 6 行を締めた。低性能 PC の取り直しは実機で） |
| 30 | [M8-15](#m8-15) | 流れの外の箱の静的位置と縦書きの絶対配置（§1.1 の P1・WPT 548 件） | **完了**（2026-12-19。WPT 段 1 +302・段 2 +6・後退 0。縦書きの abs-pos 207 / 283） |
| 31 | [M8-16](#m8-16) | 行と文字の整形の不整合（`::first-letter`・改行・空白・行の高さ。WPT 1,105 件） | 進行中（① `::first-letter`・② 行分割クラスの全表と `line-break`・③ 要素の境目をまたぐ割れない並び・④ ぶら下がる空白の揃え・⑤ `break-spaces` の割れる所 済み 2026-12-19。WPT 段 1 +557・段 2 +2） |
| 32 | [M8-17](#m8-17) | 表と表の中の display（applies-to・無名の箱。WPT 367 件） | 未着手 |
| 33 | [M8-18](#m8-18) | ブロックの寸法・比率・直交する書字方向（WPT 886 件） | 未着手 |
| 34 | [M8-19](#m8-19) | flex と grid の揃えと最小の大きさ（WPT 581 件） | 未着手 |
| 35 | [M7-8](#m7-8) | CSS の構文・値・カスケードの不整合（WPT 323 件） | 未着手 |
| 36 | [M8-20](#m8-20) | 段 2 の断片化・包含・錨の不整合（WPT 452 件） | 未着手 |
| 37 | [M9-5](#m9-5) | Chrome 比 1.15 倍を超える残りの場面を内訳から削る（§4.6 の GA の条件） | 未着手 |
| 38 | [M6a・f・j・g・h](#ga) | alpha の公開・公開 API・Wayland・WPT・安全検証・GA。段ごとの前提は §3.6 | 一部完了 |
| 独立 | [M6a-0](#views) | ビューごとの資源と寿命を分離。M9 と独立して先行可能。M6a の前提 | 完了（2026-12-13） |
| 独立 | [M6a-1](#m6a-1) | 静止時の起床、タイマー、入力滞留を改善。M6a-0 と独立して先行可能。M6a の前提 | 完了（2026-12-14） |
| 独立 | [M6a-2](#m6a-2) | core と MOD が互いのファイルを読む結合を断ち、MOD が使う core の内部の型を減らすだけの台帳にする | 完了（2026-12-13） |
| 独立 | [M6a-3](#m6a-3) | Minecraft 固有の要素・CSS・書体・名前空間・設定を MOD へ移す。CSS は MOD が渡す利用者のスタイルシート。前提は M6a-2 | 完了（2026-12-13） |
| 独立 | [M6a-4](#m6a-4) | Bulix への改名と成果物の構成。M9 を待たず、短く並行作業を止めて 1 組のコミットで行う。前提は M6a-3 | 未着手（並行。段の途中に挟まない） |
| 独立 | [M6a-5](#m6a-5) | エンジンを `bulixengine/bulix` へ切り出す。§3.6 の条件がそろったとき（M9・GA を待たない） | 未着手 |

<a id="exceptions"></a>

### 3.2 凍結した例外

M3f と M7-0 の移行は完了した。下表は `static-state-classification.txt` にあるプロセス共有の一時的な記憶。追加せず、最後の読み手を移した段で削除する。

| 例外 | 中身 | 消す段 |
| :--- | :--- | :---: |
| `CssSyntax#VALUE_CACHE` | 値の文字列から字句の木を引く（256 件・512 字まで）。単純撤去では `costGate` の 7 行が 5〜24% 退行。型付き値、style 属性、単位と色の解決、補間、変形、変数置換、メディア条件の各読み手を字句の木に移してから外す | M9-3B・M9-4 |

<a id="fixes"></a>

### 3.3 M7　CSS の生成・照合・無効化

M7-1〜6 は完了。CSS の追加は `PropertySpecs` を起点にする。M9-2A の整数、M9-3A/B の視覚値、M9-4 の補間は、文法・生成先の格納型・算出値・シリアライズ・下流の読み手を一組で検査する。生成物への手修正を禁止する。

<a id="m7-7"></a>

#### M7-7　兄弟を対象にする `:has()` の探索

**完了**　兄弟の探索範囲と無効化をそろえ、単純な `~` の再探索を `SiblingHasScan` で削減した。 [実装・検証記録](archive/12_plan_implementation_notes.md#m7-7)

<a id="m7-8"></a>

#### M7-8　CSS の構文・値・カスケードの不整合

[§1.7](#wpt-audit) の段 1 で、実装済みの名前だけで書かれた構文・値の系統（323 件）を直す。進め方と完了の判定は [M8-15〜20 の共通](#m8-wpt) に従う。

- **系統**　CSS2/syntax 66（`@charset` 34・文字コード 8）、CSS2/css1 56、css-variables 55（宣言・参照・`@supports` の中の参照）、css-color 60（古いシステム色の別名 deprecated-sameas 23）、css-values 29、css-conditional 20、css-cascade 9、CSS2 の lang・属性の既定値のセレクタ。
- **文法の変更**　`PropertySpecs` と文法の表を起点にし、生成物を手で直さない。文法を変えたら `WptParsingRatchetTest` に加えて `:core:wptTiers` も回す（文法の厳しさの変更は reftest を落とすことがある）。

**完了条件**　M8-15〜20 の共通に加え、構文・算出値の合格（§4.3）が後退しない。

### 3.4 M8　配置の正しさとレイアウト費用

<a id="m8-10"></a>

#### M8-10　行内の子断片から未解決の配置情報を渡す

**完了**　原子的インライン内の未解決の子も、配置確定後に `Pending.lift` で包含ブロックへ一度だけ渡す。描画順と効果は M9-2C で対応した。 [実装・検証記録](archive/12_plan_implementation_notes.md#m8-10)

<a id="m8-11"></a>

#### M8-11　Grid の占有表現・dense 配置・auto-fit

**完了**　`GridOccupancy` で dense の探索を改善し、全列が空の auto-fit でも線番号を維持して空の列と間隔を折り畳む。 [実装・検証記録](archive/12_plan_implementation_notes.md#m8-11)

<a id="m8-12"></a>

#### M8-12　前回の子断片を探す処理

**完了**　`PriorChildren` で親の整形中に前回の子を照合し、並べ替え時の先頭からの再探索を解消した。 [実装・検証記録](archive/12_plan_implementation_notes.md#m8-12)

<a id="m8-13"></a>

#### M8-13　全体の文字サイズ変更と短寿命の確保

**完了**　必要な字形を使って成形を省き、語の幅を範囲で取得する。Arial の交互測定で 171 → 27.9 ms。GL の走査は M9-5 で扱う。 [実装・検証記録](archive/12_plan_implementation_notes.md#m8-13)

<a id="m8-14"></a>

#### M8-14　局所操作で解き直す要素と組み直す箱

**完了**　再計算する要素数が全測定場面で Chrome と一致。hover の要素単価、幅変更時の行の前処理、スクロールの固定費は M9-5 に引き継ぐ。 [実装・検証記録](archive/12_plan_implementation_notes.md#m8-14)

<a id="m8-wpt"></a>

#### M8-15〜20 の共通（WPT の不整合）

[§1.7](#wpt-audit) の系統を段ごとに直す。件数は直れば合格しうる上限で、目標の値にしない。

- **再現が先**　系統ごとに代表の 1 例を、独立に決めた期待値（位置・大きさ・色）の単体テストにする。`-Pwpt.diag` の画像で試験と参照の差を確かめ、書体（Ahem・システムの書体）や画像の読み込みの差と分ける。
- **直し方**　最初に情報が失われた境界で直す（§5 の 2）。規則が 1 つ（Unicode の分類、仕様の式）なら表や式の決定元を 1 か所にする。
- **判定**　直した後に `:core:wptTiers` の全件を回し、新規合格と後退を別々に記録する（相殺しない。偶然の合格が外れたら §4.1 のとおり試験と参照の画像を残す）。`WptSmokeTest`・ゴールデン・`FrameOracle` を緑に保ち、`regression-catalog.txt` に 1 行足す。

**完了条件（各段）**　段に挙げた系統ごとに、原因と直した境界、WPT の増減を記録する。残った系統は原因を書いて次の段か機能計画へ回す。後退 0。

<a id="m8-15"></a>

#### M8-15　流れの外の箱の静的位置と縦書きの絶対配置

- **系統（548 件）**　css-writing-modes の abs-pos-non-replaced-vlr / vrl 224・-icb- 28、CSS2/positioning（absolute-replaced-width / height 36・absolute-non-replaced-width 10 ほか）、css-align/abspos、css-grid/abspos、css-flexbox/abspos、css-position（行の中の箱 11・static-position 9）。
- **完了（2026-12-19）**　縦書きの系統の多くは §1.1 の P1 と同じ静的位置の誤りではなく、UA の余白（`p` の `margin: 1em 0`）が物理のプロパティで縦書きの文書の余白の辺がずれていたことと、宣言した `height:auto` を inset の間に伸ばさなかった（高さの `fit-content` などを算出値で `auto` に書き換えた偶然の合格に隠れていた）ことだった。直した境界: ①行の組み立て（`LineOof`）が静的位置を行の揃え・float を避けた端・文字の後ろ（元の `display` がインライン。ブロック水準の箱は行の始め、文字の後ろなら次の行）で決め、rtl では箱の右端を合わせる（`OutOfFlow.Pending#at`）。OOF だけでは流れを混ぜた道にせず行を分けない ②塊の流れ（`FlowChunk#leadPending`）が先頭の子の前の静的位置を塊の位置で動かさない ③`BoxSizing` の inset の間の高さ（宣言した `auto` は伸ばす・置換要素は伸ばさない）と rtl の過剰制約（`left` を無視） ④算出値で高さの内在のキーワードを書き換える処理（`ValueComputer#computeBlockSizeKeywords`）を消した ⑤`ua.css` の余白を論理プロパティにした（作業表の論理の宣言を疎な列 `LogicalDecls` にし、継承し直しの印を親の書字方向だけに依る `WRITING` に分けて、確保と解き直しを増やさない）。WPT 段 1 は +302（css-writing-modes +241・CSS2 +36・css-position +10・css-borders +6・css-grid +4・css-text +4・css-box +1）、段 2 は +6、後退 0。[実装・検証記録](archive/12_plan_implementation_notes.md#m8-15)
- **残り（原因つきで回す）**　縦書きの abs-pos は 76 件が残る: `-icb-` 24 件は `<object>` で HTML の文書を埋め込む（未実装の要素。機能計画）、ルートが vertical-rl の約 25 件は初期の包含ブロックが横書きのまま（ルートの書字方向をビューポートへ伝え、スクロールの原点を右にする。[M8-18](#m8-18) の書字方向の伝播）、`orthogonal-root-resize-icb` 7 件はリサイズの後の直交するルート。css-align/abspos（`justify-self`・`align-self` を inset のある箱に効かせる）と flex・grid の静的位置の揃え（`flex-abspos-staticpos-align-self` ほか）は [M8-19](#m8-19)。`OutOfFlow.layout` の rtl は包含ブロックでなく箱の `direction` で判断する近似が残る。

<a id="m8-16"></a>

#### M8-16　行と文字の整形の不整合

- **系統（1,105 件）**　`::first-letter` の句読点 303（Unicode の Ps・Pe・Pi・Pf・Po を最初の文字の前後に含める）、改行の規則（css-text/i18n の line-break の開き・閉じ括弧類 117、line-breaking 23、word-break、hyphens）、空白の処理（css-text/white-space 96・CSS2/text 21）、text-align・text-transform・shaping、行の高さ（CSS2/linebox 46）、生成内容・カウンタ・マーカー（CSS2/generated-content・lists・css-lists・css-pseudo）。css-overflow/line-clamp の 24 件は `-webkit-line-clamp` を使う。`-webkit-` の互換は段に入れない方針（tiers.txt）なので、分母から外すかは M6g ② で決め、この段では直さない。
- 行分割が変わると画素のゴールデンが変わる。書き直しは人が確かめる。
- **① `::first-letter`（完了 2026-12-19）**　名前だけ知っていて描かず（`PseudoNames` の描かない擬似要素）、規則を宣言しても何も変わらなかった。直した境界は箱の木: 持ち主（ブロックの容器）の `BoxExtras.firstLetter` に、最初の文字を持つ文字の親の箱から継いだスタイルを置き（CSS Pseudo 4 §3.6）、箱を作るときに流れ（`flow`）で最初の文字を文字の箱（`Pseudo.FIRST_LETTER`。浮かせればブロック）と残りの文字に分ける（`FirstLetterBoxes`）。分けた道の上の箱は流れだけを替えた写しで、元の箱（`original`）を持ち、前回の流れの同じ位置の写しを元・スタイル・文字が同じなら使い回す（§2.3 の箱の木の持ち越しの中。新しい鍵は無い）。最初の文字は前の句読点と空白・書記素のまとまり（旗・結合文字、ヴィラーマで続く子音）・後ろの句読点（開き括弧とダッシュを除く。後ろの空白は句読点が続くときだけ）。行の無いブロック・`<br>`・原子のインライン・置換要素・flex・grid・表の容器の後ろでは探さない。WPT 段 1 +340（CSS2 +319〈first-letter-punctuation 300 ほか〉・css-pseudo +14・css-grid +3・selectors +3・css-display +1）・段 2 +1。偶然の合格が 1 本外れた: `css-pseudo/first-letter-background-image` は前は文字の箱が無く背景が描かれず合っていた。今は背景の画像の層の右端（x=17 の 1 列）が覆いの割合で混ざり（70,255,70 と 0,255,0）、色の塗りは画素に揃えるので合わない。背景の描画の側（M9-3B）。`<script>` の印の 2 本は外れた（数えない）。[実装・検証記録](archive/12_plan_implementation_notes.md#m8-16)
- **② 行分割クラスの全表と `line-break`（完了 2026-12-19）**　行分割クラス（UAX #14）は和文の括弧・約物の数十字だけを手で並べ、表に無い括弧（`⟨`・`⦅`・`﹙`・半角の `｢` ほか）と閉じの約物を英字として扱っていたので、開き括弧の後ろ・閉じ括弧の手前で割った（css-text/i18n の line-break-opclns 117 本）。直した境界は字の分類: `scripts/GenLineBreakTable.java` が Unicode 15.0 の LineBreak.txt（`scripts/unicode/`。JDK 21 の `Character` と同じ版）から区間の表（`line-break.txt`。1,466 行）を作り、`LineBreakClasses` が初めて引いたときに読んで二分探索で引く（ASCII は従来の表）。使い分けないクラスは畳み、CJ と IN は `line-break` で扱いが変わるので残す。LB30 の東アジア幅の除外は U+2329 と U+2E80〜U+FFFF（U+FD3F を除く）で判定する。`line-break` は無かった（構文で捨てていた）: `auto`・`strict` は CJ を NS、`normal`・`loose` は CJ を ID にして 〜・゠ の手前でも割り、`loose` は踊り字・中点の約物・リーダーの間・幅の広い接尾と接頭の記号・ID の後ろの ‐・– でも割る。`anywhere` は書記素のまとまりごとに割る。WPT 段 1 +168（css-text +168: i18n +117・line-break +38・white-space +7・word-break +2・text-align +1、構文 +3）、構文・算出値 6,509 → 6,524、後退 0（途中で ‐・– を `normal` でも割って 4 本落としたのを直した）。仕様が「和文・中文なら」とする規則は内容の言語を見ずに当てる。[実装・検証記録](archive/12_plan_implementation_notes.md#m8-16)
- **③ 要素の境目をまたぐ割れない並び（完了 2026-12-19）**　行の組み立ては流れの節（文字の項目）ごとに語を置き、前の節の最後の語と次の節の頭の間で割れないとき、前の語を置いた後で次の節の頭が入らないと分かっても戻せず、次の節の頭が行からはみ出した（`文文文文<span>ぁ</span>` の strict で ぁ がはみ出す。`a bbb<span>ccc</span>` も同じ）。直した境界は行を組む側の「最後の語と一緒に入る分」: 閉じる箱の終了端（`trail`）と並べて、文字の項目の後ろへ割れずに続く分の幅（`LineContinuation#width`）を数える（巻き戻して組み直さない。費用は項目ごとに次の機会までの 1 語）。続く分は後ろの文字の項目の最初の機会（空白・割れる所・保った改行とタブ・原子・`<br>`・区間の境目）までの幅と、間で開く・閉じる箱の端（負の margin を含む）の和から、末の行末にぶら下がる空白（U+3000 ほかの空白区切りを含む）を除いたもの。`overflow-wrap` で語の中を割る位置には数えない（続く分も後で割れる）。WPT 段 1 +25（css-text +21: line-break の strict 11・normal 8・i18n の opclns 1・word-break 1、CSS2 +4: インラインの margin と padding の `c5502`・`c5504`・`c5507`・`c5509` の `-000`）・段 2 +1（`text-emphasis-punctuation-1`）・後退 0（途中で保った改行・箱の端・ぶら下がる空白・overflow-wrap を数え違えて 10 本落としたのを直した）。`<script>` の印 +4（text-spacing-trim、数えない）。実文書のゴールデンは `guidebook.md` の表の 1 セルで `<code>` の後ろに続く読点が `<code>` と一緒に次の行へ移った（前はセルの端からはみ出していた）。[実装・検証記録](archive/12_plan_implementation_notes.md#m8-16)
- **④ ぶら下がる空白の揃え（完了 2026-12-19）**　行の揃え（`LineAlign#offset`）と両端揃えに渡す行の幅は、置いた片の右端から畳む空白（`trailingSpace`）だけを引いていて、`pre-wrap` の語の片に含む末の空白を数えていた。CSS Text 3 §4.1.3 の段階 II では、`pre-wrap` の折り返した行の末の空白は無条件に、強制の改行の前の空白は条件つき（入らない分だけ）にぶら下がり、ぶら下がる字は揃えに数えない（§7.1）。直した境界は行を閉じる時の揃えの幅: 語を置くときに語の末のぶら下がる幅（`TextRun.hangOf`。畳む空白では U+3000 ほかの空白区切り）と置き終えた x を覚え、行の終わりがその x のままなら（後ろに箱の端や原子が無い）揃えの幅から引く。`break-spaces` はぶら下がらない。WPT 段 1 +11（css-text/white-space: pre-wrap-align-center-001・-002・end-001・right-001・-002・start-002・pre-wrap-012・-013・-019・white-space-pre-wrap-justify-001・-003）・後退 0。ゴールデンは変わらない。[実装・検証記録](archive/12_plan_implementation_notes.md#m8-16)
- **⑤ `break-spaces` の割れる所（完了 2026-12-19）**　`white-space: break-spaces` で割れるのは保った空白の後ろだけ（空白の間を含む。CSS Text 3 §3）で、最初の空白の手前では `overflow-wrap` のほかは割らず、行末の空白はぶら下がらずにはみ出す。語を切る `TextRun#preserved` が語を最初の空白の手前で切っていたので、空白の手前が割れる所になり、`XX XX` の幅 2ch で空白だけの行ができた。直した境界は語の切り方: 語は最初の空白まで（空白を含む）とし、続く空白は 1 字ずつの語（間で割れる）。WPT 段 1 +13（css-text/white-space の break-spaces-002・-003・-007・-010・-before-first-char-001〜003・-014・-with-overflow-wrap-001・-002・-with-word-break-001、overflow-wrap-anywhere-002・break-word-002）・後退 0。ゴールデンは変わらない。[実装・検証記録](archive/12_plan_implementation_notes.md#m8-16)
- **⑥ 行の高さ 0 の字形（完了 2026-12-19）**　`line-height: 0`（単位と符号の違う 0 の 30 本）の行の字形を描かなかった。行の箱は高さ 0 でも、字形は行の箱を切らずにはみ出して描く（CSS 2.2 §10.8.1）。文字の層は大きさ（`w × h`）が 0 だと自分を描かない層（`SceneLayerProps` の「自分を描くか」）になり、錨も命令も作らず、包含矩形も断片の高さ（0）と余白 2px だけで、字形ごと消えた。直した境界は層の「自分を描くか」: 文字の層は幅があれば高さ 0 でも描く（命令の塗る範囲は字の高さの余白を持つので、包含矩形も字形を含み、描くフレームのカリングで落ちない）。大きさ 0 の箱の背景は従来どおり描かない。WPT 段 1 +34（CSS2/linebox の line-height-002 ほか 0 の 30 本・line-height-bleed-001・-002・line-height-oof-descendants-001、css-display の `display-contents-text-only-content-properties`・css-pseudo の `marker-content-010`）。偶然の合格が 1 本外れた: `css-fonts/font-size-adjust-zero-2` は `font-size-adjust: 0`（使う字の大きさが 0）を確かめるが、`font-size-adjust` は構文も無い未実装で、前は同じ `span` の `line-height: 0` で字形が消えて合っていた（css-fonts の段）。ゴールデンは変わらない。[実装・検証記録](archive/12_plan_implementation_notes.md#m8-16)
- **⑦ 入らない行のはみ出す向きとキャプションの幅（完了 2026-12-19）**　入らない行は `text-align` に依らず始めに揃え、終わりの側へはみ出す（CSS Text 3 §7.1。ltr は右へ、rtl は左へ）。`LineAlign#offset` は揃えのずれを 0 で止めていたので、rtl の入らない行も左端から置かれて右へはみ出した（css-lists の `list-style-type-string-002` の参照は幅 0・rtl の inline-block で文字を左へはみ出させる）。直した境界は揃えのずれ: 入らない行は rtl なら `lineW - width`（負）、ltr なら 0。これで表の幅の不具合が表に出た: 表を組むときの幅は列だけから決め、キャプションの最小内容幅（CAPMIN。CSS Tables 3 §3.9.3）は内在サイズ（`computeMinMaxSizes`）だけが数えていたので、中身の無い表の rtl のキャプションが幅 0 に詰まって左へ消えた（`unicode-bidi-applies-to-015`）。`TableFlow#layout` で表の幅を CAPMIN 以上にした（固定の表も。Blink と同じ）。WPT 段 1 +9（CSS2: `absolute-non-replaced-width-021`〜`-024`・`padding-right-applies-to-015`・`padding-top-applies-to-015`・`text-align-white-space-005`、css-lists: `list-style-type-string-002`、css-pseudo: `marker-content-012`）。偶然の合格が 1 本外れた（段 2）: `css-contain/contain-size-011` は `contain: size` のキャプション（中身を内在サイズに数えない）を確かめるが、size 封じ込めの内在サイズは未実装で（`contain-intrinsic-size` と合わせて [M8-20](#m8-20)）、前はキャプションが幅 0 に詰まって文字が隠れて合っていた。ゴールデンは変わらない。[実装・検証記録](archive/12_plan_implementation_notes.md#m8-16)
- **⑥ の残り**　CSS2/linebox の不合格は 9 本: vertical-align 4（`vertical-align-121`・`-applies-to-008`・`-baseline-003`・`-negative-leading-001`）・inline-formatting-context 2・`empty-inline-003`・`inline-box-002`・`baseline-block-with-overflow-001`。
- **②〜⑤ の残り**　`line-break: anywhere` の 5 本・`line-breaking` 24 本・word-break 32 本は未調査。空白の残りは `break-spaces` の 7 本（タブ 4・U+3000 3）・`textarea` の 11 本・`trailing-space-and-text-alignment` の 10 本（`textarea` の中）・`text-wrap: balance` の 7 本・`white-space-intrinsic-size` の 4 本ほか（css-text/white-space の不合格は 83 本）。
- **① の残り**　`first-letter-with-quote`（`<q>` の引用符を生成しない。UA の擬似要素の規則は足さないので要素の側で）・`first-letter-hi-001`・`-002`（デーヴァナーガリーの結合子音のまとまり）・`font-synthesis-*-first-letter` 3 本・`first-letter-exclude-inline-child-marker`・`first-letter-background-image`（上）。

<a id="m8-17"></a>

#### M8-17　表と表の中の display

- **系統（367 件）**　`*-applies-to`（CSS2 の backgrounds・borders・fonts・normal-flow などの「全ての要素に効く」を display の値ごとに試す。`table`・`table-column`・`table-*-group`・`table-caption` が多い）、CSS2/tables（table-anonymous-objects 42・fixed-table-layout 14）、css-tables。
- 表の中の箱（列・列の群・行の群）の背景と枠の描く順、無名の箱の生成を CSS 2.2 §17 に合わせる。描く側の変更は M9 の型（`SceneLayer.values()`）を読むだけにする。

<a id="m8-18"></a>

#### M8-18　ブロックの寸法・比率・直交する書字方向

- **系統（886 件）**　CSS2/normal-flow 255（min / max の height・width、%、置換要素）、css-sizing（aspect-ratio 99・contain-intrinsic-size 30・intrinsic-percent-replaced 17）、CSS2/margin-padding-clear、float、css-writing-modes の直交する流れの寸法（sizing-orthog 系）・body からの書字方向の伝播 20・フォーム部品 58、css-overflow、css-ui（box-sizing 19・outline 12）。
- 寸法と基準線の式は `BoxSizing` と `Baselines` に集める（§4.4）。整形ごとに式を写さない。

<a id="m8-19"></a>

#### M8-19　flex と grid の揃えと最小の大きさ

- **系統（581 件）**　css-grid/alignment 141（揃えによる大きさの変化 44・auto の margin・self-baseline 23）、css-flexbox 220（最小の幅・高さ 23・比率を持つ画像 19・ベースライン）、css-grid の grid-items 51・subgrid 33・layout-algorithm 26、css-align。
- 揃えの値（`safe`・`first`・`last` ほか）は実装済み。値ごとの式と、揃えが寸法の解決（stretch の有無）に戻る所を確かめる。

<a id="m8-20"></a>

#### M8-20　段 2 の断片化・包含・錨の不整合

- **系統（452 件）**　css-break 137（overflow-clip 13・transform 13・flexbox 23）、css-contain 123（contain-layout-ink-overflow ほか）、css-anchor-position 119（段組の中の錨 12 ほか）、css-multicol 34、css-ruby 17。
- size 封じ込めの内在サイズ（中身を数えない・`contain-intrinsic-size`）は未実装（`contain-intrinsic-*` は算出値だけ）。M8-16 ⑦ でキャプションの幅が最小内容幅を数えるようになり、偶然合っていた `contain-size-011` が落ちた。ruby の注記（`<rt>`）の配置は未実装。`793eda80`（M9-3C ①）で `display: ruby` が block から inline になり中身を描くようになって、試験と参照の両方が描かなかった偶然の一致で合っていた `ruby-base-different-size`・`ruby-bidi-004`（段 2）・`letter-spacing-212`（段 1）が落ちた（2026-12-15 に二分探索で特定。描いた絵で確かめた）。注記の配置を入れてこの 3 本を戻す。
- css-shapes（`shape-outside` 202）と css-text-decor の未実装のプロパティは機能の追加なので、ここに入れない（[機能計画](ENGINE_FEATURE_PLAN.md)）。

<a id="m8-21"></a>

#### M8-21　変更の直後の位置の問い

[§1.8](#structure-audit) の CSSOM の 2 件を直す（決定 DP）。

1. **確定してから答える**　論理のスレッドの上の問いは、台帳に変更があれば再スタイルとレイアウトを済ませてから答える。フレームの初めと同じ 1 本の経路を使い、問いのための別の経路を作らない。補間の開始・観測者への知らせ・確定（`commitFrame`）はフレームに残し、2 度起こさない。シーンまで組むか断片から答えるかは、初めにスパイクで決める。
2. **変更が無ければ仕事をしない**　続けて読む問いで再スタイル・レイアウトが 0。ほかのスレッドからの問いは、今までどおり確定したフレームから答える。
3. **道で引く**　要素 1 件の位置は `SceneQuery.locate` と同じく親からの道で求め、全層の索引 `BoxLayoutQuery#index` を消す。段組などで 1 つの要素が複数の断片になる場合も同じ答えにする。

**完了条件**　ハンドラ・タイマー・仕事の中で、変更・追加・削除・スクロールの直後の値が次のフレームの後の値と一致する（`offset*`・`scroll*`・`offsetParent`・変形・段組を含む）。読みと書きを交互に並べても全組みと一致する（`FrameOracle`）。`setScrollTop`・`getBoundingClientRect` の 1 件の費用と確保が、行の総数に比例しない。

**到達点（2026-12-18。完了）**　スパイクの判定: 断片から答えるとシーンの位置の規則（スクロール・sticky・流れの外の基準・変形）を写すことになるので、シーンまで組む（フレームと同じ 1 本の経路 `EngineView#buildPending`）。①論理のスレッドの問いは、台帳にスクロール量以外の変更があれば組んでから答える。フレームの外の組み立てなので、始めた補間は次のフレームの時刻に 1 度だけ始まり（保留の開始。M9-4 ⑦）、観測者へは次のフレームが 1 度知らせ、確定もフレームが行う（ホストの起床の条件 `builtAhead`）。②変更が無い問い・スクロール量だけの変化の後の問いは組まない（位置は今のスクロール量の木で読む）。ほかのスレッドは確定したフレームの面から答える。③全層の索引（`BoxLayoutQuery#index`・`SceneQuery#indexElements`）を消し、`SceneQuery#locate` が節の番号の範囲で絞った道で引く。段組の断片も同じ道を最後までたどる（`locateAll`）。あわせて CSSOM のスクロールの口がシーンを作り直させていた印（`FrameRequests` のスクロール以外の位置の更新）を消し、ホイールと同じスクロール量だけの更新にした。HEAD と交互 A/B（3 回の中央値）で 16,000 行の表の `setScrollTop`・`getBoundingClientRect`・1 フレームは 17.77 → **0.066 ms**・9.57 MB → **2.6 KB**、1 行の高さの変更と問いと 1 フレームは 47.8 → 34.1 ms（残りは表の組み直しで M8-22）。試験は `CssomAfterChangeTest`（仕事の中の変更・追加・削除・`offsetParent`・変形・スクロール・段組・観測者と確定・遷移・ほかのスレッド・読み書きを交互に並べて一から組んだ面と照合・1,000 行と 16,000 行の確保）。[実装の記録](archive/12_plan_implementation_notes.md#m8-21)

<a id="m8-22"></a>

#### M8-22　flex・grid・表を塊ごとに使い回す

[§1.8](#structure-audit) の増分の費用を直す（決定 DO）。ブロックの流れの `BoxChunk`・`FlowChunk ==` と同じ仕組みに載せ、整形ごとの新しいキャッシュや使い回せるかの述語を足さない（§5 の 2・3）。

1. **塊の境界**　表は行、折り返す flex は行、grid は行の帯、折り返さない flex は項目の連なり。`rowspan`・複数の行にまたがる項目は境界をまたがせない。境界と鍵を §2.3 に書いてから実装する。
2. **全体の結果を分ける**　列の幅・行の高さ・伸縮・揃えの結果を不変の値にし、塊の入力にする。塊ごとの寄与（列ごとの最小・最大、伸縮の基準の和）は塊の箱が同じなら前の値を使い、全体ではその足し合わせだけを行う。結果が変わらなければ他の塊の断片をそのまま使う。位置だけがずれる塊は、置く位置だけを替える。
3. **描画**　`SceneEmitter` は断片の塊を鍵にシーンの塊を使い回し、見える範囲の塊だけを組む（今は flex・grid・表の塊に鍵が無く、窓も効かない）。表の行・列の背景（`TablePartBackground`）も見える行だけをたどる。
4. 列の幅が変わる、`border-collapse` の隣の枠が変わるなど、全体に効く変更は従来どおり全てを組み直す。表の差が最も大きいので表から始める。時間の目標は内訳を測って決める。
5. **補間する寸法**　`surface_test.html` の進み具合の帯（`@keyframes` で `width` を動かす flex の項目。M9-4 ⑦ で読み込み時に始まるようになった）は、1 本の補間で flex の列を毎フレーム組み直し、レイアウト 78 KB・描画の木 37 KB/フレームを確保する（`costGate` の `surface_test.html` の 6 行。2026-12-17 の基準はこの費用を含む）。塊の使い回しで動いた項目の塊だけを組み、終えたら 6 行を締める。

**完了条件**　1,000・4,000・16,000 件の表・grid・flex で、1 件の文字の変更と hover のときに組み直す箱・断片・シーンの層の数と確保量が総数に比例しない。件数の番人と `costGate` の行を足し、変異で落ちることを確かめる。挿入・削除・並べ替え・`rowspan`・`border-collapse`・幅の変更・書字方向で `FrameOracle` と一致する。`memoryAndLatencyGate` の保持ヒープの上限内。WPT の後退 0。

**到達点（2026-12-18。表まで）**　**塊と鍵**: 行グループの子の塊（`BoxChunk`。32 行）と、行グループの外に続く行の塊を帯（`TableRows.Band`）にし、帯の要約 `TableBand`（格子の位置・セルの最小と最大の寄与・列の % と指定の幅）を塊ごとに作る。列の幅は要約の足し合わせ（`TableColumns#contributions`）。帯の断片は `TableBandLayout` が `FlowChunk`（`source` = 塊・`input` = 全体の結果 `TableBand.Input`・`facts` = 要約と自然な行の高さ）に組み、`(source ==, input 値等価)` なら前回の帯を使う。余った高さを行へ配るときだけ全ての行の高さを鍵へ入れる。行グループの断片は帯を塊に持つ `ChunkedFlow` で、シーンは他の流れと同じく塊で使い回し、窓の外の帯を組まない（行・行グループの背景もセルの層を持つ帯だけをたどる）。`TableBoxes.fixup` は空白だけの文字を塊ごとに除き、前回の塊を使い回す（以前は行の数の並びを毎回作り直して塊の同一性を失った）。`rowspan` は従来どおり行グループの端で切る（HTML の表の処理の規則）ので、帯は行グループの中で閉じる。**費用**: 560px の容器の表で 1 件の文字の変更の 1 フレーム（CPU 描画・HEAD と交互 3 回の中央値）は 1,000 / 4,000 / 16,000 行で 5.76 / 13.7 / 55.9 → **1.52 / 1.54 / 2.36 ms**、確保 4.16 / 15.5 / 62.2 → **0.25 / 0.26 / 0.36 MB**。残る塊の数に比例する費用は帯ごとの要約の照合と置き直し（決定 DO が許す足し合わせ）。**残り**: border-collapse の表は枠線を全体で解き直すので要約を使い回さない。表の内在サイズ（縮む幅の文脈）はセルの数に比例。**試験**: `TableBandReuseTest`（160 行の表に 120 回の挿入・削除・並べ替え・`rowspan`〈帯の外へ届く値と 0〉・`colspan`・border-collapse・幅・高さ・rtl・縦書き・潰した行・見出しと脚注・流れの外の子孫を当て、一から組んだ断片とシーンと照合。帯の鍵から列の線を外す変異で落ちる）・`TableWindowTest`（窓の外を組まない表の画素が全部組んだ表と一致）・`ItemCountScalingTest`（1,000 行と 16,000 行の文字の変更と hover で、整形した箱・組んだ層・確保が総数に比例しない。帯を毎回組み直す変異で確保が 1.7 → 22.4 MB になり落ちる）。WPT 段 1 の後退 0・新しい合格 4。ゴールデンは `item_block_test.html` の項目の数だけ変わった（窓の外の表の行を組まない。画素と当たり判定は同じ）。[実装の記録](archive/12_plan_implementation_notes.md#m8-22)

**到達点（2026-12-18。flex）**　**塊と鍵**: 箱の塊ごとに項目の要約 `FlexRun`（基準の大きさ・仮の主軸の大きさ・最小と最大・伸縮の係数・余白・column の幅）を作り、鍵 `(BoxChunk ==, FlexRun.Context)` で使い回す。行の区画 `FlexSegment`（折り返す容器は塊から始まる行、折り返さない容器は塊の項目）は 2 段で、測る段（解いた主軸の大きさで測り、行の自然な交差軸の大きさを数える）と置く段（容器で 1 つの `Place` と横の始点）に分け、断片は `(BoxChunk ==, FlexSegment.Input)` で使い回す。容器全体の結果（行の分け目・柔軟な長さ・行の交差軸の大きさ・揃えの余り）は要約と区画の要約の足し合わせ。縦に積む位置は流れの `chunkY` が持つので、前の項目が伸びた区画は組み直さず置き直すだけ。柔軟な長さを解く余りのある折り返さない容器は全ての項目を解く（全体に効く変更）。`order` を使う容器は並べ替えた 32 項目ずつで鍵を持たない。シーンは表と同じく塊で使い回し、窓の外の塊を組まない（前回のシーンの塊は並びの突き合わせ `SceneNodes.ChunkIndex` で引き、塊が 1 つの流れははみ出しを塊ごとに数えない）。小さな容器の 1 回の整形の確保は作業域 1 つ（`FlexChunks`）に寄せ、塊・区画が 1 つなら配列を作らない（区画の鍵 `FlexSegment.Input` が測る段の要約〈`FlexStats`〉も持つ。容器の値 `Frame`・置く値 `Place` は前回と同じ値なら前回の記録を使う）。`costGate` の確保は全ての行が許容の内で、窓で組まない項目の数と下がった 5 行を締めた（`surface_test.html` の文字・スクロールは前の版の +2〜3%〈脱出解析で消える量の差を含む〉）。**費用**: 560px の容器で 1 件の文字の変更の 1 フレーム（CPU 描画・前の版と交互 3 回の中央値）は、縦の flex 1,000 / 4,000 / 16,000 件で 1.76 / 3.08 / 9.72 → **1.19 / 1.44 / 2.91 ms**・確保 0.41 / 1.49 / 5.85 → **0.07 / 0.10 / 0.22 MB**、折り返す flex（幅 90px）で 1.14 / 2.75 / 9.20 → **0.59 / 1.27 / 2.63 ms**・0.50 / 1.62 / 6.14 → **0.08 / 0.11 / 0.23 MB**。残る塊の数に比例する費用は区画ごとの鍵の照合と置き直し（16,000 件で約 150 B/塊）。**試験**: `FlexChunkReuseTest`（170 項目の flex を row・column・wrap から始めて 120 回ずつ、文字・挿入・削除・並べ替え・`order`・折り返し・逆順・`wrap-reverse`・rtl・ベースライン・auto 余白・伸縮・`align-content`・高さの上限のある縦の折り返し・縦書き・流れの外の子を当て、一から組んだ断片とシーンと照合。横の始点を鍵から外す変異は 1 歩目で落ちる。1 項目の変更で組み直す区画は 1 つ〈折り返す容器はまたぐ行の区画を含め 2 つ〉、高さの変わった項目の後ろは置き直すだけ、全体に効く変更は全て組み直す）・`ItemCountScalingTest`（縦の flex と折り返す flex を足した。区画を毎回組み直す変異で確保が 0.74 → 10.9 MB になり落ちる）。`RealDocumentFramesTest` の増分と作り直しの比べ合いは画面に掛かる項目だけにした（スクロールの容器の中の flex も窓で組むので、帯の半分の内のスクロールで画面の外に組んだ項目の集まりが設計上違う）。ゴールデンは窓の外の flex の項目の数と、`animation_test.html`・`item_block_test.html` の画素（区画の中の位置と流れの位置の足し算の丸めで、色の差は 1〜2 の段）が変わった。

**到達点（2026-12-19。grid）**　**塊と鍵**: 箱の塊ごとに項目の要約 `GridRun`（線の指定を解いた位置・またぐ数・共有する軸）、塊の配置 `GridPlaced`（前の塊の終わりの自動配置のカーソルと、終わりのカーソルの後ろへはみ出す占有を鍵にして塊ごとに続きから置く。§8.5 の手順 4）、列の寄与 `GridCols`（1 本の列だけの項目はトラックごとの最大へ畳む。トラックの寸法の解決は 1 本だけの項目の寄与をトラックごとの単調な最大でしか読まないので同じ値）を作り、前回のものを鍵で使い回す。容器の列の寸法は全ての塊の畳んだ値の最大から解く。行は塊から始まる行の帯 `GridBand` で測って解き、帯の断片を `(BoxChunk ==, GridBand.Input)` で使い回す（前の塊の項目がまたがる行は次の帯とまとめる）。縦に積む位置は流れの `chunkY` が持つ。行を全体で解く容器（鍵の無い配置・列の向き・高さの確定・fr と % の行・サブグリッド・直交する項目）は帯を 1 つにして、従来の 2 段の解き方（内容の高さ → 内側の高さで解き直す）をそのまま行う。`GridPlacement.place`・`collapseEmptyAutoFit`・`GridSubgrid.clamp(List)`・`GridFlow` の項目の組み立ては消し、鍵の無い容器も同じ塊の配置（`GridPlaced.placeAll`）で置く。行の定義は行の数に比例する並びを作らない見る口 `GridTracks.Defs`。シーンは他の流れと同じく帯で使い回し、窓の外の帯を組まない。**費用**: 560px の容器の 4 列の grid で 1 件の文字の変更の 1 フレーム（CPU 描画・前の版と交互 3 回の中央値）は 1,000 / 4,000 / 16,000 件で 1.83 / 5.82 / 16.3 → **1.23 / 1.11 / 2.90 ms**、確保 1.07 / 4.03 / 15.5 → **0.07 / 0.09 / 0.17 MB**。小さな容器の 1 回の整形（`animation_test.html` の hover で内在サイズと整形が 1 フレームに 14 回）は、1 本の列だけの項目を項目にせずに畳み、線の名前を写さないことで前の版の +0.3%（脱出解析を切った交互の比較）。**試験**: `GridChunkReuseTest`（170 項目の grid を 4 つの形から 120 回ずつ、文字・挿入・削除・並べ替え・`order`・明示の位置・またぐ項目・dense・列の向き・`auto-fit`/`auto-fill`・fr と % の行・高さの確定・`align-content`・ベースライン・rtl・縦書き・サブグリッド・直交する項目・流れの外の子を当て、一から組んだ断片とシーンと照合。配置の鍵からはみ出す占有を外す変異で落ちる。1 項目の変更で組み直す帯は高々 2 つ、高さの変わった項目の後ろは置き直すだけ、列の寸法の変更は全て組み直す）・`ItemCountScalingTest`（4 列の grid を足した。帯を毎回組み直す変異で落ちる）。WPT 段 1 の後退 0（作業の途中で 1 本 `subgrid/repeat-auto-fill-005` が落ち、共有する軸の外の項目を寄せた後の列で寄与の表を作って直した。`GridChunkReuseTest#aSubgridItemClampedIntoNoTracksStillLaysOut`）。ゴールデンは窓の外の grid の項目の数だけ変わった（`media_test.html`・`item_block_test.html`。画素は同じ）。

**到達点（2026-12-19。補間する幅・完了）**　`surface_test.html` の進み具合の帯（`width` の `@keyframes`）の 1 フレームを箱ごとの確保で数えると、2 行 2 列の grid（`1fr 1fr` の行。高さの確定した column の flex の `flex: 1; min-height: 0` の項目）が 1 フレームに 2 度（仮測定の不定の高さと、伸縮の後の高さ）組まれ、変わらない 3 つのカードもそれぞれの高さで組み直していた（スロットは 1 回の整形で使った断片しか残さないので、2 つの高さが交互に外れる）。高さの確定した column の容器で、基準の大きさが確定し、最小が内容を見ない（`min-height` が確定か、`overflow` が visible でない）項目は、内容の高さを読まないので仮測定せず（CSS Flexbox §9.2 3・§4.5）、伸縮の後の確定した高さ（§9.8 の 1）で 1 度だけ組む（`FlexLines#columnBase`）。grid は 1 フレームに 1 度になり、変わらないカードは前回の断片に当たる。レイアウトの確保は 77 → 38 KB/フレーム（脱出解析を切った `FineProfileMain`）、`costGate` は `surface_test.html` の 6 行（hover 231,702 → 198,043・scroll 122,325 → 79,400・text 129,382 → 86,551・cpu の 3 行）と `animation_test.html` の hover の 2 行・`hud_test.html`・`voidwave.html` の text（前の版から下限の際）を締めた。スクロールの 1 フレームの時間は前の版と同じ（CPU 描画。交互 3 回の中央値 0.852 → 0.847 ms・確保 180.5 → 133.0 KB）。残る 1 フレームの費用は、帯の祖先の道の整形（カードの中の入れ子の flex が 1〜2 度ずつ）、grid の列の寸法のための変わったカードの内在サイズ（`1fr` は `minmax(auto, 1fr)`）、箱の木（17 KB）とシーン（24 KB）の道の組み直しで、変わった項目の道に比例する。**試験**: `NestedFlexTest#aDefiniteBasisItemInADefiniteColumnIsLaidOutOnce`（仮測定を戻す変異で 2 回になり落ちる）。WPT 段 1 の増減 0・後退 0、ゴールデンは不変。

<a id="m8-23"></a>

#### M8-23　文書の全体（ビューポート）をスクロールする

2026-12-17 に見本 `runSvgImage` で見つけた。窓より長い文書は、`html { overflow: auto }` を書いてもホイールで動かない。スクロールするのは `overflow: auto | scroll` の箱だけで、見本は窓を覆う箱（`.scroller`）を置いて避けている。ふつうの HTML をそのまま読むと必ずぶつかる。仕様は CSS Overflow 3 §3.3（ルート、無ければ body の `overflow` をビューポートへ伝える）と CSSOM View（`scrollingElement`・ビューポートのスクロールの口と `scroll` イベント）。

1. **ビューポートをスクロールの箱にする**　ルートまたは body の `overflow` をビューポートへ伝え（`visible` は `auto` として扱う）、伝えた要素自身はスクロールしない。根の箱のはみ出す範囲をビューポートのスクロールの範囲にする。スクロール量は `ScrollState` にビューポートの 1 項目として持ち、内側の箱と同じ保持層（M9-2F）と描画・当たり判定・ホイールの順（M9-2D）に載せる。ビューポートだけの経路を横に置かない（§5 の 7）。
2. **位置**　`position: fixed` はビューポートに留め、`sticky` はビューポートを最も近いスクロールの祖先として扱う。キャンバスの背景はスクロールに従う。
3. **口と入力**　`document.scrollingElement`、根の要素の `scrollTop`・`scrollTo`、窓のスクロールの口（Web API の名前の `scrollX`・`scrollY`・`scrollTo`・`scrollBy`）、`scroll` イベントを出す。アンカーへの移動・`scrollIntoView`・キー（PageUp/PageDown・Space・Home/End・矢印）もビューポートを動かす。スクロールバーの描画とつまみの操作は内側の箱と同じ部品を使う。
4. **費用**　スクロールの 1 フレームは保持層の平行移動で、文書の大きさに比例しない（決定 Y）。
5. 見本の `.scroller` のうち、避けるためだけに置いたもの（`runSvgImage`）を外す。

**完了条件**　窓より長い文書がホイール・キー・アンカー・`scrollTo` で動き、`fixed` が留まり `sticky` が貼り付く。これを `FrameOracle` と CPU・GL・Vulkan の画素の一致で確かめる。`costGate` と `ab-inc-vs-full` に文書全体のスクロールの行を足し、内側の箱のスクロールと同じ桁にする（目標の値は内訳を測って決める）。WPT の css-overflow のビューポートへの伝播・cssom-view のスクロールの系統は後退 0 とし、合格の増分を §4.3 に書く。

**到達点（①〜③・⑤ 2026-12-17）**　ルートか body の `overflow` をビューポートへ伝え、文書の根の箱をビューポートの大きさのスクロールコンテナにした。スクロール量・描画・当たり判定・ホイール・キー・スクロールバー（描画と引くつまみ）は内側の箱と同じ部品を通る（ビューポートだけの経路は無い）。`fixed` は留まり、`sticky` はビューポートに貼り付き、キャンバスの背景はスクロールに従う（`ViewportScrollTest` 13 件。`FrameOracle` との一致、部分描画と全面描画の画素の一致〈CPU・GL・Vulkan〉、スクロールした位置の CPU・GL・Vulkan の 3 者の一致〈`GlViewportScrollTest`・`VkViewportScrollTest`〉）。見本 `runSvgImage` の `.scroller` を外した。費用は行の数に比例しない: `costGate` の `page-list-500`・`-4000` の scroll は 1,624 B / フレームで同じ、`latency:page-list-8000:scroll` は 0.24 ms（前は body をスクロールの箱にして 1.22 ms）、増分 / 全組みは 0.013。WPT は段 1 で +23・後退 3（§4.3）。[実装の記録](archive/12_plan_implementation_notes.md#m8-23)

**到達点（④ 2026-12-18）**　ビューポートの中身を内側の箱と同じ保持層（M9-2F）にした。根の中身の層の鍵は `ScrollLayering.VIEWPORT_CONTENT_KEY`（根の補間の鍵は 0 なので `-0` は作れない）。層にできるかは `ViewportContent#eligible` が値で決める: ビューポートに留まる `fixed` の層（根の子か、基準がビューポートの `OofBase`）が、重ねの順で中身の全部（z が 0 以上の重ねの文脈・位置指定の段・スクロールバーの段）の後に描かれること。sticky・`content-visibility: auto`・アンカーの追従、根の子の最上層へ持ち上げる層・`backdrop-filter`・混合があれば層にしない。走査は留まる層を中身の節の外（根の段）に置く（`SceneTraversal#outsideContent`）。ほかに保持層の候補があればビューポートは層にしない（保つ層は入れ子にしない）。スクロールの変化は内側の箱と同じ `ScrollChanges` の道（中身の層の画素をずらし、入った帯だけ描く）。途中で 2 つの不具合を直した: ①根の子の留まる `fixed` を、走査・描き直す範囲・当たり判定が根のスクロール量を引いた位置でカリングし、窓の高さより下へスクロールすると帯が消えて押せなかった（①〜③ からの穴。一から描いた面でも消える）②文書の途中の `fixed` は基準 `OofBase` だけの追従でも根の印 `anchoredBelow` を立て、アンカーの追従ありと見て文書と内側の箱のスクロールが全て全面になった（`SceneAnchorFollow#anchored` が印の道を下りて `follow.anchored()` を探す）。HEAD と交互 A/B（子 JVM を 3 回ずつ）で `page-card-grid-3000` 5.92 → **1.84 ms**（内側の箱の `card-grid-3000` は 1.96〜2.08 ms）、上限を 2.78 → 1.24 へ締めた。`costGate` の CPU の `page-list` scroll の確保は 44,227 → 20,611 B。試験は `ScrollLayerParityTest`（中身の層をずらして使う・中の補間は自分の層）、`ViewportScrollTest`（層にできる条件・留まる帯の描画と押下・変化した帯の部分描画・全面にならない）、`GlViewportScrollTest`・`VkViewportScrollTest`（層にした文書の部分描画と全面描画の一致・3 者の一致）。[実装の記録](archive/12_plan_implementation_notes.md#m8-23)

**④ の制限**　軽い頁は遅くなった: `page-list-8000` は 0.23 → 0.63 ms（描く段 0.16 → 0.49 ms）。層が動くと、根の段（キャンバスの背景）を画面の全部で消して描き直し、その上に層を重ねるため（内側の箱の `large-list-8000` の 1.1 ms と同じ床。上限 0.63 は保つ）。不透明な層が画面を覆う所の根の段を描かない（Chrome の遮蔽の判定）のは後の段で扱う。**既知の制限**　変形した箱ははみ出す範囲に入らない（ビューポートも内側の箱と同じ）。窓の帯の外から変形で入ってくる絵は、帯に入るまで描かない（`MotionCullingTest`）。

### 3.5 M9　描画・シーン・合成・補間

#### M9-2 ① の設計と到達点

包含ブロックと要素の間に重ねの文脈がある場合、経路上で最も内側の該当する層へ OOF を渡す。位置と overflow のクリップは包含ブロックに従い、途中のスクロール量を戻す。経路上のチャンクは窓外でも組み、層の再利用時には経路も比較する。詳細は [当時の設計 §3.5](archive/11_plan_through_m9-2-1.md#oof-design)。

経路を作る前の消失は M8-10、Top Layer は M9-2A、深い位置の順序と祖先効果は M9-2C、入力との整合は M9-2D で解消した。

<a id="m9-2a"></a>

#### M9-2A　Top Layer の所属・順序と CSS 整数を分ける

**完了**　Top Layer の所属と順序を `InteractionChains` に集約し、CSS 整数を浮動小数点から分離した。順序・精度の不一致は 0。 [実装・検証記録](archive/12_plan_implementation_notes.md#m9-2a)

<a id="m9-2h"></a>

#### M9-2H　GPU 作業テクスチャの再利用と回収

**完了**　`GpuWorkLayers` で物理寸法と使用範囲を分離。リサイズ負荷で作業層は 96 枚から 3 枚、静止後は 0 枚になった。 [実装・検証記録](archive/12_plan_implementation_notes.md#m9-2h)

<a id="m9-2b"></a>

#### M9-2B　OOF の振り分けと計算量

**完了**　`OofRouter` の兄弟探索と確保を線形にした。比較と確保の上限は子 1 個あたり各 16（§4.2）。 [実装・検証記録](archive/12_plan_implementation_notes.md#m9-2b)

<a id="m9-2c"></a>

#### M9-2C　描画順と位置・クリップ・効果・スクロールを分離する

**完了**　包含ブロックに従う位置とクリップを、描画順・祖先効果から分離した。重ねの文脈を作らないスクロールコンテナの外に包含ブロックがある OOF は、その箱の後で描き、中身を層にしない。 [実装・検証記録](archive/12_plan_implementation_notes.md#m9-2c)

<a id="m9-3a"></a>

#### M9-3A　合成が消費する視覚値を先に型付きにする

**完了**　変形・フィルター・クリップ・画像を宣言時に型付きにし、合成と費用判定で共有する。残る視覚値は M9-3B で扱う。 [実装・検証記録](archive/12_plan_implementation_notes.md#m9-3a)

<a id="m9-2d"></a>

#### M9-2D　描画・当たり判定・ホイールの順序を共有する

**完了**　当たり判定とホイールが描画の逆順と同じクリップを使う。ホイールは点の下の候補を手前から試すため、手前の箱が背後への入力を遮らない場合がある。 [実装・検証記録](archive/12_plan_implementation_notes.md#m9-2d)

<a id="m9-2i"></a>

#### M9-2I　背景フィルタの依存範囲を使った部分描画

**完了**　背景効果が読む範囲を差分に反映。交差しない 2 例で初回後の全面描画はどちらも 160 回中 0 回。 [実装・検証記録](archive/12_plan_implementation_notes.md#m9-2i)

<a id="m9-2e"></a>

#### M9-2E　保持を拒否した理由と再評価の入力を揃える

**完了**　保持の拒否理由と再評価の条件を `RetainRefusal` に集約。CPU・GL・Vulkan で過去の入力による誤拒否を解消した。 [実装・検証記録](archive/12_plan_implementation_notes.md#m9-2e)

<a id="m9-2f"></a>

#### M9-2F　スクロール保持を共通プロトコルへ移す

**完了**　スクロールの中身を補間と同じ保持経路に移し、専用の旧 2 型を削除。層の出入りの再描画は M9-2K で局所化した。 [実装・検証記録](archive/12_plan_implementation_notes.md#m9-2f)

<a id="m9-2j"></a>

#### M9-2J　資源予算と低メモリ時の回収

**完了**　複数ビューの資源予算をまとめ、描画スレッドで未使用資源を回収する。低性能機と Minecraft 同時実行時の配分は §4.6 の測定で決める。MOD の統合時も内部型への依存を増やさない。 [実装・検証記録](archive/12_plan_implementation_notes.md#m9-2j)

<a id="m9-2g"></a>

#### M9-2G　重複走査と CPU/GPU 境界を整理する

**完了**　動く層の探索結果を共有し、CPU と GPU の費用を分けた。画面端のぼかしと祖先クリップ内の混合も修正した。 [実装・検証記録](archive/12_plan_implementation_notes.md#m9-2g)

<a id="m9-3c"></a>

#### M9-3C　要素定義の登録表と原始的な描画命令（決定 DM）

**完了**　要素の判定元を `ElementDefinition` に集約。配置・描画のタグ名の読みと描画命令の部品固有の種類はともに 0。 [実装・検証記録](archive/12_plan_implementation_notes.md#m9-3c)

<a id="m9-2k"></a>

#### M9-2K　スクロール・補間・字形の描く費用

**完了**　スクロール・字形・画像と色の処理を改善し、層の出入りでの全面描画を 360 フレーム中 35 → 1 回に減らした。静止中の GL の走査と、縮小画像を事前に持つ費用対効果は要検討。 [実装・検証記録](archive/12_plan_implementation_notes.md#m9-2k)

<a id="m9-3d"></a>

#### M9-3D　確定したフレームから DOM への参照をなくす

**完了**　節番号と識別子を箱の作成時に固定した。描画・配置からの DOM の読み書きは 0。確定後の DOM 変更が旧フレームに反映される問題を解消した。 [実装・検証記録](archive/12_plan_implementation_notes.md#m9-3d)

<a id="m9-3b"></a>

#### M9-3B　視覚値の残りと描画命令を整理する

**実装済み**　背景・マスク・枠・影と置換内容を型付きにし、旧 `events` を削除した。画像は箱の組み立て時に選び、寸法・描画・当たり判定で共有する。SVG の `<image>` と画像の敷き詰めまで対応した。[実装・検証記録](archive/12_plan_implementation_notes.md#m9-3b)

**残作業（②）**

1. **HTML の変形の基準**　[M9-4](#m9-4) ③ と合わせて HTML の箱の `transform-box` を解く。枠と余白のある箱で基準の違いが現れる例を作り、通常時と補間途中の描画、当たり判定、CSSOM の矩形を照合する。SVG の既存の基準も維持する。
2. **旧形式の撤去**　（`transition` の欄は M9-4 ③ で削除済み。描画の再解析は 0）[§3.2](#exceptions) の `CssSyntax#VALUE_CACHE` は利用元ごとに字句の木を渡し、最後の読み手を移してから削除する。
3. **異なる出所の画像**　画像の取得元と文書の出所を区別できる情報がエンジンと試験側の両方に必要。情報を持てるようになったら、異なる出所での `image-orientation: none` を無視し、同じ出所では指定を尊重する。WPT の `image-orientation-none-cross-origin*` 4 本と同一出所の対照例で、向きと固有寸法を確認する。出所を判定できるまでは未解決として残す。

**検証範囲**　MOD の `data-ghost-item` は重ね描きへ移したが、ゲーム内の目視は未実施。ホスト画像（`item:` など）の敷き詰めは格子の範囲に 1 枚を描く制限がある。MOD の内部型の削減は M6f と M6a-5 の条件 ② でも追う。

- **WPT の系統（2026-12-14 追加。[§1.7](#wpt-audit)、736 件）**　CSS2/backgrounds 218（background-position 105・background 39）、css-backgrounds の background-size 100（vector 系）、css-masking の mask-image 63、CSS2/borders・css-borders（border-image・幅）、css-images のグラデーション 36・image-set 21、css-transforms・filter-effects・compositing の実装済みの名前だけの不合格。型に移すときに値の解決（位置の %・`background-size` の比率・繰り返し）の決定元を 1 つにし、[M8-15〜20 の共通](#m8-wpt) の手順で確かめる。

**完了条件**　描画での CSS 再解析と旧命令の不要な欄が、M9-4 で消す補間の分（`BoxAnimation`・`transition`）を除いて 0（タグの読みは M9-3C で 0）。画像の候補を選ぶ所が 1 か所で、DPR 1・2 の寸法・描画・当たり判定が同じ候補を使う。視覚機能 1 件の手編集は 4 ファイル以内。背景・マスク・フィルタの WPT を改善し（§1.7 の系統ごとに原因と増減を記録）、3 者の画素を比較する。

<a id="m9-4"></a>

#### M9-4　補間の所有者をビューごとに一つにする

**実装済み（①〜⑦。2026-12-17 に完了）**　遷移の始動を `TransitionStarts` に集約し、論理と描画の 7 つの差をテストで固定した。変形は関数ごとに補間し、当たり判定は描いた時刻の変形を使う。影は種類ごとの長さの数・省いた色・`calc()` を、`inset()` は片側の `round` を補間する。`@starting-style` は疑似要素にも効き、閉じた `details` の子は補間を始めない。継ぐ値は親の遷移を除いた値で比べ、`currentcolor` を使う値は動いている文字色で解く。キーフレームの段の値と緩急は規則・スタイルを読むときに 1 度だけ型付きで読み、描画命令の遷移の文字列の欄を外した（描画の `css-parse`・`css-helper` は 0）。論理の側の補間は書き手 `StyleAnimator` がフレームの変更を下書きに積み、確定で不変の表 `MotionTable`（端は型付きの `MotionValue`）として公開する。文書から外した要素の補間は捨てる。描画の側のチャネルの曲線も同じ書き手が同じ始動の時点に作って同じ表に載せ、補間の所有者は 1 つ（⑦）。[実装・検証記録](archive/12_plan_implementation_notes.md#m9-4)・[③④ の記録](archive/12_plan_implementation_notes.md#m9-4-3-4)・[⑦ の記録](archive/12_plan_implementation_notes.md#m9-4-7)

**③　複合値と補間表**

1. **（実装済み。`MotionTableTest`）** `StyleAnimator` に残る可変の表から、ビュー単位で不変の補間表を公開する。要素・疑似要素、プロパティ、両端の型付き値、開始時刻、長さ、遅延、時間関数を保持する。論理と描画は同じ始動判定を使い、描画側は動く対象だけを時刻で評価する。
2. **（実装済み。`clip-path` は `inset()` の `round` まで）** `CompoundInterpolator` で影の長さの個数、色の省略、`calc()`、`clip-path` を型に沿って扱う。寸法に依存する値は基準の箱が確定してから解く。[M9-3B](#m9-3b) の HTML の `transform-box` も同じ基準を使う。
3. **（実装済み。`TypedKeyframesTest`）** `BoxAnimation` のキーフレームの字句解析を型付き値の読み取りに移し、補助関数も含めて §4.4 の件数を取り直す。移行済みの文字列の欄と旧経路は同じ段で削除する。
4. **（実装済み。`CompoundTransitionTest`）** 始点・中間・終点で `drop-shadow()` と文字の影が消えず、クリップ形状と変形の基準が全面描画と増分更新で一致することを調べる。遅延中や途中の再指定も含める。

**④　開始時のスタイルと色の継承**（実装済み。`StartingStyleInheritanceTest`・`CurrentColorMotionTest`。疑似要素・`background-color`・`var()` の中の `currentcolor` は追わない）

1. `@starting-style` を疑似要素にも適用し、閉じた `details` での開始値の記録順を直す。初回表示、開閉、再表示の順で、開始値と遷移を始める回数を確認する。
2. 親の変更後に子が実際に継承する値を決める。「変更後の値が親と同じなら始めない」という推定を外す。継承した子と同じ値を明示した子を並べ、親の変更と子の指定の切替を検証する。
3. 枠・影・縁取り・キーフレーム・色関数（混色、相対色、明暗）で `currentcolor` を追従させる。補間途中の画素と同じ時刻の算出値を照合し、事前乗算の混色と疑似要素の独立性を保つ。

**⑦　補間の所有者の統合**（実装済み。`MotionOwnerTest`。2026-12-17）

1. 描画の側のチャネルの曲線（`StyleMotion` → `MotionFrame`）を、論理の側の `MotionTable` と同じ書き手が同じ始動の時点で作り、ビューの補間の持ち手を 1 つにする。描画の側は公開された表から動く節だけを時刻で評価し、`StyleMotionLog` の引き取りの 2 本目の経路を残さない（同じコミットで旧経路を消す）。
2. `MotionParityTest`・`MotionTableTest`・`TransformInterpolationTest` と補間途中の `FrameOracle`・`memoryAndLatencyGate` の `animate` で、画素・算出値・当たり判定が同じ時刻の値を答えることを確かめる。

**M9 完了条件**　§4 の共通判定と各段のテストに合格し、保持プロトコルと補間の所有者は各 1 つ。旧スクロール保持、旧命令の不要な欄、描画時の CSS 再解析、確定したフレームから DOM への読み書き、描画・当たり判定の要素の名前の読みと描画命令の部品の種類、既知の差分漏れ、§3.2 の例外をゼロにする。補間途中の `FrameOracle` と `memoryAndLatencyGate` の `animate` も確認する。 M9-2H/I/J の資源回収・背景効果の局所描画・長時間試験の結果も揃える。

<a id="m9-5"></a>

#### M9-5　Chrome 比 1.15 倍を超える残りの場面

§4.6 の GA の条件に届いていない場面を受け持つ。M9-2K・M8-14 は件数と大きな内訳を削って完了したが、次が残る（値は §4.4）。

- **解く 1 要素の費用**　hover の styleLayout（§1.6）。**行の前処理**　varied-list の幅（§1.6）。**動く項目の走査**　静止のアニメーションと全体の font-size の GL。**描き直す面積**　showcase の幅・style・hover の CPU と DPR 2。**ほか**　ホイール、CPU のスクロール、large-list の挿入。

1. M6g-1 で直した計測と、低性能 PC の初回の値で場面を測り直し、効く順に並べる。1.15 倍以下になった場面は外す。
2. 場面ごとに、要素・項目・画素・待ちの「数 × 1 件の費用」に分ける。件数が Chrome と同じでも、1 件の費用は別に見る。
3. §2.3 に鍵を足す案（算出値の共有、行の前処理の保持）は、スパイクで効果と保持ヒープを測って採否を決め、採るなら先に表へ書く。

**完了条件**　§4.6 の全対象場面が 1.15 倍以下。届かない場面は内訳と理由を示し、作者の判断を仰ぐ（条件を黙って緩めない）。`costGate`・`memoryAndLatencyGate` が退行しない。

<a id="ga"></a>

### 3.6 M6　測定基盤・ホスト・v2.0.0 GA

<a id="m6g-0"></a>

#### M6g-0　比較方法と低性能環境の基準を先に固定する

**完了**　`BenchScenarios` と `AuditLoads` で負荷と測定区間を固定した。[比較手順](../../core/src/bench-crossengine/README.md) に従い、実効 DPR・行の位置・移動量・画面外更新の差を M6g-1 で再確認する。 [実装・検証記録](archive/12_plan_implementation_notes.md#m6g-0)

<a id="m6g-1"></a>

#### M6g-1　計測の補強と低性能 PC の初回の測定

- **実効の条件**　`CoreTrial` は指定された DPR を記録するだけでビューに渡さない。M6a-6 で通した口から渡し、ページから見える DPR とビューポートを両側で照合する。
- **同じ表示**　時間の測りとは別に、同じ文書と入力の列で、複数の要素の矩形・代表のフレームの画素・補間の途中の位置・反映された入力の数を Chrome と照らす。書体の描き方など避けられない差は、許す範囲を場面ごとに書く。違えば組を外す（今は見本の 1 つの矩形とホイールの移動量が印だけ）。
- **場面**　大きな表・grid・flex の 1 件の変更・hover・行の挿入と削除・スクロール、`setScrollTop` と `getBoundingClientRect` を足し、§4.6 の GA の対象に含める。足す前の `pair` の値と混ぜない。
- **低性能 PC**　内蔵 GPU の実機 1 台で、M6g-0 の一式と §4.6 の暫定目標の場面を CPU・GPU の両方で測り、M8-22・M9-5 の優先順位に使う。実機が無ければ未測定と書いて先へ進む（最終の判定は M6h）。

**完了条件**　DPR・位置・画素をわざとずらした組が外れる。全ての場面が両側で比較でき、開発機の値を §4.4 に、実機の値を環境つきで残す。

**完了**（2026-12-18）　照合の走り（:core は `CompareRunMain check`、Chrome は `chrome-check.js`）が k=23・47 の矩形と升の色を両側で記録し、場面ごとの許す差（矩形 1px、varied-list は 4px・升の色の差 32 超が 1% 以下）を超えた場面の比を取らない（`DisplayCheckTest`・`PairSummaryTest`）。:core はビューへ DPR を渡し、両側がページの `devicePixelRatio`・ビューポートを記録する（schema 2）。71 場面の照合は全て「同じ」、時間は 70 場面が比較可（table-2000 の hover の GL は Chrome が計測の走りで hover を 3〜5 回反映せず未判定）。照合で直した :core の欠陥はパーサの先頭の空白と、スクロールの後の `:hover`（`ViewHost#afterScrollSteps`。下の要素が同じなら何もしない）。低性能 PC は `scripts/lowend-measure.ps1`（機械の記録・CPU と GPU の両方・zip）と [手順書](../LOW_END_PC_MEASUREMENT.md) で同日に初回を測った（§4.6）。[実装・検証記録](archive/12_plan_implementation_notes.md#m6g-1)

<a id="views"></a>

#### M6a-0　ビュー単位のサービスと寿命（前倒し）

**完了**　サービスと書体登録をビューごとに分離し、購読の寿命をマウントまたは文書に結び付けた。2 面間の混入は 0。 [実装・検証記録](archive/12_plan_implementation_notes.md#m6a-0)

- **残り**　範囲を渡さずに同じ親へ `UI.render` を繰り返すと、前の描画の購読は文書の寿命まで残る（`watch` を使う）。利用者が `State#onChange(listener)` で直に結んだ購読は利用者が外す。名前の整理は M6f。

<a id="m6a-1"></a>

#### M6a-1　静止時の起床と入力の滞留（前倒し）

**完了**　期限と通知で起床を制御し、静止後の不要な起床を解消した。移動中の境界イベントを保つため、連続する入力の統合は見送った。 [実装・検証記録](archive/12_plan_implementation_notes.md#m6a-1)

<a id="m6a-2"></a>

#### M6a-2　core と MOD の結合を断つ（前倒し）

**完了**　テスト資料と検査の責務を分け、相手側のファイルの直接参照を双方 0 にした。内部型は台帳で管理し、JAR の同梱方法は M6a-5 で切り替える。 [実装・検証記録](archive/12_plan_implementation_notes.md#m6a-2)

<a id="m6a-3"></a>

#### M6a-3　Minecraft 固有のものを MOD へ移す（前倒し）

**完了**　Minecraft の要素・スタイル・書体・設定を MOD に移した。Markdown の `item:` は M6f で公開 API に移す。ゲーム内の目視は未実施。 [実装・検証記録](archive/12_plan_implementation_notes.md#m6a-3)

<a id="m6a-4"></a>

#### M6a-4　Bulix への改名と成果物の構成（前倒し）

- **構成**　成果物 `bulix-{core,gl,lwjgl,vulkan,desktop}` と JPMS の名前 `io.github.bulixengine.*`（決定済み。記録 09 の「M6a の名前」）に合わせ、POM の依存を整理する（未使用の `joml` を消し、`gson` を `implementation` へ下げる。`verifyPublishedPoms` で固定）。公開の面（`api.*` と SPI。`core.*` は保証外）を決める。
- **改名**　`:core` 系のパッケージ `com.nishiyu.enderframelib` を `io.github.bulixengine` へ、公開型 `EnderEngine` を `BulixEngine` へ改め、資源・ディスク・スレッドの名前とエンジンの文書を Bulix にする。MOD は import だけ直す（MOD の名前とパッケージは EnderFrameLib のまま）。
- **進め方**　M9 を待たない。並行の作業がない時点で短く止め、1 組のコミットで行う。同じ段で旧名の番人を置く。Minecraft 固有のものを改名しないよう、M6a-3 の後に行う。

**完了条件**　エンジンのソースに旧名 0（`ArchitectureHealthTest`）。全件の `:core:test`・`:mod:test`・`runGameTestServer`・`scripts/ci-linux.ps1 -Full` が緑で、WPT の合格の一覧に増減がない。

<a id="m6a-5"></a>

#### M6a-5　エンジンを別のリポジトリへ切り出す

- **時期**　段の順ではなく条件で決める。① M6a-2〜4 が済んでいる。② MOD の内部の型の台帳に、M9 で形が変わる `core.paint`・`core.dom` の型が残っていない（残る行は公開に回すか、安定と明記した型だけ。減らすのは M9-3B のホストの中身の型と M6f の公開 API）。③ MOD が組みに使うエンジンの成果物の手段が決まっている。alpha の前なら、MOD の CI はエンジンの決めたコミットを組む（`includeBuild`）か、ローカルに公開した版を使う。
- **切り出し**　`git filter-repo` で履歴つきに `bulixengine/bulix` へ出す。計画書・エンジンの文書・CI・`ci-linux.ps1`・配布用の枝の生成はエンジン側に、`mod/docs` と MOD の CI は MOD 側に置く。同時に触るときは `includeBuild`。MOD の JAR はクラスの展開をやめ、版のついたエンジンの成果物を jarJar で入れる（別の MOD が同じエンジンを同梱しても重ならない）。

**完了条件**　2 つのリポジトリがそれぞれ単独で全件の試験と CI を通す。MOD の JAR が jarJar でエンジンを入れ、`runGameTestServer` が緑。

<a id="m6a-6"></a>

#### M6a-6　公開の面の欠陥と夜間の検査

**完了**　DPR の伝播、動画の解放と起床、文字の切り捨てと DOM 深さ制限を修正し、夜間 WPT の全件比較を追加。修正時の WPT 合格数は増減 0。 [実装・検証記録](archive/12_plan_implementation_notes.md#m6a-6)

<a id="m6a-7"></a>

#### M6a-7　本番 Java の重複実装を削除・整理する

**完了（2026-12-18）**　[重複調査の 17 件](../duplication-audit/README.md) を全て統合した。C2（画面の親クラスの違い）・C4（主軸・トラックの決め方）・C5（重なりの段の復元）は一部を理由つきで残した。未判定 0、統合した規則の旧定義・旧呼び出し 0。新しい共通の型は `FilterStage`・`DirtyRanges`・`ContainerBox`・`PlacedItems`、口は `CssSyntax.soleIdent`・`BoxNode#outOfFlowPositioned`・`DomUtils.restylesOnly`・`GpuTexture.check*`・`TreeOps`／`HtmlCollections` の子の操作と検索ほか。同一本体の組は 96 組・207 宣言 → **80 組・170 宣言**。B7 で `:active` を失う不具合を見つけて直した。ID ごとの統合先・削除箇所・確認したテスト・残した理由は [実装・検証記録](archive/12_plan_implementation_notes.md#m6a-7)。

#### GA までの残作業

| 段 | 内容（残作業のみ） | 前提 | 状態 |
| :--- | :--- | :---: | :---: |
| **M6a** | **alpha**: Central Portal への公開・GPG の署名・sources と javadoc の jar を CI から 1 回通し、`dev` → `main` の生成スクリプトで配布用の枝を作って `2.0.0-alpha.1` を出す（手順は記録 09 の「公開の手順」。Minecraft 固有のものの移動は M6a-3、改名は M6a-4 へ前倒しした） | M6a-0〜4・M6a-6・M9-4（WPT の段と M9-5 は待たない） | 未着手 |
| **M6f** | **公開 API 刷新・beta**: `UI.java`（132 メソッドの別名・過多オーバーロード）を Web 標準＋React/Preact/Signals 名へ整理、`api.ui.style` の 6 段単一継承チェーンを整理する。M6a-0 の寿命テストを公開 API からも実行する。完了後に beta 公開 | M6a・M3f | 一部済（⑩ 済） |
| **M6j ④⑤** | **Wayland 仕上げと既定切替**: `fractional-scale-v1`＋`viewporter`・`text-input-v3` IME・`wl_data_device` クリップボードを実装し（`xdg_popup` は Track P へ延期）、Linux 既定 `WindowSystem` を Wayland（未対応環境は GLFW へフォールバック）へ切り替える | M6j ①〜③（済） | 一部済（①〜③ 済） |
| **M6g ②〜⑥⑧** | **WPT スプリント・安全検証**: M7〜M9 の基盤刷新上で WPT 段 1 を実測し GA 目標合格率を確定・引き上げ（②。引き上げの中身は §1.7 の系統の段 M8-15〜20・M7-8・M9-3B）、対応 CSS 一覧と既知の制限を自動生成（③⑧）、Jazzer ファズ（④）、残り資源上限と `FontSources` パス制限・`SECURITY.md` 整備（⑤⑥）。合わせて M6i ⑤ の MOD 実機操作を確認 | M6g-0・M7〜M9 | 一部済（①⑤一部⑦ 済） |
| **M6h** | **最終ゲート固定と v2.0.0 GA**: MOD の依存を Maven Central の公開版にする（切り出しは M6a-5）、macOS 窓なし CI（M6d 残）、バイトコード呼び出しグラフによる死蔵メソッド棚卸し、M6g-0・M6g-1 で条件を揃えた Chrome 比の確認（§4.6。下げる仕事は M9-5）と低性能 PC 実機試験、第三者ライセンス・最小文書・長時間安定性を満たし RC → **v2.0.0 GA** 公開 | M6a・M6a-5・f・j・g | 未着手 |

<a id="gates"></a>

## 4. 検証と KPI

<a id="checks"></a>

### 4.1 各段の共通判定

| 検証 | 判定方法 |
| --- | --- |
| 仕様上の期待値 | 修正前に失敗する例を固定し、位置・色・画素数・ヒット先・操作可否を独立に指定する。全面と増分の両方が同じ誤りを返す場合も検出する |
| 配置の保存 | テスト内で入力の配置対象 → 解決した包含ブロック → 対象断片 → シーンの対応を照合する。正当な列分割、非表示、窓外の省略を区別し、対象の消失・重複を 0 にする。`routeMisses` は補助指標 |
| 増分更新 | `:core:test`、`-Pverify.oracle=true`、`FrameOracle` と部分描画・全面描画の比較。変更の往復、別履歴から同じ最終状態、スクロール・補間の中間時刻も含める |
| バックエンド | CPU・GL・Vulkan の画素と各基準画像を確認。差があれば対象、許容条件、原因を個別に記録する。未実行の環境を合格扱いにしない |
| WPT | 常時スモークに加え、対象仕様と段の合格一覧を比較。新規合格と後退を別々に確認し、相殺しない。偶然の合格を外す場合は試験と参照の画像、独立した期待値、残課題を残す |
| 性能 | `:core:costGate` と `:core:memoryAndLatencyGate` の既存上限を維持。時間の主張には同一環境の交互 A/B 中央値を使う。初回構築、定常フレーム、差分更新、保持ヒープを分ける |
| 計算量・資源 | 件数を倍増したときの訪問数、初期容量、確保バイト数を検査する。全体の組みは二次増加 0、1 件の変更は組み直す数と確保量が総数に比例しないことを見る（決定 DO）。GPU は使用中・完了待ち・再利用可能の内訳と回収後の残量を比較する |
| 境界と所有権 | 再利用の鍵・寿命・全再計算テストを §2.3 と `cross-frame-state.txt` に登録。層の依存、可変 static、削除対象、MOD 統合を確認する |

### 4.2 大量の OOF に対する確保量（M9-2B）

共通の `position:relative` の下に兄弟を並べ、各兄弟に 2×2 の青い `absolute` を 1 個置いた。400×300、dpr 1、CPU。ホスト・描画器の生成から初回描画まで、`ThreadMXBean` で呼び出しスレッドの累積確保量を測った。単位は 10⁶ バイト。

| 兄弟数 | opacity 1 | opacity .5 | 差 |
| ---: | ---: | ---: | ---: |
| 500 | 9.23 MB | 11.87 MB | +2.64 MB |
| 1,000 | 17.53 MB | 24.33 MB | +6.80 MB |
| 2,000 | 34.42 MB | 55.02 MB | +20.60 MB |
| 4,000 | 67.98 MB | 140.74 MB | +72.76 MB |

**再実行**　`CompareRunMain audit`（`AuditLoads`。M6g-0）。2026-12-13 の開発機の値は opacity 1 / .5 で 500: 12.3 / 15.3 MB、1,000: 23.2 / 29.9 MB、2,000: 43.0 / 63.9 MB、4,000: 81.3 / 154.4 MB。

初回構築全体の参考値であり、差には効果の処理も含まれる。保持ヒープや毎フレームの確保上限とは別に扱う。

**M9-2B 後（2026-12-13）**　同じ負荷を新旧交互に 2 回ずつ（値は実行ごとに 1% 以内）。opacity 1 / .5 で 500: 12.2 / 14.6 MB（前 12.3 / 15.4）、1,000: 23.2 / 26.6 MB（前 23.5 / 30.0）、2,000: 44.6 / 50.2 MB（前 44.9 / 65.1）、4,000: 82.8 / 95.3 MB（前 83.7 / 156.3）。差は +2.4 / +3.4 / +5.6 / +12.5 MB で兄弟数に比例する（前は +3.1 / +6.5 / +20.2 / +72.6 MB）。比べた回数と確保した要素枠は `OofRouteCostTest` が子 1 個あたり 16 以下に固定する。`costGate` の `oof-siblings-1000 resizeexact`（兄弟の半分が不透明度 .5）は 9.31 MB / フレーム（修正前 10.78 MB）。

**シーンの組み立て（`paint-tree` の段）**　幅 380 / 390px の往復、20 フレームの p50。新旧の交互 3 回の中央値（`-Denderframe.threads=1`）。

| 兄弟数 | 経路なし（opacity 1） | 各兄弟が主（opacity .5） | 1 つの主の下の兄弟（opacity 1 / .5） |
| ---: | ---: | ---: | ---: |
| 1,000 | 9.97 → 3.12 ms | 9.14 → 4.56 ms・確保 12.71 → 9.11 MB | 7.14 → 4.41 / 10.79 → 3.43 ms |
| 2,000 | 47.45 → 12.01 ms | 23.65 → 15.14 ms・確保 33.55 → 18.52 MB | 29.88 → 7.60 / 45.61 → 10.62 ms |
| 4,000 | 267.38 → 22.07 ms | 70.83 → 28.57 ms・確保 98.35 → 37.04 MB | 125.58 → 15.21 / 267.24 → 23.53 ms |

### 4.3 WPT の基準

[summary.tsv](../../core/src/test/resources/wpt/tiers/summary.tsv) の真合格を使用する。JS 未実行の一致、crashtest、疑いのある結果は別集計。構文テストには別の分母がある。**主の指標は、合格に数えられる種類（reftest・layout・parsing）だけを分母にした率**にする: 段 1 の 21,018 件には数えない script 2,122・reftest-script 2,553・crashtest 589 が入り、全件を分母にすると全部直しても 75.0% が上限になる（2026-12-15）。全件の率も比較のために残す。

| 区分 | 合格 / 分母 | 判定 |
| --- | --- | --- |
| 段 1（数えられる種類） | **11,888 / 15,754（75.5%）** | reftest 11,172 / 14,224・layout 418 / 902・parsing 298 / 628。GA の目標は M6g ② で、GA 後の目標 90% 以上もこの分母で判定する。JS の要るテストは機能計画の P7g で別に測る |
| 段 1（全件） | **11,888 / 21,018（56.6%）** | M8-16 ⑦ の入らない行のはみ出す向きとキャプションの幅で +9・後退 0（CSS2 4,989 → 4,996: `absolute-non-replaced-width-021`〜`-024`・`padding-*-applies-to-015` 2・`text-align-white-space-005`、css-lists +1・css-pseudo +1）。段 2 は 1,079 → 1,078（`contain-size-011` の偶然の合格の入れ替わり。size 封じ込めは M8-20）。M8-16 ⑥ の行の高さ 0 の字形で +34（CSS2 4,956 → 4,989: linebox の line-height 32・`line-height-oof-descendants-001`、css-display +1・css-pseudo +1）。偶然の合格の入れ替わり 1（`font-size-adjust-zero-2`。`font-size-adjust` が未実装で、前は字形が消えて合っていた）。M8-16 ⑤ の `break-spaces` の割れる所で +13・後退 0（css-text 810 → 823: white-space の break-spaces 11・overflow-wrap 2）。M8-16 ④ のぶら下がる空白の揃えで +11・後退 0（css-text 799 → 810: white-space の pre-wrap-align 6・pre-wrap 3・pre-wrap-justify 2）。M8-16 ③ の要素の境目をまたぐ割れない並びで +25・後退 0（css-text 778 → 799: line-break +19・i18n +1・word-break +1、CSS2 +4〈インラインの margin と padding〉）。M8-16 ② の行分割クラスの全表と `line-break` で +168・後退 0（css-text 610 → 778: i18n +117〈line-break-opclns〉・line-break +38・white-space +7・word-break +2・text-align +1・構文 +3）。M8-16 ① の `::first-letter` で +340（CSS2 +319・css-pseudo +14・css-grid +3・selectors +3・css-display +1）。偶然の合格の入れ替わり 1（`first-letter-background-image`。背景の画像の右端の覆い、M9-3B）。`<script>` の印の 2 本は外れた（数えない）。段 2 は +1（css-ruby の `pseudo-first-letter`）。M8-15 の静的位置・inset の間の `height:auto`・UA の論理の余白で +302・後退 0（css-writing-modes +241〈縦書きの abs-pos 6 → 207 / 283〉・CSS2 +36・css-position +10・css-borders +6・css-grid +4・css-text +4・css-box +1）。`<script>` の印の 2 本（`hypothetical-box-dynamic`・`position-absolute-dynamic-static-position-inline`）は JS を走らせない描画が動いた後の正しい位置になって外れた（数えない）。M8-22 の flex の塊で +4・後退 0（css-align の表のセルの `align-content` 3・css-tables 1）。grid の塊は増減 0。M6g-1 の空白の扱い（要素の先頭の空白だけの文字を残す・保つ空白だけの行が高さを持つ・`pre-line` の改行を潰さない）で +39・後退 0（css-text +29・CSS2 +9・css-display +1）。M8-23 のビューポートのスクロールで +20・後退 0（css-grid +9・css-backgrounds +4・css-overflow +4〈`overflow-body-propagation-007`・`-008`・`-010`・`-012`〉・css-borders +1・css-flexbox +1・filter-effects +1）。M9-4 ①② で `individual-transform-combine` が合格（+1、後退 0）。M9-3B では属性名の小文字化で HTML の `content-attr-case-001` が合格、XHTML の `-002` が不合格。XML の大文字と小文字は区別しない。[増減の内訳](archive/12_plan_implementation_notes.md#wpt) |
| 段 2 | **1,078 / 3,414**（数えられる種類では 1,078 / 2,001・53.9%） | M8-16 ⑦ で css-contain −1（`contain-size-011` の偶然の合格の入れ替わり。size 封じ込めの内在サイズが未実装で、前はキャプションが幅 0 に詰まって合っていた）。M8-16 ③ で css-text-decor +1（`text-emphasis-punctuation-1`）・後退 0。M8-16 ① の `::first-letter` で css-ruby +1（`pseudo-first-letter`）・後退 0。M8-15 で +6（css-break +2・css-multicol +2・css-logical +1・css-text-decor +1）・後退 0。M6g-1 で css-ruby +1・後退 0。 M8-23 で css-contain +3（`contain-html-overflow-001`・`-002`・`contain-body-overflow-001`）・css-text-decor −3（`text-decoration-{underline,overline,line-through}-wavy-covers-whole-line-length-001` の mismatch。旧版の画像にも求める緑の波線の端は無く、合格は notref との別の差による偶然。body の `overflow` を伝えた後は notref と同じ絵になった。波線の端を描かない原因は未調査）。M9-3B ② の SVG の文書で +11（css-multicol +10・css-will-change +1）・後退 0。M9-3B ① の一覧の更新で +7（この段の分は +1。前の段の未記録の増加 +6〈css-ruby +4 ほか〉）、後退 0 |
| 構文・算出値 | 6,524 / 10,637 | `WptParsingRatchetTest` の記録。M8-16 ② の `line-break` で +15。M8-15 で +16（`height`・`min-height`・`max-height`・`block-size` の内在のキーワードを算出値に残した）。M9-3B ② の `image-orientation` で +16。M9-2A で `order-computed` +2（2^24 を超える整数）。文法は全てのプロパティ（314）を維持 |
| スモーク | 833 件・42 仕様 | 2026-12-16 に選び直した（M9-3B ② で組の `clip-path-shape-002` の偶然の一致が外れたため。一覧の育った分で 756 → 833）。Linux を含む CI で継続 |
| 夜間の全件 | 一覧と比べた後退 0（Linux の書体で合わない 44 本は `platform-linux.txt` に明示） | M6a-6（2026-12-15）。`full-tests.yml` の `wpt`（容器 `ubuntu:24.04`・書体 4 包み）が `scripts/wpt-nightly.sh` で毎晩。直前の HEAD でなく一覧と比べる |

M9-2 ① で `clip-opacity-out-of-flow` と `clip-path-blending-offset` が改善した。`mix-blend-mode-root-element-group` は参照側の修正で従来の偶然の一致が外れ、M9-2C ② で試験側の深い OOF の順序を直して合格した（試験と参照を別々に期待色で検査。`OofPaintOrderTest`）。

| 主な対象 | 集計 |
| --- | --- |
| 段 1・配置とテキスト | CSS2 4,952/6,133、css-pseudo 55/230、css-position 63/329、css-writing-modes 750/1,210、css-text 778/1,476、css-grid 876/1,468、css-flexbox 865/1,315、css-overflow 116/447、css-tables 127/297、css-sizing 329/634、selectors 161/770 |
| 段 1・描画 | compositing 36/67、css-backgrounds 298/490、css-borders 134/274、css-images 216/384、css-masking 293/505、css-transforms 516/915、filter-effects 169/372 |
| 段 2 | css-break 336/667、css-multicol 328/608、css-anchor-position 29/441、css-will-change 42/53、css-logical 45/89 |

<a id="structure-kpi"></a>

### 4.4 構造・性能の基準

各段の測定対象と時点を明記する。過去の条件と内訳は [記録 11](archive/11_plan_through_m9-2-1.md) と [記録 12](archive/12_plan_implementation_notes.md#kpi) を参照。

| 軸 | 指標 | 記録値 | 目標 |
| --- | --- | --- | --- |
| 拡張性 | CSS 追加 / 視覚機能追加 / 標準の要素の追加・修正の手編集 | 宣言 1 ファイル（新列挙なら 2）と Gradle 自動生成 / 視覚機能 8〜12 ファイル / 要素: 既存の部品を使う要素は定義 1 ファイル（`StandardElements`）と `ua.css`（`meter` で確かめた。2026-12-14・M9-3C ②。前は `progress` 9・`select` 14 ファイル）。部品の見た目の修正は部品の関数 1 ファイル、新しい部品は部品の列挙・関数・`BoxItemPainter` の分けの 3 か所を足す | 宣言元を維持 / 視覚機能 4 ファイル以内 / 要素は定義 1 ファイルと `ua.css`（M9-3C） |
| 構造 | 描画命令の部品の種類 / 要素の性質の判定元 | **0**（2026-12-14・M9-3C ②。前は `ElementType` の 10 種 `INPUT`〜`A`）/ **1**（要素定義の登録表 `ElementRegistry`。2026-12-14・M9-3C ①。前は `ElementTraits`・`BoxRole`・`ReplacedElements`・`ReplacedInput` の 4 か所） | 0 / 1（要素定義の登録表。M9-3C） |
| CSS | スタイル 7 群の文字列欄 / 数式 / 単位表 | M8-9 ① で 72/208、`CssMath` と `CssUnits` が各 1 | 複合値を型付き化し、数式・単位の決定元を維持 |
| 境界 | `css-parse` / `dom-tag` | **レイアウト・描画とも 0 / 0**（2026-12-17・M9-4 ③。前は描画の `BoxAnimation` のキーフレームの 5）。別集計の `css-helper` も **0**（前は `BoxAnimation` 4・`MotionCurve` 2・`OpList` 1。キーフレームの段と緩急を型付きにした） | 0 を維持 |
| 構造 | 保持プロトコル / 補間の所有者 | **1**（2026-12-14・M9-2F。前は 2）/ **1**（2026-12-17・M9-4 ⑦。前は 2。始動判定と混色・時間の規則は ①② で 1 か所〈`MotionParityTest` の差 7 → 0〉、③ の 1 で論理の側は不変の表 `MotionTable`、⑦ で描画の側のチャネルの曲線も書き手 `StyleAnimator` が同じ始動の時点に作って同じ表に載せ、2 本目の持ち手 `StyleMotion`・`StyleMotionLog` を消した） | 達成（M9 の完了条件の 1 つ） |
| 構造 | 縦書きの旧経路 / 後処理の段組切り出し / レイアウトの DOM 直接参照 | M8 完了時に各 0 | 0 を維持。寸法と基準線の式は `BoxSizing` と `Baselines` に集約 |
| 境界 | 描画の側からの生きた DOM の読み書き（番号・鍵を含む） | **0**（M9-3D。描画とレイアウトのクラスが参照する DOM の型のメンバーは 0。番人 `dom-read` から節の同一性の札の例外を外した。以前は `SceneLayer#key`・`HtmlNode#paintHandle` ほかを番人が見逃していた） | 0 |
| 操作 | 順序・精度・保持の履歴依存・ビュー混入 | Top Layer の順序と整数の精度は M9-2A で不一致 0（`TopLayerOrderTest`・`CssIntegerPrecisionTest`）。描画・当たり判定・ホイールの順と切り抜きは M9-2D で不一致 0（`SharedHitOrderTest`。4 文書の全点で画素の色と当たった箱が一致）。保持の拒否の履歴依存は M9-2E で 0（透明 → 不透明・逆向き・別文書・同じ鍵で変形・倍率・不透明度 0 の 11 例。CPU・GL・Vulkan で保持の採否が入力どおり、毎フレーム全面描画と画素一致）。ビュー混入は M6a-0 で不一致 0（`SurfaceContextIsolationTest`。2 面 × 6 フレーム × 4 通りの全画素・翻訳・文字の幅） | 不一致 0 を維持 |
| 起床 | 静止後の照会の真・照会による仕事・知らせ（100 回） | M6a-1 で呼び手・ワーカーとも 0 / 0 / 0（前はワーカーで真 100 回。`IdleWakeTest`・`AuditLoads`）。窓は静止中 1 秒ごとにしか起きず、論理のスレッドに仕事を入れない（前は 8 ms ごと）。動画・GIF のある頁から移った後・一時停止・終わった動画・止まった GIF の 100 回の照会で起床・描き直し 0、閉じない復号器 0（M6a-6。前は 100 / 100・1。`MediaLifetimeTest`） | 0 を維持 |
| 購読 | 子の切替で購読が増加 | M6a-0 で 100 回後と 1 回後が同数・閉じると 0（`SubscriptionLifetimeTest`）。1 回の変更で画面に無いページの導出を計算し直す回数 0（前は 100 回切り替えた後に 35） | 同数を維持 |
| **性能** | M3g CPU 描画器（`showcase` 900×600・`backdrop-filter` 込） | 実時間 **`13.7 ms`**（約 73 fps）・1 スレッド CPU `55.6 ms`・確保 `0.35 MB`・保持ヒープ差 `+2.9 MB` | 実時間 `≤ 15 ms`・確保 `< 1 MB`・ヒープ差 `≤ 6 MB` 維持（非退行） |
| **性能** | M3g GPU 重い動く層（GL 実時間 / GPU 時間） | **`0.109 ms`** / `0.106 ms` | M9 以降も非退行維持 |
| **計算量** | 1 件の文字の変更の 1 フレーム（560px のスクロール容器。1,000 / 4,000 / 16,000 件。CPU・1 スレッド・1 回の実行の p50） | ブロック 0.41 / 0.34 / 0.96 ms（16,000 件の確保 0.12 MB）、flex の列 0.97 / 1.42 / 11.1 ms（7.1 MB）、grid 4 列 1.45 / 2.56 / 14.0 ms（13.1 MB）、表 3.62 / 17.0 / 78.6 ms（68 MB）（2026-12-15・`0f71a918`）。表は M8-22 で **1.52 / 1.54 / 2.36 ms・16,000 行の確保 0.36 MB**（2026-12-18。HEAD 5.76 / 13.7 / 55.9 ms・62.2 MB と交互 3 回の中央値）、flex の列は **1.19 / 1.44 / 2.91 ms・0.22 MB**（前の版 1.76 / 3.08 / 9.72 ms・5.85 MB）、折り返す flex は **0.59 / 1.27 / 2.63 ms・0.23 MB**（前の版 1.14 / 2.75 / 9.20 ms・6.14 MB）、grid 4 列は **1.23 / 1.11 / 2.90 ms・0.17 MB**（2026-12-19。前の版 1.83 / 5.82 / 16.3 ms・15.5 MB）（2026-12-18〜19。`ItemCountScalingTest` が文字の変更と hover の整形・層・確保を 1,000 件と 16,000 件で比べる） | 組み直す数と確保が総数に比例しない（M8-22。時間は内訳から決める） |
| **計算量** | 文書の全体（ビューポート）のスクロール（`costGate`。`page-list` 500 / 4,000 行。`memoryAndLatencyGate`。8,000 行・カードの格子 3,000 枚） | 確保 **1,744 / 1,744 B / フレーム**（2026-12-18・M6g-1。スクロールの後に `:hover` を当て直すようにし、ゲートのポインタが行の境にあるので毎フレーム 2 行の hover を解き直す分を含む。当たり判定の作業域の引き継ぎ・受け手の無い境界の事象を作らないことで +4.5 KB → +120 B。前は 1,624 B。CPU の描画器 20,611 / 20,464 B。前は 44,227 / 44,224 B。内側の箱の `large-list` は 18,147 B）。`page-card-grid-3000` **1.84 ms**（前 5.92 ms。内側の箱の `card-grid-3000` は 1.96〜2.08 ms）。`page-list-8000` **0.63 ms**（前 0.23 ms。根の段を描き直して層を重ねる床）・増分 / 全組み **0.034**（2026-12-18・M8-23 ④） | 行の数に比例しない（達成）。格子は内側の箱と同じ桁（達成）。軽い頁の床は不透明な層の下の根の段を描かないことで下げる |
| **計算量** | CSSOM の問い（560px のスクロール容器の 16,000 行の表。`setScrollTop` か 1 行の高さの変更と `getBoundingClientRect` と 1 フレーム。CPU・1 スレッド。HEAD と交互 3 回の中央値） | スクロール **0.066 ms・2.6 KB**（前 17.77 ms・9.57 MB。全層の索引と組み直し）、高さの変更 34.1 ms・49.6 MB（前 47.8 ms・54.4 MB。残りは表の組み直しで M8-22）。問いの確保は 1,000 行と 16,000 行で同じ 3.9 KB / 回（`CssomAfterChangeTest#oneQueryDoesNotScaleWithTheRowCount`。全層の索引を戻す変異で 6.3 / 100 MB）（2026-12-18・M8-21） | 問いの費用と確保が行の総数に比例しないことを維持 |
| **計算量** | Grid の dense 2,000 件の幅の往復（§4.5。交互 3 回の中央値） | レイアウト p50 **5.10 ms**・確保 **16.57 MB / フレーム**（2026-12-13・M8-11。前は 129.31 ms・196.80 MB）。dense の訪問は件数に比例（`GridOccupancyTest`） | 訪問の二次増加 0 を維持。row との差を増やさない |
| **計算量** | 前回の子の断片の照合（§4.5 の幅の往復。交互 3 回の中央値） | Grid の row 2,000 件のレイアウト p50 **2.06 ms**（前 3.89 ms）、absolute 2,000 個の包含ブロック **0.71 ms**（前 2.48 ms）（2026-12-13・M8-12）。比べる回数は子 1 個あたり 8 回以下（`PriorChildrenTest`。グリッド・flex・流れの外の箱 × 5 手） | 訪問の二次増加 0 を維持 |
| **計算量** | 流れの外の層の振り分けと差し込み（§4.2 の兄弟。交互 3 回の中央値） | 兄弟 4,000 個のシーンの組み立て: 経路なし **22.07 ms**（前 267.38 ms）、各兄弟が主 **28.57 ms**・確保 **37.04 MB / フレーム**（前 70.83 ms・98.35 MB）（2026-12-13・M9-2B）。比べた回数・確保した枠は子 1 個あたり 16 以下（`OofRouteCostTest`。4 つの形 × 500〜2,000 個）。`costGate` の `oof-siblings-1000 resizeexact` | 訪問・確保の二次増加 0 を維持 |
| **計算量** | 兄弟を対象にする `:has()` の 2,000 件の末尾の切り替え（§4.5。交互 3 回の中央値） | `:has(+ .active)` **0.20 ms**・`:has(~ .active)` **2.08 ms**（2026-12-13・M7-7。前は 11.49・49.94 ms）。`+` は持ち主ごとに 1 個、`~` の訪問と無効化の歩きは件数に比例（`SiblingHasScanTest`・`NonLocalReachWalkTest`） | 訪問の二次増加 0 を維持 |
| **計算量** | 背景効果のある差分描画（§4.5 の交差しない 2 例・160 回） | 全面描画 **0 / 0 回**（2026-12-13・M9-2I。前は 160 / 160 回）。CPU・GL・Vulkan の 17 場面で差分描画が全面描画と毎フレーム画素一致し、温まった後の全面 0（`BackdropDamageTest`・`GlBackdropDamageTest`・`VkBackdropDamageTest`） | 0 を維持。シーンの違いで全面にする理由は `::backdrop`・ビューポート・文書のスクロールほか（`SceneDamage`） |
| **計算量** | 曲線の節を引く訪問（`RealDocumentScript` の手順の合計） | voidwave **12,192**・animation_test **6,000**（2026-12-14・M9-2G。前は 28,097・8,470。本走査 21,794・11,499 は不変） | 道を層割りと共有したまま、層を保たない描画器は道を作らない |
| **構造** | GPU の行の上下を返す所 / CPU・GL・Vulkan の 3 者の比べ | **1**（`GlSurface#present`。前は 17）/ 非等方の拡縮・複数のフィルターと `clip-path`・14 段の切り抜きで CPU との差 ≤ 4、GL と Vulkan の差 0（2026-12-14・M9-2G。`VkBoundaryEffectsTest`） | 1 を維持 |
| **資源** | 予算の長時間試験（`:core:resourceSoak`。CPU の面 2・GPU の描画器 1〈RHI の記録〉・注入した時計の 60 Hz・面の生成と破棄／リサイズ／縮小と復旧／低メモリの知らせを毎分） | 30 分の試験（108,000 フレーム・面の生成と破棄・リサイズ・縮小と復旧・低メモリの知らせを毎分）で、最大 CPU 5.06 MB・GPU 3.17 MB、回収後 2.02 / 1.92 MB、分の終わり 3.49 / 2.33 MB、確保 1,124 回 / 分、返した量 1.88 MB / 分が 30 分とも同じ値。フレームの p99 4.2〜6.1 ms、縮めた上限は毎分守り、閉じた後は 0 B・面 0・テクスチャ 0（2026-12-14・M9-2J。直す前は GPU が 4 分目に 3.17 → 6.17 MB）。 | 回収後の残量と分の終わりの量が分を重ねて増えない・縮めた上限を守る・閉じた後 0（`ResourceSoakTest` は 6 分の短い版を常時） |
| **資源** | GPU 作業層（§4.5 の幅の往復。RHI の記録） | **3 枚・442,368 バイト**、静止 8 フレームで **0 枚**（2026-12-13・M9-2H。前は 96 枚・止まっても 96 枚） | 往復で増えない・静止後 0 を維持（`AuditLoadsTest`・`GpuWorkLayersTest`） |
| **性能** | 不透明度の層のカード 300 枚と散った動く部品（MOD の面 1152×768@2・GL のタイマークエリ・1,200 フレームの中央値。交互 3 回） | **部品 30 個 `0.84 ms`・10 個 `0.091 ms`・5 個 `0.084 ms`**（2026-12-12・M9-1 ⑦。M9-1 の前〈`e543cc5a`〉は 4.20・0.58・0.33 ms。描く命令 187 → 8 / フレーム） | 記録（M9-1 の完了の判定。非退行を維持） |
| **性能** | `memoryAndLatencyGate`（3 回中央値・1 スレッド） | `showcase open` 12.2 ms・`resizeexact` 7.77 ms・`voidwave` 36.5 ms・`fontsize` 31.1 ms・`inherited` 4.59 ms・`child` 1.89 ms・`scroll` 1.12/0.63 ms（文書全体の行は M8-23 でビューポートのスクロール。④ で中身を保持層にして 0.24 → 0.63 ms、カードの格子は 5.92 → 1.84 ms）・`card-grid` 3.74 ms・`animate` 13.2 ms。M8-13 後の Arial の font-size は交互 3 回で 171 → **27.9 ms** | 全行で現行ゲートの上限を維持 |
| **性能** | 段組 400 段落 / 入れ子 400 の増分対全組み | M8-7 ⑨ 後の Windows で 0.110 / 0.185。入れ子は 1,000 フレーム暖機 | 上限 0.25 / 0.30。時間・保持ヒープも現行上限内 |
| **性能** | Chrome 比（開発機） | M6g-1 の 71 場面（GL 35・CPU 描画 36。表・grid・flex の 5 操作と CSSOM の問いを含む）、全スレッドの 1 フレームの CPU 時間、3 組の比の中央値。表示の照合は 71 場面とも「同じ」。2026-12-18・Chrome 159・47 分 43 秒。詳細は [BENCHMARK](../BENCHMARK.md)（M6g-0 の 25 場面の値は記録） | M6h で §4.6 により判定。GA は全場面 ≤ 1.15 |
| **性能** | 1.15 倍以内（cpu。34 場面） | GL: 表・grid・flex の挿入と削除 1.10・0.43・0.69、直接のスクロール 0.53・0.62・0.98、問い 0.72・0.76・0.77（問いの区間だけなら 0.23〜0.31）、grid の文字 0.98、large-list の幅 0.33・font-size 0.39・文字 0.83・スクロール 0.66・ホイール 1.13・挿入 1.13、varied-list の幅 1.05・font-size 0.77・継承 0.62・スクロール 0.74・挿入 0.80、showcase の hover 1.00。CPU 描画: 表の挿入 0.96・スクロール 0.63・問い 0.47、flex の挿入 0.83、grid の挿入 0.64・文字 0.90、large-list の幅 0.39・font-size 0.40・文字 0.51、varied-list の幅 1.04・font-size 0.79・継承 0.68。開く（定常）0.93〜1.03 | 維持 |
| **性能** | 超過場面と内訳（cpu。32 場面） | GL: showcase の幅 2.23・style 1.68・文字 1.31、表の文字 1.83、flex の hover 1.76・文字 1.61、varied-list のホイール 1.61（styleLayout 108 倍。スクロールの後の hover の解き直し）、grid の hover 1.44、静止のアニメーション 1.41、large-list の hover 1.33。CPU 描画: showcase の文字 4.00・style 3.77・hover 2.21・DPR 2 で 2.54・幅 2.11、grid の hover 2.69、large-list の挿入 2.59、flex の問い 2.23・スクロール 2.08 など（全場面は BENCHMARK）。根は 1 要素を解く費用（hover の styleLayout: showcase 19.4・grid 2.95）と描く費用（表の挿入の draw 4.05・varied-list のホイール 7.97）。table-2000 の hover の GL は未判定 | M9-5 で再測定 |
| **性能** | CPU の 1 画素の時間（M9-2K P2。900×600 に 200×200 の箱 6 つを全面・1 スレッド・HEAD `d6ebfaf8` と交互 3 回 × 3 の中央値） | 画像の拡縮（10° 回転）37.3 → **10.4 ns**・回転なし 36.0 → **8.8 ns**、縮小（9 標本）308 → **80 ns**、色のフィルター 24.5 → **3.6 ns**、雑音の画像の色のフィルター 60 → **20 ns**（2026-12-14）。`LayerCost.Weights.CPU` の画像 10・色のフィルター 2.6 | 非退行。縮小はスパイクで決める |
| **メモリ** | `varied-list-2000` / `large-list-2000` | M8-6 ② の保持ヒープ 12.43 / 2.38 MB | ヒープ 13.5 / 4.1 MB、保持画素 10 / 20 MB 以内 |
| **メモリ** | GC 停止（p99 / 最長・JFR） | `:core` 単体 **4.65 / 4.65 ms**（M3f-10・`LogicWorkerProbeMain`。MOD は MC 側起因で最長 21.8 ms） | `:core` 単体 **p99 `≤ 10.5 ms`・最長 `≤ 16.7 ms`**（M3f-10 達成。以後非退行） |
| **構造** | 描画時だけの双方向の並べ替え | **`0`**（2026-12-09・M8-6 ①。並べ替えは `InlineBidi`・`BidiLine` の 2 か所。描画は片を描く順にするだけ。入力欄・placeholder の 1 つの文字列は除く） | `0` を維持 |
| **構造** | 経路数 / 中間表現段数 / 1,000 行超クラス / `UNGUARDED` 状態 | **`1` / `3 段` / `0` / `0`** | 全項目現状維持（`1` / `3` / `0` / `0`） |
| **構造** | [M6a-7](#m6a-7) の削除・整理 | **未判定 0 件・統合後の旧実装 0 件**（2026-12-18。17 件を統合、うち 3 件は一部を理由つきで維持）。同一本体は 96 組・207 宣言（調査時 `8954b06d`）→ **80 組・170 宣言** | 未判定 0 件、統合後の旧実装 0 件を維持。機械的な一致数は参考値 |
| **構造** | 可変 static / `ThreadLocal` / 旧名ファイル | `20`（不変表を除く。M6a-3 で設定の 11 欄を MOD へ移して 31 → 20。分類のうち不変表を除く行は M8-8 ③ で 63 → 59、M6a-3 で設定の 14 行を移して 45。上限も締めた）/ `3` / `1,478` | 可変 static `≤ 20`・分類 `≤ 45`（M7-0 で不変表除外・`<=`。M8-8 ③ で 63 → 59、M6a-3 で 31 → 20・59 → 45）・旧名 `0`（M6a-4） |
| **境界** | core と MOD から相手のファイルを直接読む箇所 / `:core` 系の Minecraft の名前 | M6a-3 で両方向の参照と固有名はすべて 0 | 0 を維持 |
| **境界** | MOD が使う core の内部型・パッケージ | `mod-internal-imports.txt` の登録は 101 行、うち `core.paint`・`core.dom` は 47 行（2026-12-17） | 台帳の項目を増やさず、M6a-5 の前に `core.paint`・`core.dom` を 0 にする |
| **依存** | `:core`系 `org.lwjgl` / `com.sun.jna` / 同梱ネイティブ | `:core-lwjgl` 4 のみ / `0` / `0`（MOD も `0`） | 現状維持（GA 条件達成済み） |

<a id="measurements"></a>

### 4.5 性能監査の実測値（4ae2a43d・修正前）

開発機は Windows、Core i9-12900K、Java 21、Chrome 158。下記は回帰試験の出発点。**再実行**は `CompareRunMain audit`（`AuditLoads`。M6g-0）で Grid・兄弟セレクタ・GPU 作業層・差分描画・静止の 6 種を :core だけで回し、正しい値が決まっている 4 種は期待値と直す段を表に出す。

2026-12-13 の開発機（JVM の制限なし）の値: dense 2,000 件のレイアウト p50 64.1 ms・確保 196 MB / フレーム、`i.active` / `:has(+)` / `:has(~)` 0.15 / 9.98 / 47.3 ms、作業層 3 → 96 枚（8,897,280 バイト。M9-2H 後は 3 枚・442,368 バイト、静止後 0 枚）、背景効果の全面 160 / 160 回（M9-2I 後は 0 / 0 回）、ワーカー方式の静止の照会の真 100 / 100 回（M6a-1 後は 0 / 100 回）。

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

本エンジン側はシーン更新も含む。処理区間が異なるため、この表から描画速度や表示遅延の倍率を算出しない。別に、空の auto-fit 列の例では青い子の左端が本エンジンで 100px、Chrome で 0px だった（M8-11 で 0px）。

**M8-11 後（2026-12-13）**　同じ負荷（`AuditLoads.gridFlow`。JVM の制限なし）の交互 3 回の中央値で、dense の p50 は 500 / 1,000 / 2,000 件で 1.09 / 1.86 / 5.10 ms（前 7.93 / 35.52 / 129.31 ms）、確保は 4.30 / 8.36 / 16.57 MB / フレーム（前 14.56 / 52.12 / 196.80 MB）。row は別の交互 3 回で 1,000 / 2,000 件 2.03 / 5.07 ms（前 1.93 / 5.24 ms。雑音の範囲）。

**M8-12 後（2026-12-13）**　row の交互 3 回の中央値（`-Denderframe.threads=1`）で 1,000 / 2,000 件 1.73 / 3.89 → 1.64 / 2.06 ms。1,000 件から 2,000 件の伸びが件数比に近づいた（前回断片の照合の二次を解消）。確保は変わらず。

**兄弟セレクタ**は 2,000 要素の末尾で `active` を切り替え、属性変更から `flushInvalidation()` までを測定した。p50 は `i.active` 0.075 ms、`i:has(+ .active)` 12.11 ms、`i:has(~ .active)` 44.59 ms。表示が変わる要素数も異なるため、M7-7 では一致数と候補訪問数を分ける。

**M7-7 後（2026-12-13）**　同じ負荷の交互 3 回の中央値で、2,000 件の `i:has(+ .active)` は 11.49 → 0.20 ms、`i:has(~ .active)` は 49.94 → 2.08 ms（500 / 1,000 件は 0.26 / 0.22 ms と 1.74 / 2.03 ms。`i.active` は 0.20 ms で変わらず）。候補の訪問数は `SiblingHasScanTest` が件数に比例することを確かめる。

#### GPU 作業層・背景効果・起床

| 試験 | 条件 | 修正前の観測 |
| --- | --- | --- |
| GL 作業層 | 400×300。高さ 110px、`filter:blur(3px)` と `will-change:transform` を持つ要素の幅を 120〜151px まで 1px ずつ変更し、その後固定 | 1 / 8 / 16 / 24 / 32 フレームで 3 / 24 / 48 / 72 / 96 枚。32 フレームで 8,897,280 バイト、48 フレームでも 96 枚。`will-change` なしは 3 枚・1,440,000 バイト。RGBA8 の寸法換算で、ドライバの実測値は含まない。**M9-2H 後（2026-12-13）**: 1〜32 フレームで常に 3 枚・32 フレームで 442,368 バイト（物理寸法）、40・48 フレームで 0 枚（描き直さない空きを 8 フレームで閉じる）。`will-change` なしも 3 枚 → 0 枚 |
| CPU の差分描画 | 800×600 のグラデーション背景で右下の 10×10 の色だけを変更する。40×40 の `backdrop-filter:blur(5px)` を左上または画面外の y=900px に置く | 160 回中の全面描画は、効果なし 0 回、左上 160 回、画面外 160 回。参考 p50 は順に 0.16〜0.58 / 6.11 / 5.35 ms。**M9-2I 後（2026-12-13）**: 左上・画面外とも 0 回（`BackdropDamageTest` が固定）。参考 p50（単回。交互 A/B ではない）は効果なし 0.19・左上 0.14・画面外 0.10 ms |
| 静止画面 | アニメーションとタイマーがない文書で、毎回ワーカーの完了を待って `needsFrame()` を 100 回照会 | 真は呼び出しスレッド方式 0 回、ワーカー方式 100 回。実際の再描画回数とは区別する（M6a-1 後は両方 0 回・照会で入る仕事 0） |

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

**GA の既存条件**は、M6g-0・M6g-1 で条件を揃えた全対象場面（M6g-1 で足す表・grid・flex を含む）で Chrome 比 1.15 倍以下。届いていない場面は M9-5 が受け持つ。これは互角の判定である。Chrome を上回ったと報告する場合は、同じ表示結果の同一区間で比が 1 未満になり、反復のばらつきを考慮しても差が残る場面を明示する。測れなかった場面は未判定として残す。

| 環境 | 主に確認すること |
| --- | --- |
| 開発機の制限試験 | JVM 認識プロセッサ数 2 / 4、ヒープ 512 MiB、CPU 描画。並列度の影響と確保量を継続監視 |
| 低性能 PC 実機 | 低消費電力 CPU・内蔵 GPU、1080p、60 Hz。CPU 型番、メモリ、GPU、ドライバ、電源設定、dpr を記録。CPU 描画と GPU 描画を区別。手順は [低性能 PC での計測の手順](../LOW_END_PC_MEASUREMENT.md)（`scripts/lowend-measure.ps1`）。**初回 2026-12-18**: Surface Pro 8（i7-1185G7 4 コア・Iris Xe・2880×1920 の DPR 2・AC・バランス・Chrome 159・`143e3a45`）、71 場面・72 分。値は下の「初回の実測」と [BENCHMARK](../BENCHMARK.md) |
| 標準機・高 DPI | 4〜8 コア機、dpr 1 / 1.5 / 2。表示面積と物理画素数の影響を分ける |
| Minecraft 同時実行 | ゲームと複数の UI を同時に動かし、UI 単体とゲーム全体の遅延・メモリを記録 |
| 長時間負荷 | Grid、兄弟セレクタ、背景効果、連続リサイズ、ビュー開閉を反復。30 分以上の推移と静止後の回収量を記録 |

**以下は暫定目標。** M6g-0 で測定方法を固定し、低性能実機で場面別の費用内訳と再現性を確認してから採否を決める。既存ゲートを緩めず、制限付き JVM の数字を低性能実機の結果として扱わない。

| 指標 | 暫定目標 | 測定の範囲 |
| --- | --- | --- |
| 静止時 | 不要な描画・起床 0 | タイマー期限前、未処理入力なし |
| hover・スクロール | 各 p95 ≤ 4 ms | 定常時のエンジン側フレーム処理 |
| 通常入力・アニメーション | 入力更新 p99 ≤ 8 ms、アニメーション p99 ≤ 12 ms | CPU 側の処理。入力から提示までの p95・p99・最大値も別に記録 |
| 60 Hz のフレーム落ち | 1% 未満 | 連続して表示更新が必要な区間で、予定した表示機会に新しいフレームが間に合わなかった割合 |
| 通常操作の確保量 | 平均 ≤ 256 KiB / フレーム | 局所更新を対象とし、全体再整形・初回表示を分離。ワーカーを含む合計も測る |
| 主要場面の Chrome 比 | 各場面で中央値 ≤ 0.8 倍を目指す | 同一条件の入力から提示まで。対応する CPU・GPU の時間も個別に報告 |
| 資源と計算量 | 回収後の継続増加 0、対象の二次探索 0 | M9-2H/J の反復試験と M7-7・M8-11/12・M9-2B の指定系列 |

**初回の実測（2026-12-18・上の低性能 PC。:core の toSubmit の分布、3 回の中央値）**

| 指標 | 結果 | 届かない場面 |
| --- | --- | --- |
| 表示の照合と Chrome 比 | 71 場面とも「同じ」。cpu の比は 1.15 倍以下 59（1 未満 51）・超える 6・未判定 2（Chrome が hover を 300 中 297 だけ反映）。超えるのは table の文字 1.35 / 1.24（CPU / GL）、showcase の幅 1.29・文字 1.25・style 1.23（CPU）、flex の hover 1.21（GL）。開発機より比が良いのは Chrome 側が相対的に大きく伸びたためで、:core が速いのではない | §4.4 の開発機の 32 場面と同じ根（M9-5） |
| 静止時 | 未測定（`-Audit` を付けていない） | — |
| hover・スクロール p95 ≤ 4 ms | 大半は 1.3〜2.4 ms | table-2000 の hover 9.0 / 9.3、varied-list-2000 のホイール 6.4 / 5.2（スクロールの後の hover の解き直し。styleLayout 比 60〜69 倍） |
| 入力更新 p99 ≤ 8 ms | 未達が多い | table-2000 の文字 30.8 / 32.6・子 30.2 / 30.7、varied-list-2000 の font-size 73.7 / 87.9・幅 47.2 / 50.7、large-list-2000 の font-size 16.3 / 15.4、table-2000 の hover 10.1 / 9.7、grid-2000 の子（CPU）8.2 |
| アニメーション p99 ≤ 12 ms | animation_test の静止 2.0 / 2.6 ms | なし |
| 60 Hz のフレーム落ち 1% 未満 | 未達あり | table-2000 の子 300 / 300・文字 268 / 300（Chrome 4 / 2・0 / 0。確保 約 18 MB / フレーム。[M8-22](#m8-22)）。varied-list-2000 の font-size・幅は両側とも落ちる（:core 300、Chrome 722・149）。large-list-2000 の font-size 2（Chrome 17） |
| その他 | 開く（定常）は 0.80〜1.06 倍だが、プロセスで最初の 1 回は :core 1.0〜1.5 秒・Chrome 0.10〜0.24 秒（5〜11 倍）。Iris Xe では GL の draw が同じ場面の CPU 描画より重い（table の子の draw 比 5.7 対 1.1、スクロール 2.1〜2.7 対 0.3〜0.5）。varied-list-2000 の文書の高さが 3px 違う（21,509 / 21,512。許す差 4px の内） | 最初の 1 回の開く・GL の描く命令の費用は M9-5 で扱う |

<a id="rules"></a>

## 5. 運用ルール

1. 本流の順序と進捗は §3.1、GA 後の Track P は [機能計画](ENGINE_FEATURE_PLAN.md) §2 に集約する。
2. 不具合は最初に情報が失われた境界で直す。表現の欠落を補うためのキャッシュや後処理を増やさない。
3. 変更検知の入口は `ChangeLedger` のみ。DOM の汚れ印・版番号を追加しない。フレームを跨ぐ状態は §2.3 と `cross-frame-state.txt` に鍵と全再計算の `@Test` を登録し、`MAX_UNGUARDED = 0` を維持する。
4. 新規のプロセス共有の可変状態、`Shortcut`、プロセス共通エポック、業務状態を持つ `ThreadLocal` を禁止する。凍結した例外は §3.2 のみ。不変の参照表は可変 static に数えない。
5. 1,000 行超クラスは 0。新規の手書きクラスは 600 行以内を目安とし、自動生成コードはこの目安から除く。総行数に上限を置かず、行数合わせの単一継承を作らない。
6. 正しさと性能は §4.1 で判定する。測定区間と環境を明記し、旧計測値・比較可能な新計測値・暫定目標を区別する。未測定の値は目標達成の根拠に使わない。
7. 新経路への切替と旧経路の削除を同じ段で行う。消す予定の型に恒久的な処理を追加しない。各段の完了条件と共通判定を満たしてから完了とする。
8. §0、§3.1 の状態、§4 の現行値を上書きし、契約変更時は §1〜3 も同期する。**実装前は対象・手順・前提・検証例・完了条件を詳しく書く。実装後は成果と残る制約を短くまとめる。** 進行中は完了分と残作業を分ける。試行の経緯、実装の詳細、過去の測定内訳はコミット本文または `archive/` に移し、該当段から参照できるようにする。

<a id="references"></a>

## 6. アーカイブおよび他文書との関係

- [記録 12](archive/12_plan_implementation_notes.md) は 2026-12-17 の整理前の実装・検証記録。M7-7、M8-10〜14、M9-2〜4、M6 の完了分と当時の KPI を収録。
- [記録 11](archive/11_plan_through_m9-2-1.md) は M9-2 ① までの監査、旧設計、M7・M8 の完了記録、WPT・性能測定の推移。旧手順は履歴として参照する。
- [記録 10](archive/10_plan_section0_history_through_m8-6a.md) は M8-6 前半までの現在地欄の履歴。
- 2026-12-07（M3g 完了直後）までの本編全文（決定 A〜CP、M3e・M3f・M3g・M6b〜M6j の作業記録、§4.1 の旧内訳）は [`archive/09_plan_v3_through_m3g.md`](archive/09_plan_v3_through_m3g.md) に原文のまま退避した。
- 旧計画（C/K/L/W 系）、`§6-1〜205` の知見（`RegressionCatalogTest` が参照する付録 3）、および過去のフェーズ詳細（付録 6・7、`archive/00`〜`08`）は [`ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md`](ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md) から辿れる。
- GA（v2.0.0）後の機能拡張・ホスト拡張・ベンチ比較は [`ENGINE_FEATURE_PLAN.md`](ENGINE_FEATURE_PLAN.md) が扱う（本計画の M3f-7 スクロール・M6c/M6j 装飾延期分も同書へ統合済み）。
- 実装全体像・性能値・対応範囲の公開文書は [`../ARCHITECTURE.md`](../ARCHITECTURE.md)・[`../BENCHMARK.md`](../BENCHMARK.md)・[`../COVERAGE.md`](../COVERAGE.md) を本計画の完了に合わせて同期する。
