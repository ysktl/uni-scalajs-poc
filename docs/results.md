# 検証結果と発見事項

- 日付: 2026-12-12
- Scala 3.9.0 / Scala.js 1.23.0 / sbt 2.1.2 / Uni 2026.12.1 / JDK 25.0.5.1
- Node.js 26.14.0 / Vite 8.4.2 / Tailwind CSS 4.3.5 / Monaco 0.58.0 / Playwright 1.66.0
- ブラウザ: Chromium (Playwright 同梱), Firefox (同)。WebKit は CI（GitHub Actions, Ubuntu）でのみ検証（後述）
- OS: Linux 6.18 (WSL2)。CI は GitHub Actions で実行している（sbt 2 は CI では `--server` で動かす。thin client だとサーバー起動がタイムアウトし、`sbt print` の出力に制御文字が混ざる）

数値はこの WSL2 環境で1回ずつ測ったもの。絶対値より、行数・方式による差と増え方を見てほしい。

## まとめ

| # | 項目 | 結果 | 点数 (5段階) |
|---|---|---|---|
| 1 | DataGrid | uni-ui の仮想化 `DataTable` は 100k 行でも全操作が約115ms以内、スクロールは60fps。全行を DOM に置く方式は 50k 行から実用外 | 4 |
| 2 | Monaco | 表示・双方向同期・診断マーカー・再マウント・破棄まで動作。facade は約90行。ただし onMount の順序問題（発見2）への対処が必要 | 4 |
| 3 | Rx ライフサイクル | uni-dom が管理する購読は数千回の mount/unmount でも残らない。**同じタスク内で mount→unmount すると `onMount` が `beforeUnmount` の後に呼ばれ、onMount で確保したものがリークする** | 3 |
| 4 | Playwright + CI | ローカルで Chromium 27件×5回 = 135件、失敗0（2.1分）。Firefox も全件成功。sbt-uni-playwright で Scala のコンポーネントテストもブラウザで動く | 4（GitHub Actions で Chromium/Firefox/WebKit 全件成功） |
| 5 | Vite / Tailwind | 公式プラグインで独自スクリプトなしに統合できた。Tailwind が Scala ソースを走査。Scala 変更は約2秒でページ再読込（HMR ではない） | 4 |

重み付け合計（25/20/25/15/15）: 3.75。ライフサイクルの問題は回避策が明確で、局所的に対処できる。そのため「**条件付きで採用可能**」と判断する。条件は下の「採用判断」に書いた。

---

## 重要な発見

### 発見1: 行ごとに共有 `RxVar` を購読すると、行の削除が O(n²) になる

全行をDOMに置くテーブルで、各行が選択状態 `selected: RxVar[Set[Id]]` を `selected.map(...)` で購読していた。この構成で検索して行を大量に消すと、行数の2乗で遅くなった。

| 行数 | 検索（約9割の行を削除） 行ごとRxあり | 行ごとRxなし |
|---:|---:|---:|
| 10,000 | 633 ms | 185 ms |
| 50,000 | **17,034 ms** | 1,021 ms |
| 100,000 | 66,745 ms（初回計測） | 2,162 ms |

- **原因**: `RxVar` は購読者を `Vector` に持ち、購読解除のたびに `subscribers.filterNot(_ eq s)` を実行する（`uni-core/.../rx/RxVar.scala`）。解除1回が O(n) なので、n 行を消すと O(n²) になる。
- **確認方法**: 選択状態を行の値に含め（`(Employee, Boolean)`）、行に購読を持たせない版（`GridMode.Plain`）を作った。50k 行で 17 秒が 1 秒になった。
- **副作用**: 行ごとに購読していると、1行を選択しただけで**全行の class 属性が書き直される**（10k 行で属性変更 10,000 件）。購読している全行に値が届き、uni-dom は前と同じ値でも属性を書く。
- **示唆**: 大きなリストでは「行が共有状態を購読する」書き方を避け、変化は値として `each` に渡す。Uni 側では購読者の集合を `LinkedHashSet` などに変えれば直せそう（upstream への報告候補）。

### 発見2: 同じタスク内で mount→unmount すると、`onMount` が `beforeUnmount` の後に呼ばれる

