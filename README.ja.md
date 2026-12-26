# sazare

[English](README.md) | [简体中文](README.zh-CN.md) | [日本語](README.ja.md)

> 言葉の海へ、今日もひとつ小石を

個人利用向けの日本語学習アプリケーションです。中国語・英語から日本語への短文／文章翻訳と、日本語文の添削に対応しています。AIによる問題生成、構造化された採点、ユーザーによる確認、間隔反復学習、学習分析を一連の学習サイクルとしてつなぎます。

## 画面イメージ

### 翻訳練習

![翻訳練習画面](assets/readme/en/practice.png)

### 採点結果

![採点結果画面](assets/readme/en/scoring.png)

### 復習カード

![復習カード画面](assets/readme/en/review-cards.png)

### チャット履歴のインポート

![チャット履歴のインポート画面](assets/readme/en/chat-import.png)

### 問題管理

![問題管理画面](assets/readme/en/question-management.png)

### 学習分析

![学習分析画面](assets/readme/en/learning-statistics.png)

## 学習サイクル

```mermaid
flowchart LR
    A["問題を生成または選択"] --> B["解答を送信"]
    B --> C["AIによる採点または添削"]
    C --> D["バックエンドで構造化結果を検証"]
    D --> E["学習内容をユーザーが確認"]
    E --> F["復習カードを作成"]
    F --> G["間隔反復"]
    G --> H["学習分析"]
    H --> A
```

AIの出力は常に未検証の候補データとして扱います。ユーザーが明示的に確認したエラー分析だけが復習サイクルに追加されます。

## 主な機能

### 翻訳と添削

- 中国語・英語から日本語への短文翻訳を、ランダム出題またはAI生成問題で練習できます。
- ジャンル、文章の長さ、JLPTレベルを指定して、中国語・英語から日本語への文章翻訳を練習できます。
- 日本語文を添削し、全文の修正版、項目別スコア、エラー候補、修正提案を提示します。
- Markdown 形式のチャット履歴をインポートし、AI が分析したエラーや表現の改善案を確認して復習カードに保存できます。
- 採点結果では、総合スコア、項目別評価、エラー分析、推奨表現、参考解答を確認できます。
- 同じ内容を伝える別の自然な言い方や、カジュアル・丁寧・フォーマルな言い方を確認し、復習カードに保存できます。
- 音声入力で録音を日本語のテキストに変換し、編集してから送信できます。

### AIと問題管理

- AIプロバイダーを設定で Google または OpenAI に切り替えられます。
- AIによる問題生成と採点には固定されたJSONスキーマを使用し、バックエンドで厳密な検証と例外処理を行います。
- PostgreSQLの `pgvector` を使用してベクトル間の意味的類似度検索を行い、AI生成問題の重複を抑えます。
- 短文・文章問題の作成、編集、有効化、無効化、論理削除、ページネーション、絞り込みに対応します。

### 復習と学習分析

- AIが検出したエラー候補を確認して保存できるほか、身につけたい表現を表現カードとして保存できます。問題文は文全体でも一部だけでもかまいません。
- 復習カードは、復習履歴、派生問題の生成、論理削除、動的な復習目標を組み合わせたFSRS-6スケジューリングに対応します。
- 短文、文章、日本語添削の結果を解答履歴で一元的に確認できます。
- 連続学習日数、累計学習日数、練習傾向、採点項目、カード状態、復習実績を確認できます。

## 技術スタック

| 領域 | 技術 |
| --- | --- |
| バックエンド | Java 25、Spring Boot 4.0.7、Spring MVC、MyBatis 4.0.1、Maven Wrapper |
| フロントエンド | React 19、TypeScript 5、Vite 7、Recharts 3、Oxlint |
| データ | PostgreSQL 16、pgvector 0.8.6 |
| ローカル開発 | Docker Compose、Windows PowerShell |
| AI | Google Gemini API、OpenAI API |

## プロジェクト構成

