# LRGSkyBlock-Core

LRGSkyBlock サーバー向けのコアプラグインです。プレイヤーのステータス(体力・マナ・戦闘・採掘/農業/採取のFortune等)、
戦闘ダメージ計算、Fortune採掘・農業・採取、コイン経済、体力/マナのアクションバー表示をまとめて提供します。

- 対象: Paper 1.20.6
- 言語/JDK: Java 21
- ビルド: Maven
- データストア: MySQL + HikariCP

v0.5.0 は機能別モジュールアーキテクチャへの全面リビルド版です(旧バージョンからのDBスキーマ互換は維持)。

## アーキテクチャ概要

`me.lrg.skyblock.core.LRGSkyBlockCore` は `onEnable`/`onDisable` を `bootstrap/PluginBootstrap`
(composition root)に委譲する薄いエントリポイントです。共通基盤は `infra/`(DB接続・設定読み込み・メッセージカタログ・
スケジューラ)にまとめ、ゲームプレイ機能は下記のように**機能別パッケージ**に分割し、各機能内はさらに
`domain`(純粋ロジック)/ `application`(サービス層)/ `adapter`(Bukkitイベント・コマンド・DB/YAML入出力)に分離しています。
機能間の依存は一方向(例: `combat`/`fortune`/`resource` → `stats`、`economy` → `player`)で、`stats` と `player` は他機能に依存しません。

```
me.lrg.skyblock.core/
├── bootstrap/    構築順序・リスナー/コマンド登録・タスク起動・シャットダウン
├── infra/        DB接続(HikariCP)・config.yml読み込み・messages.ymlカタログ・スケジューラ
├── player/       プレイヤー基本データ(uuid・name・coins)とセッション管理
├── stats/        永続ステータス(基本/戦闘/運/採掘・農業・採取Fortune等)の計算・キャッシュ・コマンド
├── resource/     体力・マナのプール管理と回復ロジック
├── combat/       攻撃補正・防御軽減・クリティカル判定
├── fortune/      採掘/農業/採取のFortuneルールと実効値計算(fortune-targets.yml駆動)
├── economy/      コイン経済(加減算・コマンド)
└── actionbar/    体力/マナのアクションバー表示
```

## ビルド方法

要件: JDK 21、Maven

```
mvn clean verify
```

生成される `target/LRGSkyBlock-Core-0.5.0-shaded.jar` をサーバーの `plugins/` ディレクトリへ配置してください。

## 設定ファイル

### config.yml

- `database`: MySQL接続設定(`host` / `port` / `name` / `username` / `password`)。
  **`password` は必須**で、空のままではプラグインが起動しません。
- `player.default-coins`: 新規プレイヤーの初期コイン数。
- `action-bar.update-interval-ticks`: 体力/マナのアクションバー更新間隔(tick)。

### messages.yml

プレイヤー・コンソール向けの全メッセージ文言を外部化したカタログです。`§` によるMinecraftカラーコードと、
`{placeholder}` 形式のプレースホルダ(例: `{player}`, `{value}`)を使った差し込みに対応しています。
キーはトップレベルで機能別(`combat` / `stats` / `common` / `actionbar` / `coins` / `player` / `admin`)にまとめられています。

### fortune-targets.yml

採掘・農業・採取のFortune対象ブロックを定義する唯一の真実源(Single Source of Truth)です。ブロックのMaterial名をキーに、
カテゴリやドロップ対象などをルールとして記述します。書式例:

```yaml
maximum-fortune: 0   # Fortune値の上限。0以下は無制限

targets:
  COAL_ORE:
    category: ORE
    drops: [COAL, RAW_IRON, RAW_COPPER, RAW_GOLD, REDSTONE, EMERALD, LAPIS_LAZULI, DIAMOND, GOLD_NUGGET, QUARTZ]
    apply-enchant-fortune: true
```

主なキー: `category`(ORE/BLOCK/GEMSTONE/DWARVEN_METAL/FARMING/FORAGING)、`stat`(FARMINGのみ・作物別StatsType)、
`base-drop-amount`(既定1)、`drops`(省略時はブロック自身のみ)、`vertical`(縦積みブロックの合算計算・既定false)、
`apply-enchant-fortune`(バニラ幸運エンチャントの換算加算・既定false)、`fortune-enabled`(既定true)。

## コマンドと権限

| コマンド | 使用法 | エイリアス | 権限ノード | デフォルト | 説明 |
|---|---|---|---|---|---|
| `/coins` | `/coins` | `coin` | `lrgskyblock.command.coins` | `true` | Coins確認コマンドの使用権限 |
| | | | `lrgskyblock.command.coins.admin` | `op` | Coins管理コマンド(他プレイヤー対象の加算/減算/設定)の使用権限 |
| `/stats` | `/stats` | `stat` | `lrgskyblock.command.stats` | `true` | ステータス確認コマンドの使用権限 |
| | | | `lrgskyblock.command.stats.admin` | `op` | ステータス管理(`/stats` の set)コマンドの使用権限。`/lrg cache` サブコマンドにも共用 |
| `/actionbar` | `/actionbar <on\|off\|toggle\|status>` | `ab` | `lrgskyblock.command.actionbar` | `true` | ActionBar表示設定コマンドの使用権限(plugin.yml側でも強制) |
| `/lrg` | `/lrg stats <view\|set\|add\|reset\|recalculate>` | なし | `lrgskyblock.command.lrg.stats` | `op` | `/lrg stats` サブコマンド(Statsデバッグ)の使用権限 |
| | `/lrg cache [status\|save]` | なし | `lrgskyblock.command.stats.admin` | `op` | `/lrg cache` サブコマンドの使用権限(上記と共用) |

> **注記**: 旧バージョンの `/statscache` コマンドは v0.5.0 で `/lrg cache` に統合されました(廃止)。