uni-dom は `onMount` を MutationObserver のコールバック（マイクロタスク）から呼ぶ（`DomRenderer.renderMounted`）。そのため、同じタスクの中でマウントしてすぐアンマウントすると、次の順で呼ばれる。

```
beforeUnmount → onMount
```

`onMount` で `addEventListener` や `setInterval` を行うコンポーネントは、この順序だと解放されないリソースを残す。

| 条件（100サイクル） | late onMount | 残ったリスナー | 残ったタイマー |
|---|---:|---:|---:|
| 次のタスクでアンマウント（通常） | 0 | 0 | 0 |
| 同じタスクでアンマウント・ガードなし | 100 | **100** | **100** |
| 同じタスクでアンマウント・ガードあり | 100 | 0 | 0 |

- 最小の再現は `modules/app/src/test/scala/poc/app/ComponentTest.scala` の `LifecycleOrderTest`（ブラウザで実行、イベント順が `Seq("unmount", "mount")` になる）。
- 実際に起きる場面: Rx の値が同じイベントハンドラ内で2回切り替わったとき。たとえば `editorVisible.update(!_)` を2回呼ぶ、ルーティングで一瞬だけ別ページを経由する、などの場合。
- 回避策: `beforeUnmount` でフラグを立て、`onMount` ではフラグを見て何もしない（`MonacoEditor`、`OnMountGuard.Guarded`）。Monaco のように `onMount` で外部ライブラリを初期化する部品には、すべてこのガードが必要。
- E2E テスト `same-task unmount runs onMount late` は、この挙動を記録するテストにしてある。Uni が順序を直すとこのテストが落ちるので、そのときはこの節を更新する。

### 発見3: `renderTo` が返す `Cancelable` は DOM ノードを外さない

`DomRenderer.renderTo(host, element)` の `cancel` を呼ぶと、購読・リスナー・`beforeUnmount` は解放される。しかしノードは `host` に残る（100サイクルで100個残った）。Rx の切り替えで外す場合（`slot.map(...)`）は、ノードも外れる。手動でマウントする場合は、呼び出し側でノードを除去する必要がある。

### 発見4: uni-dom が管理する購読は確実に解放される

Rx の切り替え・`renderTo`+`cancel` のどちらでも、次の結果だった。

- 2000サイクル（各サイクルで共有 RxVar・自身の RxVar・`Rx.intervalMillis` の3つを購読）の後、購読の残りは0
- 破棄後に値が届いた回数（zombie）は0
- タイマーが実際に発火する条件（各サイクル 5ms 保持）でも同じ結果

購読数は `Rx.variable(()).flatMap(...).onCancel(...)` で包んで数えた（`Scope.track`）。グローバルなリスナー数は `web/probes.js` が `window`/`document` の `addEventListener` を包んで数えた。サイクル数を増やしてもヒープは増えなかった（Chromium、`--enable-precise-memory-info`）。

### 発見5: 計測の落とし穴（数値を読むときの注意）

- 最初の計測では、グローバルリスナーが 3→17 に増えた。原因は、Playwright がクリック時に入れる計装用リスナー（`__playwright_global_listeners_check__` など）と、macrotask executor が最初に使われたときに登録する `message` リスナーだった。ベースラインをイベントループ1周後に取るように変えて解消した。
- `performance.memory` はフラグなしだと値が丸められ、ほぼ変化しない。さらに `gc()` を1回呼ぶだけでは回収しきれない。perf.spec の heapMb はこの影響を受けているので、下の表のヒープ値は `gc()` を3回呼んで測り直したもの。

---

## 検証項目1: DataGrid

### 実施内容
- 9列（ID, Name, City, Dept, Level, Salary, Age, Score, Active）、決定的に生成したダミーデータ 10k / 50k / 100k 行
- 3方式を比較
  - **Virtual**: uni-ui の `DataTable`（仮想化。表示範囲の行だけを描画）
  - **Plain**: `<table>` に `each` で全行を描画。選択状態は行の値に含める
  - **PlainRowRx**: Plain と同じだが、各行が `selected` を購読する
- 操作: クイック検索、型付きクエリ、ソート、行選択（複数）、1行更新、100行更新、選択行の一括昇給
- 計測: 同期部分と次フレームまでの時間（`performance.now()`）、DOM変更数（MutationObserver）、スクロール中のフレーム間隔、Long Task 数、ヒープ

