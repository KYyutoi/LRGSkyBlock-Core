# LRGSkyBlock-Core

Paper 1.20.6 向け SkyBlock サーバー用プラグイン(v0.5.0)。プレイヤーのステータス管理、戦闘ダメージ計算、Fortune採集システム、コイン経済、体力・マナ管理、アクションバーHUDを提供する。

## 1. 概要

- **ステータスシステム** - Health / Mana / Strength / Defense / Speed / Critical Chance / Magic Find の基本ステータスに加え、Combat / Mining / Farming / Foraging / Fishing / Wisdom / Luck のカテゴリ別Statsを管理する(`/stats`)。ベース値・レイヤー加算・レイヤー乗算を合成して最終値を算出する。
- **戦闘ダメージ計算** - 攻撃力・防御力・クリティカル判定に基づくダメージ計算を純粋関数(`DamageCalculator`)として実装し、`EntityDamageByEntityEvent` に適用する。
- **Fortune採集システム** - `fortune-targets.yml` を唯一の設定源として、鉱石・ブロック・宝石・ドワーブンメタル(採掘系)、作物(農業系)、原木(伐採系)のFortune倍率をブロック破壊時に適用する。バニラの幸運エンチャントの換算加算にも対応する。
- **コイン経済** - プレイヤーごとのCoins残高を管理し、加算・減算時の負数拒否とオーバーフロー検査を行う(`/coins`)。
- **マナ/体力管理** - 最大値変更時に現在値の比率を保ったままリスケールする共通ロジックと、マナの自動回復(20 tickごと)を提供する。
- **アクションバーHUD** - オンプレイヤーの体力・マナを一定間隔でアクションバーに表示する。プレイヤーごとにON/OFFを切り替え可能(`/actionbar`)。

## 2. 動作環境

- Paper 1.20.6(`api-version: "1.20"`)
- Java 21
- MySQL(HikariCPによるコネクションプーリング)

## 3. ビルド方法

```
mvn clean verify
```

`maven-shade-plugin` により、`target/` に2つのjarが生成される。

- `target/LRGSkyBlock-Core-0.5.0.jar` - シェード前の素のjar。MySQLコネクタ・HikariCPは同梱されない。
- `target/LRGSkyBlock-Core-0.5.0-shaded.jar` - MySQLコネクタ・HikariCPを同梱したjar。

`plugin.yml` は旧来形式(paper-plugin.yml のライブラリローダー機構は未使用)のため、依存ライブラリはjarに同梱する必要がある。**サーバーの `plugins/` に配置するのは `LRGSkyBlock-Core-0.5.0-shaded.jar` の方。**

## 4. 導入とセットアップ

1. `target/LRGSkyBlock-Core-0.5.0-shaded.jar` をサーバーの `plugins/` に配置し、サーバーを起動する。
2. 初回起動時に `plugins/LRGSkyBlock-Core/` 配下へ `config.yml` / `messages.yml` / `fortune-targets.yml` が生成される。
3. `config.yml` の `database` セクションを実際のMySQL接続情報に書き換える。

```yaml
database:
  host: localhost
  port: 3306
  name: lrgskyblock
  username: root
  password: ""   # 必須。空のままではプラグインは起動しません
```

`database.password` が空(または未設定)の場合、起動時の設定検証で `SettingsValidationException` が発生し、プラグインは全問題をログへ出力したうえで無効化される(サーバー自体は起動する)。`host` / `name` / `username` の空文字、`port` の範囲外(1〜65535)も同様に検証エラーとなる。設定を修正してサーバーを再起動すること。

## 5. 設定ファイル

### config.yml

| キー | 説明 |
| --- | --- |
| `database.host` | MySQL接続先ホスト名(既定 `localhost`) |
| `database.port` | MySQL接続ポート(既定 `3306`、1〜65535の範囲外はエラー) |
| `database.name` | データベース名(既定 `lrgskyblock`) |
| `database.username` | 接続ユーザー名(既定 `root`) |
| `database.password` | 接続パスワード(既定値なし。**空だとプラグインが無効化される**) |
| `player.default-coins` | プレイヤー新規作成時の初期Coins(既定 `0`、負数はエラー) |
| `action-bar.update-interval-ticks` | アクションバー更新間隔(tick、既定 `20`。5未満は5にクランプされる) |

### messages.yml

プレイヤー向け文言のカタログ。`{name}` 形式のプレースホルダはメッセージ表示時に置換される。トップレベルは機能別に分かれている。

| トップレベルキー | 内容 |
| --- | --- |
| `combat` | 戦闘時の通知(クリティカル発生など) |
| `stats` | `/stats` の表示・エラー文言、基本ステータスの日本語表示名(`stats.base-name`) |
| `common` | 複数コマンドで共通のエラー文言(権限なし、対象プレイヤー未オンライン等) |
| `actionbar` | `/actionbar` の文言、アクションバー表示フォーマット(`actionbar.format`) |
| `coins` | `/coins` の文言 |
| `player` | プレイヤーデータ読み込み失敗時のキック文言 |
| `admin` | `/lrg stats` `/lrg cache` の文言 |

