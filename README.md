# Uni × Scala.js PoC

[Uni](https://wvlet.org/uni/) をScala.jsフロントエンド基盤として採用できるかを判断するための技術検証リポジトリです。

デモ: https://ysktl.github.io/uni-scalajs-poc/ （`main` へのpushでCIがビルド・テスト後に GitHub Pages へデプロイ）

計画は [uni-scalajs-poc-plan.md](uni-scalajs-poc-plan.md)、結果と発見事項は [docs/results.md](docs/results.md)、設計判断は [docs/decisions.md](docs/decisions.md) にあります。

アプリは「社員データ」を題材にした3画面構成です。

| 画面 | 検証項目 | 内容 |
|---|---|---|
| DataGrid (`#/grid`) | 1. 大量データ | 10k/50k/100k行。uni-uiの仮想化`DataTable`と、全行をDOMに置く`<table>`+`each`を切り替えて比較。ソート・検索・型付きクエリ・行選択・1行/100行更新。操作ごとに所要時間とDOM変更量を計測 |
| Query Studio (`#/studio`) | 2. Monaco連携 | Monaco Editorで型付きフィルタ言語を編集。Scala側の型検査器の診断をエディタのマーカーに表示。Scala⇄エディタの双方向同期、再マウント、破棄 |
| Rx Lifecycle (`#/lifecycle`) | 3. ライフサイクル | Rx購読・windowリスナー・タイマー・非同期処理を持つコンポーネントを数千回mount/unmountし、残存数を数える |

4 (Playwright + CI) と 5 (Vite + Tailwind) は、ビルド・テスト基盤そのものとして検証しています。

## 型システムの使いどころ

- **GADTで表したスキーマ** (`modules/domain/.../Schema.scala`): `VType[A]` は値型の閉じた集合、`Field[A, W <: Access]` は列。`Field.Salary: Field[Money, ReadWrite]` は自分のgetterと値型を持つので、ソートキー・順序・表示・リテラル解釈がすべて型から導出され、キャストがありません。
- **ファントム型によるアクセス制御**: `Field.set` は `Field[A, ReadWrite]` しか受け取らず、値も `A` 型に限られます。`Field.set(Field.Id, ...)` や `Field.set(Field.Salary, 100)` はコンパイルエラーです（`typeCheckErrors` でテスト済み）。
- **opaque type**: `Money`（セント単位の`Long`）と `EmployeeId`。`salary + 5` はコンパイルできず、`salary.scaleBp(500)` のように意味のある演算だけを公開しています。
- **型付きクエリ言語** (`query/`): `パーサ → UExpr（型なし、位置情報付き）→ 双方向型検査 → Expr[A]（GADT）→ クロージャへコンパイル`。型の等価性は `VType.same: Option[A =:= B]` で証明し、`=:=.substituteCo` で式を持ち上げます。数値リテラルは比較相手の型（`Money`/`Int`/`Double`）として、識別子は相手が列挙型なら定数として解釈します。独立した部分式のエラーはすべて報告し、位置（`Span`）はMonacoのマーカーになります。
- **補完とハイライトもスキーマから生成**: Monacoの補完候補とMonarchトークナイザは `Field.all` と `VType.constants` から作るため、型検査器とずれません。

## 必要なもの

| ツール | 確認したバージョン |
|---|---|
| JDK | 25 (Temurin 25.0.5.1) |
| sbt | 2.1.2（`project/build.properties` で固定。ランチャーは任意の版でよい） |
| Node.js / npm | 26.14.0 / 12.2.3（CIは Node 24） |

Scala 3.9.0、Scala.js 1.23.0、Uni 2026.12.1、Vite 8.4.2、Tailwind CSS 4.3.5、Monaco 0.58.0、Playwright 1.66.0。

## コマンド

```bash
npm install
npx playwright install chromium        # E2E用ブラウザ

# 開発サーバー（起動時に sbt app/fastLinkJS を1回実行）
npm run dev                            # http://localhost:5173
# Scalaの変更を反映するには別ターミナルで
sbt ~app/fastLinkJS                    # 出力が変わるとViteがページを再読込する

# 単体テスト: domain は Node.js、app は sbt-uni-playwright でヘッドレスChromium
sbt domain/test app/test

# 本番ビルド（vite build が sbt app/fullLinkJS を実行）→ dist/
npm run build
npm run preview                        # http://localhost:4173

# E2E（dist/ を配信して実行。先に npm run build）
npm run e2e
PW_ALL_BROWSERS=1 npm run e2e          # Firefox と WebKit も（要 npx playwright install firefox webkit）
PERF=1 npx playwright test e2e/perf.spec.ts   # 性能値の収集 → docs/perf-chromium.json
```

## 構成

```text
build.sbt                     domain（純粋なロジック、Node.jsでテスト）と app（UI、ブラウザでテスト）
project/plugins.sbt           sbt-scalajs, sbt-uni（uni-ui.cssのコピー）, sbt-uni-playwright
modules/domain/               Values（opaque type）, Schema（VType/Field GADT）, query/（Parser, Typer, Expr）, DataGen
modules/app/                  Main（ページ切替）, grid/, monaco/（Facade, エディタ部品, 言語登録）, lifecycle/（Scope, LeakProbe, Lab）, Metrics
web/                          index.html, main.js（npmとScala.jsの接点）, probes.js（計測フック）, monaco-env.js（Worker）, style.css（Tailwind）
vite.config.js                vite-plugin-scalajs + @tailwindcss/vite
e2e/                          Playwright: datagrid, monaco, lifecycle, smoke, perf（PERF=1のときだけ）
.github/workflows/ci.yml      単体テスト → ビルド → E2E。Firefox/WebKitは別ジョブ（失敗してもビルドは通す）→ main なら GitHub Pages へデプロイ
docs/                         results.md（結果と発見）, decisions.md（設計判断）
```