### 結果: 成功（仮想化方式）

#### 定量データ（Chromium, 次フレームまでの ms）

| 行数 | 方式 | DOMノード | ヒープ | 検索 | 検索解除 | ソート | 1行更新 | 選択 | スクロール p95 / 50ms超 |
|---:|---|---:|---:|---:|---:|---:|---:|---:|---|
| 10k | Virtual | 553 | 20 MB | 14 | 16 | 24 | 13 | – | 17 / 0 |
| 10k | Plain | 100k | ~55 MB | 185 | 654 | 712 | 73 | 72 | 17 / 0 |
| 10k | PlainRowRx | 100k | – | 633 | 655 | 611 | 72 | 44 | 17 / 0 |
| 50k | Virtual | 796 | 28 MB | 22 | 41 | 57 | 37 | – | 17 / 0 |
| 50k | Plain | 500k | – | 1,021 | 3,878 | 3,773 | 453 | 432 | 23 / 0 |
| 50k | PlainRowRx | 500k | – | 17,034 | 4,222 | 3,276 | 460 | 212 | 31 / 0 |
| 100k | Virtual | 796 | 37 MB | 29 | 77 | 114 | 72 | – | 17 / 0 |
| 100k | Plain | 1M | 390 MB | 2,162 | 8,222 | 8,775 | 924 | 914 | 58 / 13 |

元データ: [perf-chromium.json](perf-chromium.json)（ヒープ以外。`PERF=1 npx playwright test e2e/perf.spec.ts` で再生成できる）。

#### 1行更新の再描画範囲
- Virtual: 表示中の行なら、その行だけを置き換える（DOM +1/−1, 属性3）。表示外の行なら DOM 変更は0。100行更新でも +1〜2/−1〜2 で済む
- Plain: 変更された行だけを置き換える（+1/−1）。100行更新なら +100/−100。**ほかの行のノードは同じものが残る**（`PlainTableTest` で、隣の行が同一ノードであることを確認）
- 不要な DOM の再構築は起きていない

### 問題点
- 1行更新でも時間は O(n) かかる（Virtual 100k 行で 72ms、Plain 100k 行で 924ms）。`RxVar[Vector[Employee]]` を丸ごと差し替えるため、`each`・`DataTable` が全キーを照合するから。DOM の変更は1行で済んでいる
- Plain のソートは全行を移動する（DOM +3n）。50k 行で約4秒
- PlainRowRx の問題は「発見1」に書いた

### 回避策・追加実装
- 1万行を超える一覧では uni-ui の `DataTable`（仮想化）を使う。全行 DOM 方式は 1万行が上限
- 行ごとの Rx 購読をやめ、状態を行の値に含める
- 100k 行で更新頻度が高い場合は、差分だけを渡す仕組みが Uni に必要になる（現状の API は Seq を丸ごと渡す）

### 採用判断: 採用可能（仮想化前提）

---

## 検証項目2: Monaco Editor 連携

### 実施内容
- `@JSImport("monaco-editor/editor/editor.api", Namespace)` で使う範囲だけの facade を書いた（`Monaco.scala`、約90行）
- Worker は `web/monaco-env.js` で `?worker` インポートし、Vite がバンドルする
- 独自言語 `uniq` を登録。Monarch のハイライトと補完候補は `Field`/`VType` から生成する
- `MonacoEditor` コンポーネント: uni-dom は空の `<div>` を1つ描くだけで、その中身は Monaco が持つ。双方向の同期と、型検査結果のマーカー表示を実装した
- 再マウント（20回）、ページ遷移で破棄して戻る（5回）

### 結果: 成功
- 初期テキストを Scala から渡せる。入力すると Scala の `RxVar` に反映される。Scala 側から `text := ...` で書き換えるとエディタにも反映される
- 型エラーは `.squiggly-error` として表示される（「`age > Engineering`」に対して「expected Int, but 'Engineering' is a Dept」）
- 20回再マウントしても、ページを5往復しても、`editor.getEditors()` と `getModels()` はどちらも1のまま。`dispose()` はモデルも解放する（`create` で値を渡して作ったモデルはエディタが所有するため）
- uni-dom と Monaco の DOM の取り合いは起きなかった。uni-dom 側のノードに Rx を埋め込まないことが条件