### fortune-targets.yml

Fortune対象ブロックの唯一の設定源。`maximum-fortune` でFortune値の上限を指定する(0以下は無制限)。`targets` 配下に対象ブロックのMaterial名をキーとして、以下のフィールドを持つエントリを列挙する。

| フィールド | 説明 |
| --- | --- |
| `category` | `ORE` / `BLOCK` / `GEMSTONE` / `DWARVEN_METAL` / `FARMING` / `FORAGING` のいずれか |
| `stat` | 作物別FortuneのStatsType(`FARMING`カテゴリのみ。省略可) |
| `base-drop-amount` | 基礎ドロップ個数(1未満は1に切り上げ、既定1) |
| `drops` | Fortuneを適用してよいドロップMaterialの一覧(省略時はブロック自身のみ) |
| `vertical` | サトウキビ等、縦積みブロックをまとめて計算するか(既定 `false`) |
| `apply-enchant-fortune` | バニラ幸運エンチャントをMining Fortuneへ換算加算するか(既定 `false`) |
| `fortune-enabled` | このルールでFortuneを有効にするか(既定 `true`) |

## 6. コマンドと権限

### コマンド

| コマンド | エイリアス | 使い方 | 説明 |
| --- | --- | --- | --- |
| `/coins` | `/coin` | `/coins` | Coinsを確認・操作する |
| `/stats` | `/stat` | `/stats` | ステータスを確認・操作する |
| `/actionbar` | `/ab` | `/actionbar <on\|off\|toggle\|status>` | Health・ManaのActionBar表示を切り替える |
| `/lrg` | - | `/lrg stats <view\|set\|add\|reset\|recalculate>` | LRG SkyBlock管理コマンド |

### 権限

| 権限ノード | 説明 | 既定 |
| --- | --- | --- |
| `lrgskyblock.command.coins` | Coins確認コマンドの使用権限 | 全員 |
| `lrgskyblock.command.coins.admin` | Coins管理コマンドの使用権限 | op |
| `lrgskyblock.command.stats` | ステータス確認コマンドの使用権限 | 全員 |
| `lrgskyblock.command.actionbar` | ActionBar表示設定コマンドの使用権限 | 全員 |
| `lrgskyblock.command.stats.admin` | ステータス管理・キャッシュ確認コマンドの使用権限 | op |
| `lrgskyblock.command.lrg.stats` | Statsデバッグコマンドの使用権限 | op |

## 7. アーキテクチャ

機能別パッケージ構成を採用する。各機能パッケージは `domain`(純粋ロジック)/ `application`(サービス層)/ `adapter`(Bukkit・JDBCとの接点)に分割される。

```
me.lrg.skyblock.core
├── LRGSkyBlockCore        … JavaPlugin本体。起動/停止をbootstrapへ委譲するだけの薄い層
├── bootstrap/              … PluginBootstrap(全コンポーネントの組み立て)、StatsRefresher
├── common/                 … RandomSource等、機能に依存しない共通部品
├── infra/
│   ├── command/            … コマンド実装で共有するユーティリティ
│   ├── config/              … PluginSettings(config.yml読み込み・起動時検証)
│   ├── db/                  … Database(HikariCP)、SchemaMigrator
│   ├── message/              … Messages(messages.ymlカタログ)
│   └── scheduling/           … GameScheduler(Bukkitタスクのラッパー)
├── actionbar/{application,adapter}
├── combat/{domain,adapter}
├── economy/{domain,application,adapter}
├── fortune/{domain,application,adapter}
├── player/{domain,application,adapter}
├── resource/{domain,application,adapter}
└── stats/{domain,application,adapter}
```

依存ルール:

- `domain` は純粋なJavaロジックであり、原則としてBukkit APIに依存しない。例外として `fortune/domain` は対象ブロックを表す `org.bukkit.Material` のみを参照する(サーバーAPI呼び出しは行わない)。
- JDBC(`java.sql.*`)を直接扱うのは `infra/db` と各機能の `adapter`(`*Repository`)のみ。
- `application` はサービス層で、プレイヤー識別のために `org.bukkit.entity.Player` 等を一部扱うが、リスナー登録やコマンド実行などBukkit APIの呼び出し自体は `adapter` に閉じる。
- 機能間の依存は `stats` を基盤として `combat` / `economy(→player)` / `actionbar` / `fortune` / `resource` の `domain`・`application` 層が一方向に依存する形を基本とする。ただし `stats` の `adapter` 層(`StatsCommand` / `StatsAdminCommand`)はコマンド表示のために `fortune` や `resource` の型を参照しており、この2組の機能間に限り adapter 層でのみ双方向の参照が存在する。
- 全体の組み立て(DI配線)は `bootstrap.PluginBootstrap` に集約し、`LRGSkyBlockCore` はBukkitライフサイクルからの橋渡しのみを行う。