```text
sazare/
├─ assets/readme/              README用スクリーンショット
├─ backend/                    Spring Bootバックエンド
│  └─ src/main/resources/
│     ├─ db/migration/         Flywayマイグレーション（スキーマと初期データ）
│     └─ mapper/               MyBatis XMLファイル
├─ frontend/                   Reactフロントエンド
├─ docs/                       デプロイ手順
├─ Dockerfile                  フロントエンドとバックエンドをまとめたイメージ
├─ docker-compose.yml          ローカル用 PostgreSQL
└─ start.cmd / start.ps1       Windows 用の一括起動
```

## クイックスタート

### 必要環境

- Git
- JDK 25
- Node.js `^20.19.0` または `>=22.12.0`
- Docker Compose が利用できる Docker Desktop
- 一括起動には PowerShell 7.4 以降（`pwsh`）が必要です

### 1. リポジトリをクローン

```powershell
git clone https://github.com/simokuzure/sazare.git
cd sazare
```

### 一括起動（Windows）

1. 初回は `.env.example` を `.env` にコピーし、AI キーを設定します。実際のキーがない場合は `AI_PROVIDER=mock` を使用します。
2. `start.cmd` をダブルクリックするか、`pwsh -File .\start.ps1` を実行して全サービスを起動し、`http://localhost:5173` を開きます。
3. `Ctrl+C` でフロントエンドとバックエンドを停止します。PostgreSQL は動作を続けます。

ログは `.codex-tmp/start/` に保存されます。以下は手動起動の手順です。

### 2. PostgreSQL を起動

```powershell
docker compose up -d
```

データベースのアドレスは `localhost:5432` です。停止するには、次のコマンドを実行します。

```powershell
docker compose down
```

### 3. データベースマイグレーション

手動での初期化は不要です。バックエンドは起動時に [Flyway](https://documentation.red-gate.com/flyway) で `backend/src/main/resources/db/migration/` のマイグレーションを実行します。空のデータベースには完全なスキーマ（`V1`）とデフォルトユーザー、タグ、エラー種別（`V2`）が作成されます。Flyway 導入前に作成したデータベースは `V2` をベースラインとして扱い、既存データはそのまま保持されます。

スキーマを変更する場合は新しい `V{n}__説明.sql` を追加し、適用済みのマイグレーションは編集しないでください。

### 4. AIプロバイダーを選択

Google AI を使用する場合：

```powershell
$env:AI_PROVIDER = "google"
$env:GOOGLE_AI_API_KEY = "your API key"
```

テキスト機能に OpenAI 公式 API を使用する場合：

```powershell
$env:AI_PROVIDER = "openai"
$env:OPENAI_API_KEY = "your OpenAI API key"
```

OpenAI はテキスト機能を担当し、音声文字起こしと埋め込みは引き続き Google を使用します。問題生成には埋め込みによる重複判定があるため、`GOOGLE_AI_API_KEY` も必要です。

音声入力は `.env` の `SPEECH_TRANSCRIPTION_MODE` で切り替えます。`live` はリアルタイム文字起こし（デフォルト）、`file` は録音終了後のアップロード方式です。各機能で使うモデルは `.env` で変更できます。[`.env.example`](.env.example) を参照してください。

`AI_PROVIDER` のデフォルトは `google` で、`mock` は模擬実装を使用します。設定変更後はバックエンドを再起動してください。API キーはバックエンドの環境にのみ設定し、リポジトリには含めないでください。

### 5. バックエンドを起動

上記の環境変数を設定した同じ PowerShell ウィンドウで次のコマンドを実行します。

```powershell
cd backend
.\mvnw.cmd spring-boot:run
```

- API ベース URL：`http://localhost:8080/api`
- ヘルスチェック：`http://localhost:8080/api/health`

### 6. フロントエンドを起動

新しい PowerShell ウィンドウで次のコマンドを実行します。

```powershell
cd frontend
npm.cmd install
npm.cmd run dev
```

フロントエンドは `http://localhost:5173` で利用できます。Vite は `/api` へのリクエストを `http://localhost:8080` にプロキシします。

## デプロイ

Google Cloud Run と、Neon でホストする PostgreSQL の構成でデプロイできます。手順は[デプロイガイド](docs/deploy-cloud-run.md)（中国語）を参照してください。