### 定量データ
- 本番バンドル: JS 3.6 MB（gzip 937 KB）、うち Scala.js 出力は 2.36 MB（gzip 371 KB）。editor.worker 341 KB、CSS 142 KB

### 問題点
- `onMount` が `beforeUnmount` より後に来ることがある（発見2）。ガードを入れなければ、エディタが作られたまま残る
- Monaco の言語・補完の登録はグローバルなので、マウントのたびに登録すると重複する。1回だけ登録する（`lazy val`）必要がある
- uni-dom は `onMount` を後から呼ぶ。そのためマウント直後の状態を同期的に読むことはできず、1フレーム待つ必要がある

### 採用判断: 条件付きで採用可能（onMount ガードを部品の決まりにする）

---

## 検証項目3: Rx 購読解除・メモリリーク・ライフサイクル

### 実施内容
- `LabWidget` は次のリソースを持つ。共有 RxVar・自身の RxVar・`Rx.intervalMillis` の購読（uni-dom が管理）、`window` の resize リスナー、`setInterval`、非同期コールバック（`Scope` が管理）
- マウント方式: Rx で切り替える方式（`slot.map`）と、`DomRenderer.renderTo` + `cancel` の2種類
- 保持時間: 同じタスク／次のタスク／5ms／20ms
- サイクル数: 100 / 500 / 2000、各サイクルで共有値を5回更新

### 結果: 一部成功
- 通常の使い方（次のタスク以降にアンマウント）では、すべて0に戻る。zombie も0
- 同じタスク内でアンマウントするとリークする（発見2）。ガードを入れれば0に戻る
- `renderTo` の `cancel` はノードを残す（発見3）

### 定量データ
- 2000サイクル: 約1秒（Chromium）。リーク0
- 100サイクル・5ms保持: 約590ms。リーク0
- ヒープ: サイクルを繰り返しても増えない

### 採用判断: 条件付きで採用可能

---

## 検証項目4: Playwright / CI

### 実施内容
- **E2E**（`@playwright/test`）: `dist/` を `vite preview` で配信し、datagrid / monaco / lifecycle / smoke の27件を実行。perf は `PERF=1` のときだけ動く
- **コンポーネント単体テスト**（`sbt-uni-playwright`）: `DomTestSupport` で `mount` / `fireEvent` / `settle` を使い、ヘッドレス Chromium で5件
- **ドメイン単体テスト**: Node.js で17件。コンパイルできないことの確認（`typeCheckErrors`）も含む
- 失敗時にはトレース・動画・スクリーンショットを保存する。`results.json` と HTML レポートも出力する
- CI（`.github/workflows/ci.yml`）: 単体テスト → ビルド → Chromium での E2E。Firefox/WebKit は別ジョブで、失敗してもビルドは止めない

### 結果
- Chromium: 27件 × 5回 = 135件、失敗0、flaky 0、所要2.1分
- Firefox: 27件すべて成功（38秒）
- WebKit: この環境では起動できなかった（`libevent-2.1-7t64` などの OS ライブラリが足りず、入れるには sudo が必要）。CI では `--with-deps` で入り、全件成功した。ただし Playwright の WebKit は Linux でも Mac の UA を名乗るため、Monaco は修飾キーを ⌘ とみなす。`ControlOrMeta+A` は Linux では Ctrl を送るので全選択にならず、テストでは UA から修飾キーを選んでいる
- `sbt app/test`: 約22秒（Java 版 Playwright がブラウザを自動で取得する。Node.js 版とはブラウザのキャッシュが別）

### 問題点
- Playwright が Java 版（sbt-uni-playwright）と Node 版（E2E）の2系統になり、ブラウザを2回取得することになる
- `--repeat-each=5` では flaky は出なかったが、CI での長期的な flaky 率は未計測
- Monaco 内のテキストは `.view-lines` の `innerText` で読む。この方法は Monaco の内部 DOM 構造に依存している（ノーブレークスペースの置換も必要）

### 採用判断: 採用可能

---

## 検証項目5: Vite / Tailwind CSS 統合

### 実施内容と結果
- `@scala-js/vite-plugin-scalajs` 1.1.0 が sbt 2 でもそのまま動いた。`vite` 起動時は `fastLinkJS`、`vite build` 時は `fullLinkJS` を実行する
- Tailwind v4: `@source '../modules/app/src/main/scala'` で Scala ソース中の文字列からクラスを抽出できた。E2E で計算後のスタイルを確認済み
- `uni-ui.css` は sbt-uni の `uniUiCssFile` が jar からコピーする。`@layer theme, base, uni, components, utilities;` で、Tailwind のユーティリティが uni-ui のスタイルより優先される
- アセット: `public/` の SVG を `base: './'` で解決。Monaco の CSS と Worker は Vite が処理する
- 開発時: Scala を変更 → `sbt app/fastLinkJS`（増分、1.7秒）→ Vite がページ全体を再読込（0.4秒）。同時に、Scala ソースを走査している Tailwind の CSS が HMR で更新される
- 本番ビルド: `npm run build` の1コマンドで、sbt のフルリンクから Vite のバンドルまで実行される（初回以降は約2秒）

### 問題点
- Scala の変更は HMR ではなくページ全体の再読込になり、アプリの状態は消える
- `vite` は起動時に1回だけ sbt を呼ぶので、Scala の変更を反映するには別ターミナルで `sbt ~app/fastLinkJS` が必要
- フォントは検証していない
- npm 12 は依存パッケージのインストールスクリプトを既定で実行しない（esbuild の postinstall が止められた）。Vite 8 は rolldown を使うので影響はなかった

### 採用判断: 採用可能

---

## 型システムを使った設計で分かったこと

- GADT（`VType[A]`, `Field[A, W]`, `Expr[A]`）を使うと、スキーマ → ソート → 表示 → クエリの型検査 → Monaco の補完までを、キャストなしで1つの定義から導出できた。キャストが必要だったのは JS の境界（facade）だけだった
- `VType.same` の中で `case TInt => b match { case TInt => summon[A =:= B] }` のように入れ子にすると、Scala 3 は2つの型パラメータを別々に絞り込み、`=:=` を導出できる
- **`f"..."` 補間子は GADT による型の絞り込みを見ない**（`case TDouble => f"${v}%.2f"` がコンパイルエラーになる）。`(v: Double)` と型を明示すれば通る
- `Rx.computed` の入力は `RxState` に限られる。`Rx.computed(...)` の結果は `RxComputed`（`RxState`）で、`Rx` ではない。そのため `each` や `DataTable` に渡すには `.toRx` が要る。状態とストリームを型で分ける設計なのは分かるが、最初はつまずいた
- `Field.set(Field.Id, ...)` や `Money + Int` がコンパイルエラーになることを、`typeCheckErrors` でテストとして残せた

## 採用判断

**条件付きで採用可能。** 条件は次のとおり。

1. 大きな一覧には uni-ui の `DataTable`/`VirtualList` を使い、行が共有 `RxVar` を購読する書き方をしない（発見1）
2. `onMount` で何かを確保する部品は、必ずアンマウント済みかどうかをガードする（発見2）。Uni に順序の保証を求めて issue を出す
3. `renderTo` で手動マウントした場合、ノードの除去は呼び出し側で行う（発見3）
4. CI では sbt を `--server` で動かす（sbt 2 の thin client はランナー上でサーバー起動がタイムアウトし、`sbt print` の出力に制御文字が混ざる）

強み: Scala の型で UI・状態・ドメインを一体に書ける。uni-dom は Virtual DOM なしで、変更をきちんと局所化できている。テスト・ビルドのツールが揃っている（sbt-uni-playwright、DomTestSupport）。

制約: リリースの間隔が短く（2026.x）、API が動いている。リポジトリのタグ（v2026.4.6 まで）と公開されている版（2026.12.1）が一致していない。React 向けのコンポーネント資産は使えない。Scala.js の出力サイズが gzip で 371 KB ある（Monaco は別）。

代替案: 型付きの UI を重視するなら Laminar（Scala.js で実績があり、所有権のある購読管理を持つ）。エコシステムを重視するなら、Scala.js をロジック層に限り、UI を React にする構成。
