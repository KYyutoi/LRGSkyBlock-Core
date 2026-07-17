# LRGSkyBlock-Core v0.5.0 全面リビルド実装計画

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 仕様書 `docs/superpowers/specs/2026-07-17-full-rebuild-design.md` に基づき、Paper 1.20.6 プラグインを機能別モジュールアーキテクチャで全面再構築する。

**Architecture:** 機能別パッケージ(player/stats/resource/combat/fortune/economy/actionbar)+ 各機能内 domain(純粋Java・JUnit対象)/ application(サービス)/ adapter(Bukkit・JDBC)。infra に DB/設定/メッセージ/スケジューラ横断基盤。bootstrap が唯一の配線点。旧コードは新コード完成まで並存し、最終タスクで削除。

**Tech Stack:** Java 21, Maven, Paper API 1.20.6, MySQL Connector/J, HikariCP, JUnit 5 (junit-jupiter), maven-surefire

## Global Constraints

- 移植元は常にベースラインコミット `f1aa796`。実装者は必ず `git show f1aa796:<path>` で原本を読むこと(作業ツリーの旧コードは途中タスクで消える可能性がある)
- 仕様書 §8「維持する挙動」の計算式・表示文字列は**逐語的に**移植する。ユーザー向け文字列(日本語)は1文字も変えない
- domain パッケージは `org.bukkit.Material` / `org.bukkit.enchantments.Enchantment` / `org.bukkit.inventory.ItemStack` などの値型を除き Bukkit API 禁止。`Bukkit.` 静的呼び出し・`Player`・スケジューラ・JDBC は禁止
- 全クラス・全メソッドの Javadoc/コメントは日本語(既存コードの慣習)。`Objects.requireNonNull(x, "x")` による引数検査の慣習を維持
- コミットメッセージは日本語 + 末尾に `Co-Authored-By: Claude Fable 5 <noreply@anthropic.com>`
- 各タスク終了時に `mvn -q clean test` が成功していること(テストのないタスクは `mvn -q clean test-compile`)
- 新パッケージのルートは `me.lrg.skyblock.core`(既存と同じ)。ソースは `src/main/java`、テストは `src/test/java`
- プラグインバージョンは 0.5.0(Task 1 で pom に設定)

---

### Task 1: pom.xml 刷新とリポジトリ衛生 【model: sonnet】

**Files:**
- Modify: `pom.xml`(全面書き換え)
- Delete: `src/main/java/me/lrg/Main.java`, `.idea/`(ディレクトリごと), `src/main/java/me/lrg/skyblock/core/database/table/DatabaseSetup.java`
- Modify: `.gitignore`

**Interfaces:**
- Produces: JUnit 5 + surefire が使える Maven プロジェクト。以降の全タスクは `mvn -q clean test` を検証に使う

- [ ] **Step 1: pom.xml を以下の内容に置き換える**

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

    <groupId>me.LRG</groupId>
    <artifactId>LRGSkyBlock-Core</artifactId>
    <version>0.5.0</version>

    <properties>
        <java.version>21</java.version>
        <paper.version>1.20.6-R0.1-SNAPSHOT</paper.version>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
    </properties>

    <repositories>
        <!-- Paper -->
        <repository>
            <id>papermc</id>
            <url>https://repo.papermc.io/repository/maven-public/</url>
        </repository>
    </repositories>

    <dependencies>
        <!-- Paper API -->
        <dependency>
            <groupId>io.papermc.paper</groupId>
            <artifactId>paper-api</artifactId>
            <version>${paper.version}</version>
            <scope>provided</scope>
        </dependency>
        <!-- MySQL -->
        <dependency>
            <groupId>com.mysql</groupId>
            <artifactId>mysql-connector-j</artifactId>
            <version>9.0.0</version>
        </dependency>
        <!-- HikariCP -->
        <dependency>
            <groupId>com.zaxxer</groupId>
            <artifactId>HikariCP</artifactId>
            <version>6.2.1</version>
        </dependency>
        <!-- JUnit 5 -->
        <dependency>
            <groupId>org.junit.jupiter</groupId>
            <artifactId>junit-jupiter</artifactId>
            <version>5.10.2</version>
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-compiler-plugin</artifactId>
                <version>3.13.0</version>
                <configuration>
                    <source>21</source>
                    <target>21</target>
                </configuration>
            </plugin>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-surefire-plugin</artifactId>
                <version>3.2.5</version>
            </plugin>
            <plugin>
                <groupId>org.apache.maven.plugins</groupId>
                <artifactId>maven-shade-plugin</artifactId>
                <version>3.6.0</version>
                <executions>
                    <execution>
                        <phase>package</phase>
                        <goals><goal>shade</goal></goals>
                        <configuration>
                            <shadedArtifactAttached>true</shadedArtifactAttached>
                            <shadedClassifierName>shaded</shadedClassifierName>
                        </configuration>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>
</project>
```

PlaceholderAPI の依存とリポジトリは意図的に削除(仕様 §8-11。コード参照ゼロを確認済み)。

- [ ] **Step 2: 死にファイルを削除**

```bash
git rm src/main/java/me/lrg/Main.java
git rm src/main/java/me/lrg/skyblock/core/database/table/DatabaseSetup.java
git rm -r .idea
```

注意: `DatabaseSetup` は死にクラス(どこからも未参照)であることを `grep -rn "DatabaseSetup" src/main/java` で確認してから削除。参照が出た場合は削除せず報告。

- [ ] **Step 3: .gitignore に `.idea/` と `target/` が含まれることを確認、なければ追記**

- [ ] **Step 4: コンパイル確認**

Run: `mvn -q clean test-compile`
Expected: BUILD SUCCESS(旧コードがそのままコンパイルできる)

- [ ] **Step 5: コミット**

```bash
git add -A
git commit -m "ビルド基盤を刷新: JUnit5/surefire追加、PlaceholderAPI・死にコード削除、v0.5.0"
```

---

### Task 2: common/RandomSource + infra/config PluginSettings 【model: sonnet】

**Files:**
- Create: `src/main/java/me/lrg/skyblock/core/common/RandomSource.java`
- Create: `src/main/java/me/lrg/skyblock/core/infra/config/PluginSettings.java`
- Create: `src/main/java/me/lrg/skyblock/core/infra/config/SettingsValidationException.java`
- Create: `src/main/resources/config.yml`(新構造で全面書き換え)
- Test: `src/test/java/me/lrg/skyblock/core/infra/config/PluginSettingsTest.java`

**Interfaces:**
- Produces:
```java
// common: combat/fortune 両 domain が使う乱数抽象
@FunctionalInterface
public interface RandomSource {
    /** [0.0, 100.0) の一様乱数 */
    double nextPercent();
    static RandomSource threadLocal() { return () -> java.util.concurrent.ThreadLocalRandom.current().nextDouble(100.0); }
}

// infra/config
public final class PluginSettings {
    /** 検証失敗時は SettingsValidationException(全問題を列挙) */
    public static PluginSettings load(org.bukkit.configuration.file.FileConfiguration config);
    public DatabaseSettings database();
    public long defaultCoins();
    public long actionBarIntervalTicks();  // 5未満は5にクランプ(旧挙動維持)
    public record DatabaseSettings(String host, int port, String database, String username, String password) {}
}
public class SettingsValidationException extends RuntimeException {
    public SettingsValidationException(java.util.List<String> problems);
    public java.util.List<String> problems();
}
```

- [ ] **Step 1: 新 config.yml を作成**

```yaml
# LRGSkyBlock-Core 設定
database:
  host: localhost
  port: 3306
  name: lrgskyblock
  username: root
  password: ""   # 必須。空のままではプラグインは起動しません

player:
  default-coins: 0

action-bar:
  update-interval-ticks: 20
```

旧 config.yml の誤ネスト構造(`player:`/`messages:` が `database:` 配下)は仕様バグ2の修正として廃止。パスワードのハードコード値 `peka2305` は完全に排除する(仕様バグ3)。

- [ ] **Step 2: 失敗するテストを書く**

```java
package me.lrg.skyblock.core.infra.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PluginSettingsTest {

    private YamlConfiguration valid() {
        YamlConfiguration c = new YamlConfiguration();
        c.set("database.host", "db.example.com");
        c.set("database.port", 3307);
        c.set("database.name", "sky");
        c.set("database.username", "user");
        c.set("database.password", "secret");
        c.set("player.default-coins", 100L);
        c.set("action-bar.update-interval-ticks", 40L);
        return c;
    }

    @Test
    void 正常な設定を読み込める() {
        PluginSettings s = PluginSettings.load(valid());
        assertEquals("db.example.com", s.database().host());
        assertEquals(3307, s.database().port());
        assertEquals("sky", s.database().database());
        assertEquals("user", s.database().username());
        assertEquals("secret", s.database().password());
        assertEquals(100L, s.defaultCoins());
        assertEquals(40L, s.actionBarIntervalTicks());
    }

    @Test
    void パスワードが空なら検証エラー() {
        YamlConfiguration c = valid();
        c.set("database.password", "");
        SettingsValidationException e =
                assertThrows(SettingsValidationException.class, () -> PluginSettings.load(c));
        assertTrue(e.problems().stream().anyMatch(p -> p.contains("database.password")));
    }

    @Test
    void ポートが範囲外なら検証エラー() {
        YamlConfiguration c = valid();
        c.set("database.port", 70000);
        assertThrows(SettingsValidationException.class, () -> PluginSettings.load(c));
    }

    @Test
    void 負のデフォルトコインは検証エラー() {
        YamlConfiguration c = valid();
        c.set("player.default-coins", -1L);
        assertThrows(SettingsValidationException.class, () -> PluginSettings.load(c));
    }

    @Test
    void アクションバー間隔は5未満なら5にクランプ() {
        YamlConfiguration c = valid();
        c.set("action-bar.update-interval-ticks", 1L);
        assertEquals(5L, PluginSettings.load(c).actionBarIntervalTicks());
    }

    @Test
    void 複数の問題は全て列挙される() {
        YamlConfiguration c = valid();
        c.set("database.host", "");
        c.set("database.password", "");
        SettingsValidationException e =
                assertThrows(SettingsValidationException.class, () -> PluginSettings.load(c));
        assertEquals(2, e.problems().size());
    }
}
```

- [ ] **Step 3: テスト失敗を確認**

Run: `mvn -q test -Dtest=PluginSettingsTest`
Expected: コンパイルエラー(クラス未定義)

- [ ] **Step 4: RandomSource / SettingsValidationException / PluginSettings を実装**

検証ルール: host/name/username 非空白、password 非空白(空は「config.yml の database.password を設定してください」を含む日本語メッセージ)、port 1〜65535、default-coins ≥ 0。問題は全件集めてから例外にする。デフォルト値: host=localhost, port=3306, name=lrgskyblock, username=root, default-coins=0, interval=20。

- [ ] **Step 5: テスト成功を確認** — Run: `mvn -q test` / Expected: 全テスト PASS

- [ ] **Step 6: コミット** — `git add -A && git commit -m "infra/config: 型付き設定読み込みと起動時検証を追加(config.yml構造バグ修正)"`

---

### Task 3: infra/message Messages + messages.yml 【model: sonnet】

**Files:**
- Create: `src/main/java/me/lrg/skyblock/core/infra/message/Messages.java`
- Create: `src/main/resources/messages.yml`
- Test: `src/test/java/me/lrg/skyblock/core/infra/message/MessagesTest.java`

**Interfaces:**
- Produces:
```java
public final class Messages {
    public static Messages load(org.bukkit.configuration.file.FileConfiguration config);
    /** キー未定義なら "!key!" を返し警告ログ(起動後に気付けるように) */
    public String get(String key);
    /** {name} 形式のプレースホルダを置換。数値は String.valueOf */
    public String format(String key, java.util.Map<String, ?> placeholders);
    /** §レガシーコード文字列を Adventure Component に変換(LegacyComponentSerializer.legacySection) */
    public net.kyori.adventure.text.Component component(String key, java.util.Map<String, ?> placeholders);
}
```

- [ ] **Step 1: ベースラインから全ユーザー向け文字列を抽出して messages.yml を作る**

`git show f1aa796:<path>` で以下を精査し、**ユーザーに送信される全文字列**(sendMessage / sendActionBar / kick / usage)を逐語的に収集してキー化する。ログ専用文字列は対象外(ログは各クラスにハードコードのままでよい):

- `src/main/java/me/lrg/skyblock/core/manager/StatsManager.java`(クリティカル通知 `§6✧ クリティカル!`、ロード失敗 `§cステータスデータの読み込みに失敗しました。再ログインしてください。`、アクションバー書式)
- `src/main/java/me/lrg/skyblock/core/command/StatsCommand.java`(usage・エラー・表示行すべて)
- `src/main/java/me/lrg/skyblock/core/command/StatsDebugCommand.java`
- `src/main/java/me/lrg/skyblock/core/command/StatsCacheCommand.java`
- `src/main/java/me/lrg/skyblock/core/command/CoinCommand.java`
- `src/main/java/me/lrg/skyblock/core/command/ActionBarCommand.java`
- `src/main/java/me/lrg/skyblock/core/manager/PlayerManager.java`(キック文言)
- `src/main/java/me/lrg/skyblock/core/config/PlayerDefaultSettings.java`(キック文言フォールバック)
- `src/main/java/me/lrg/skyblock/core/model/StatsType.java`(`§a実装済み` / `§7未実装`)

キー体系(トップレベルで機能別):
```yaml
combat:
  critical: "§6✧ クリティカル!"
stats:
  load-failed: "§cステータスデータの読み込みに失敗しました。再ログインしてください。"
  not-loaded: "§c対象プレイヤーのStatsDataがまだ読み込まれていません。"
  implemented: "§a実装済み"
  not-implemented: "§7未実装"
  # ... StatsCommand/StatsDebugCommand の全表示行
common:
  player-not-online: "§c指定したプレイヤーがオンラインではありません。"
  no-permission: # CoinCommand の権限エラー文言を逐語で
actionbar:
  format: "§c❤ {current_health}/{max_health} §8| §b✎ {current_mana}/{max_mana}"
  # ... ActionBarCommand の各文言
coins:
  # ... CoinCommand の全文言({player} {amount} {coins} プレースホルダ化)
player:
  kick-load-failed: # PlayerDefaultSettings のフォールバック文言を逐語で
admin:
  # ... StatsDebugCommand / StatsCacheCommand の全文言
```

動的部分({player} 等)は元コードの文字列連結を正確にプレースホルダへ写像すること。**表示結果が1文字も変わらないことが受け入れ条件**。

- [ ] **Step 2: 失敗するテストを書く**

```java
package me.lrg.skyblock.core.infra.message;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class MessagesTest {

    private Messages messages() {
        YamlConfiguration c = new YamlConfiguration();
        c.set("combat.critical", "§6✧ クリティカル!");
        c.set("actionbar.format", "§c❤ {current_health}/{max_health}");
        return Messages.load(c);
    }

    @Test
    void キーから文字列を取得できる() {
        assertEquals("§6✧ クリティカル!", messages().get("combat.critical"));
    }

    @Test
    void プレースホルダが置換される() {
        String s = messages().format("actionbar.format",
                Map.of("current_health", 95, "max_health", 100));
        assertEquals("§c❤ 95/100", s);
    }

    @Test
    void 未定義キーはビックリマーク囲みで返る() {
        assertEquals("!missing.key!", messages().get("missing.key"));
    }

    @Test
    void 未置換プレースホルダはそのまま残る() {
        String s = messages().format("actionbar.format", Map.of("current_health", 1));
        assertEquals("§c❤ 1/{max_health}", s);
    }

    @Test
    void コンポーネント変換でレガシーコードが解釈される() {
        var component = messages().component("combat.critical", Map.of());
        assertNotNull(component);
    }
}
```

- [ ] **Step 3: テスト失敗を確認** — Run: `mvn -q test -Dtest=MessagesTest` / Expected: コンパイルエラー

- [ ] **Step 4: Messages を実装**(load 時に全値を String 化して不変 Map に保持。format は単純な `{key}` 逐次置換で正規表現不要)

- [ ] **Step 5: テスト成功を確認** — Run: `mvn -q test` / Expected: PASS

- [ ] **Step 6: コミット** — `git commit -m "infra/message: メッセージカタログを追加、全ユーザー向け文字列をmessages.ymlへ外部化"`

---

### Task 4: infra/scheduling + infra/db 【model: sonnet】

**Files:**
- Create: `src/main/java/me/lrg/skyblock/core/infra/scheduling/GameScheduler.java`
- Create: `src/main/java/me/lrg/skyblock/core/infra/db/Database.java`
- Create: `src/main/java/me/lrg/skyblock/core/infra/db/RepositoryException.java`
- Create: `src/main/java/me/lrg/skyblock/core/infra/db/SchemaMigrator.java`

**Interfaces:**
- Consumes: `PluginSettings.DatabaseSettings`(Task 2)
- Produces:
```java
public final class GameScheduler {
    public GameScheduler(org.bukkit.plugin.Plugin plugin);
    public void runSync(Runnable task);                  // Bukkit runTask
    public void runAsync(Runnable task);                 // Bukkit runTaskAsynchronously
    /** 繰り返しタスク。name はログ用。返り値の cancel() で停止。開始/停止時に "[LRG] <name> task started/stopped." を INFO ログ(旧挙動維持) */
    public TaskHandle repeatSync(String name, long intervalTicks, Runnable task);
    public interface TaskHandle { void cancel(); boolean isActive(); }
}

public final class Database implements AutoCloseable {
    public Database(PluginSettings.DatabaseSettings settings, java.util.logging.Logger logger); // HikariDataSource構築
    /** メインスレッドから呼ばれたら WARNING ログ(shutdownMode 中は抑制) */
    public <T> T withConnection(SQLFunction<T> fn);      // RepositoryException にラップ
    public void inTransaction(SQLConsumer fn);           // autoCommit退避/commit/rollback/復元を一元化
    public void setShutdownMode(boolean shutdownMode);   // onDisable 冒頭で true
    public void close();
    @FunctionalInterface public interface SQLFunction<T> { T apply(java.sql.Connection c) throws java.sql.SQLException; }
    @FunctionalInterface public interface SQLConsumer { void accept(java.sql.Connection c) throws java.sql.SQLException; }
}

public class RepositoryException extends RuntimeException {
    public RepositoryException(String message, java.sql.SQLException cause);
    public java.util.Optional<String> sqlState();
    public int errorCode();
}

public final class SchemaMigrator {
    public SchemaMigrator(Database database, java.util.logging.Logger logger);
    public void migrate(); // 未適用バージョンを順に適用
}
```

- [ ] **Step 1: GameScheduler を実装**(`Bukkit.getScheduler()` の薄いラッパー。repeatSync は旧 StatsManager の start/stop タスク定型文を置き換えるもの — `git show f1aa796:src/main/java/me/lrg/skyblock/core/manager/StatsManager.java` の 234-307 行のログ文言を踏襲)

- [ ] **Step 2: Database / RepositoryException を実装**

Hikari 設定は旧 `DatabaseManager`(`git show f1aa796:src/main/java/me/lrg/skyblock/core/database/DatabaseManager.java`)の JDBC URL 組み立て・プール設定を移植。ただし設定値は `DatabaseSettings` から受け取り、**パスワードフォールバックは存在しない**。`inTransaction` は旧 StatsRepository.saveStats(156-176行)の autoCommit 退避→commit/rollback→復元パターンを一元実装。

- [ ] **Step 3: SchemaMigrator を実装**

旧 `StatsSchemaMigrator`(`git show f1aa796:src/main/java/me/lrg/skyblock/core/database/StatsSchemaMigrator.java`)を土台に、バージョン付きステップのリスト構造へ一般化する:

```java
private record Migration(int version, String description, SQLConsumer step) {}
```

- v1: 旧 StatsSchemaMigrator と同一内容(schema_versions / player_stats / player_extra_stats 作成、カラム補完、データ正規化)。**既存DBでは schema_versions に記録済みのためスキップされる**よう、適用判定は旧実装と同じ「schema_versions の最大 version と比較」方式
- v2: `player_data` の CREATE TABLE IF NOT EXISTS(仕様バグ1修正)。カラム定義は旧 `PlayerRepository` の SQL(`git show f1aa796:src/main/java/me/lrg/skyblock/core/repository/PlayerRepository.java`)から逆算: `uuid VARCHAR(36) PRIMARY KEY, name VARCHAR(16) NOT NULL, coins BIGINT NOT NULL DEFAULT 0`。旧 DatabaseSetup.java の定義も参考にすること
- player_stats のカラム定義は「単一の LinkedHashMap<String, String>(カラム名→型定義)」から CREATE 文と ALTER 文の両方を生成し、二重管理を解消(仕様 §5)

- [ ] **Step 4: コンパイル確認** — Run: `mvn -q clean test-compile` / Expected: BUILD SUCCESS

- [ ] **Step 5: コミット** — `git commit -m "infra: GameScheduler / Database(withConnection・inTransaction) / 汎用SchemaMigrator を追加(player_data自動作成バグ修正)"`

---

### Task 5: stats/domain 一式 【model: opus】

**Files:**
- Create: `src/main/java/me/lrg/skyblock/core/stats/domain/BaseStatsType.java`
- Create: `src/main/java/me/lrg/skyblock/core/stats/domain/StatsType.java`
- Create: `src/main/java/me/lrg/skyblock/core/stats/domain/StatsCategory.java`
- Create: `src/main/java/me/lrg/skyblock/core/stats/domain/StatsLayer.java`
- Create: `src/main/java/me/lrg/skyblock/core/stats/domain/StatsLoadState.java`
- Create: `src/main/java/me/lrg/skyblock/core/stats/domain/StatsDefaults.java`
- Create: `src/main/java/me/lrg/skyblock/core/stats/domain/StatsProfile.java`
- Create: `src/main/java/me/lrg/skyblock/core/stats/domain/StatModifiers.java`
- Create: `src/main/java/me/lrg/skyblock/core/stats/domain/CalculatedStats.java`
- Create: `src/main/java/me/lrg/skyblock/core/stats/domain/StatsCalculator.java`
- Test: `src/test/java/me/lrg/skyblock/core/stats/domain/StatsCalculatorTest.java`
- Test: `src/test/java/me/lrg/skyblock/core/stats/domain/StatsProfileTest.java`
- Test: `src/test/java/me/lrg/skyblock/core/stats/domain/StatModifiersTest.java`

**Interfaces:**
- Produces:
```java
public enum StatsLayer { EQUIPMENT, SKILL, PET, ACCESSORY, TEMPORARY }
public enum StatsLoadState { NOT_LOADED, LOADING, LOADED, FAILED }
public enum BaseStatsType { HEALTH, MANA, STRENGTH, DEFENSE, SPEED, CRITICAL_CHANCE, MAGIC_FIND;
    /** 小文字スネークキー("critical_chance" 等)。コマンド入力・DBカラム対応に使う */
    public String key();
    public static java.util.Optional<BaseStatsType> fromKey(String raw);
}
// StatsType / StatsCategory: 旧 model の全34定数・全フィールド(key, displayName, defaultValue, implemented, category)を逐語移植。
// ただし getImplementationStatusText() は移植しない(表示は Messages の stats.implemented / stats.not-implemented キーへ)
public final class StatsDefaults {
    public static final double HEALTH = 100.0, MANA = 100.0, STRENGTH = 0.0, DEFENSE = 0.0,
                               SPEED = 100.0, CRITICAL_CHANCE = 30.0, MAGIC_FIND = 0.0;
    public static final double MIN_HEALTH = 1.0, MAX_HEALTH = 10000.0, MAX_VISUAL_HEALTH = 40.0;
    public static final double MIN_MANA = 0.0, MAX_MANA = 1000000.0;
    public static final double MANA_REGEN_PERCENT_PER_TICK = 0.02;
    public static final double SPEED_TO_MOVEMENT_SPEED_RATE = 0.001;
    public static final double MIN_MOVEMENT_SPEED = 0.0, MAX_MOVEMENT_SPEED = 1.0;
    public static StatsProfile newDefaultProfile(java.util.UUID uuid);
}
public final class StatsProfile {  // 旧 StatsData の enum 駆動版
    public StatsProfile(java.util.UUID uuid, double health, double mana, double strength,
                        double defense, double speed, double criticalChance, double magicFind);
    public java.util.UUID uuid();
    public double getBase(BaseStatsType type);
    public void setBase(BaseStatsType type, double value);   // 値が変わった時だけ dirty
    public double getExtra(StatsType type);                   // 未設定は type.getDefaultValue()
    public void setExtra(StatsType type, double value);       // 値が変わった時だけ dirty
    public java.util.Map<StatsType, Double> extraSnapshot();
    public boolean isDirty(); public void markDirty(); public void markClean();
}
public final class StatModifiers {  // 旧 StatsModifierData: synchronized・ゼロ値プルーニング維持
    public double getBase(BaseStatsType type); public void setBase(BaseStatsType type, double value);
    public double getExtra(StatsType type); public void setExtra(StatsType type, double value);
    public boolean isEmpty();
    public java.util.Map<BaseStatsType, Double> baseSnapshot();
    public java.util.Map<StatsType, Double> extraSnapshot();
    public static StatModifiers copyOf(StatModifiers source);
}
public final class CalculatedStats {  // 不変
    public java.util.UUID uuid();
    public double getBase(BaseStatsType type);  // 新: enum 駆動アクセサ(StatsDebugCommand の4連switch排除用)
    public double getHealth(); public double getMana(); public double getStrength(); public double getDefense();
    public double getSpeed(); public double getCriticalChance(); public double getMagicFind();
    public double getExtraStat(StatsType type);
}
public final class StatsCalculator {  // 純粋関数
    public static CalculatedStats calculate(StatsProfile profile,
            java.util.Map<StatsLayer, StatModifiers> layers);  // layers は null 可(旧挙動)
}
```

- [ ] **Step 1: 旧モデルを読む** — `git show f1aa796:src/main/java/me/lrg/skyblock/core/model/StatsType.java`(および StatsCategory / StatsData / StatsModifierData / CalculatedStats / StatsCalculationManager)。StatsType の34定数のキー・日本語表示名・デフォルト値・implemented フラグ・カテゴリを**一覧表としてテストに写す**

- [ ] **Step 2: 失敗するテストを書く**

StatsCalculatorTest(移植元 = StatsCalculationManager.calculate、f1aa796 の 23-74 行):

```java
package me.lrg.skyblock.core.stats.domain;

import org.junit.jupiter.api.Test;
import java.util.Map;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class StatsCalculatorTest {
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test
    void レイヤーなしはベース値がそのまま出る() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 30, 0);
        CalculatedStats c = StatsCalculator.calculate(p, null);
        assertEquals(100.0, c.getHealth());
        assertEquals(30.0, c.getCriticalChance());
    }

    @Test
    void 複数レイヤーのベースステータスは加算される() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 30, 0);
        StatModifiers equip = new StatModifiers();
        equip.setBase(BaseStatsType.HEALTH, 50);
        StatModifiers skill = new StatModifiers();
        skill.setBase(BaseStatsType.HEALTH, 25);
        CalculatedStats c = StatsCalculator.calculate(p,
                Map.of(StatsLayer.EQUIPMENT, equip, StatsLayer.SKILL, skill));
        assertEquals(175.0, c.getHealth());
    }

    @Test
    void エクストラステータスもレイヤー合算される() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 30, 0);
        p.setExtra(StatsType.MINING_FORTUNE, 10);
        StatModifiers m = new StatModifiers();
        m.setExtra(StatsType.MINING_FORTUNE, 15);
        CalculatedStats c = StatsCalculator.calculate(p, Map.of(StatsLayer.PET, m));
        assertEquals(25.0, c.getExtraStat(StatsType.MINING_FORTUNE));
    }

    @Test
    void 負の合計は0に切り上げられる() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 30, 0);
        StatModifiers m = new StatModifiers();
        m.setBase(BaseStatsType.STRENGTH, -50);
        CalculatedStats c = StatsCalculator.calculate(p, Map.of(StatsLayer.TEMPORARY, m));
        assertEquals(0.0, c.getStrength());
    }

    @Test
    void クリティカル率は0から100にクランプされる() {
        StatsProfile p = new StatsProfile(ID, 100, 100, 0, 0, 100, 90, 0);
        StatModifiers m = new StatModifiers();
        m.setBase(BaseStatsType.CRITICAL_CHANCE, 50);
        CalculatedStats c = StatsCalculator.calculate(p, Map.of(StatsLayer.EQUIPMENT, m));
        assertEquals(100.0, c.getCriticalChance());
    }

    @Test
    void 非有限値は無害化される() {
        StatsProfile p = new StatsProfile(ID, Double.NaN, 100, 0, 0, 100, 30, 0);
        CalculatedStats c = StatsCalculator.calculate(p, null);
        assertEquals(0.0, c.getHealth());
    }
}
```

StatsProfileTest: setBase 同値で dirty にならない/異値で dirty/markClean、getExtra 未設定はデフォルト値。
StatModifiersTest: ゼロ値 set でエントリ削除(プルーニング)/isEmpty/copyOf が独立コピー。

- [ ] **Step 3: テスト失敗を確認** — Run: `mvn -q test` / Expected: コンパイルエラー

- [ ] **Step 4: 実装**(サニタイズ規則は旧 StatsCalculationManager 176-196 行を逐語移植: 非有限→0、負→0、crit は 0-100 クランプ、extra は全 StatsType をデフォルト補完してサニタイズ)

- [ ] **Step 5: テスト成功を確認** — Run: `mvn -q test` / Expected: PASS

- [ ] **Step 6: コミット** — `git commit -m "stats/domain: ステータスモデルと純粋計算器を移植(enum駆動アクセサで重複switch排除の土台)"`

---

### Task 6: resource/domain 【model: sonnet】

**Files:**
- Create: `src/main/java/me/lrg/skyblock/core/resource/domain/ResourcePool.java`
- Create: `src/main/java/me/lrg/skyblock/core/resource/domain/ManaRegenPolicy.java`
- Test: `src/test/java/me/lrg/skyblock/core/resource/domain/ResourcePoolTest.java`
- Test: `src/test/java/me/lrg/skyblock/core/resource/domain/ManaRegenPolicyTest.java`

**Interfaces:**
- Consumes: `StatsDefaults`(Task 5)
- Produces:
```java
public final class ResourcePool {  // 静的純粋関数のみ
    public static double clamp(double value, double min, double max);
    /** 旧 applyHealth/applyMana 共通の比率保存リスケール:
     *  ratio = oldMax <= 0 ? 1.0 : clamp(oldCurrent/oldMax, 0, 1); return clamp(newMax*ratio, 0, newMax) */
    public static double rescalePreservingRatio(double oldMax, double oldCurrent, double newMax);
}
public final class ManaRegenPolicy {
    /** max(1.0, maxMana * StatsDefaults.MANA_REGEN_PERCENT_PER_TICK) */
    public static double regenAmount(double maxMana);
}
```

- [ ] **Step 1: 失敗するテストを書く**(移植元: `git show f1aa796:src/main/java/me/lrg/skyblock/core/manager/StatsManager.java` の applyHealth 707-719行 / applyMana 757-770行 / regenerateManaForOnlinePlayers 772-788行)

```java
class ResourcePoolTest {
    @Test void 最大値変更時に現在値比率が保存される() {
        // 100/200 (50%) → newMax 400 → 200
        assertEquals(200.0, ResourcePool.rescalePreservingRatio(200, 100, 400));
    }
    @Test void 旧最大値が0以下なら比率は1として扱う() {
        assertEquals(300.0, ResourcePool.rescalePreservingRatio(0, 50, 300));
    }
    @Test void 現在値が旧最大値超過でも比率は1にクランプ() {
        assertEquals(100.0, ResourcePool.rescalePreservingRatio(50, 80, 100));
    }
    @Test void クランプの境界() {
        assertEquals(1.0, ResourcePool.clamp(-5, 1, 10));
        assertEquals(10.0, ResourcePool.clamp(15, 1, 10));
        assertEquals(5.0, ResourcePool.clamp(5, 1, 10));
    }
}
class ManaRegenPolicyTest {
    @Test void 最大マナの2パーセントが回復量() { assertEquals(20.0, ManaRegenPolicy.regenAmount(1000)); }
    @Test void 最低でも1回復する() { assertEquals(1.0, ManaRegenPolicy.regenAmount(10)); }
}
```

- [ ] **Step 2: 失敗確認** — Run: `mvn -q test` / Expected: コンパイルエラー
- [ ] **Step 3: 実装** — 上記 Javadoc 通り
- [ ] **Step 4: 成功確認** — Run: `mvn -q test` / Expected: PASS
- [ ] **Step 5: コミット** — `git commit -m "resource/domain: 比率保存リスケールとマナ回復量計算を共通化(体力/マナ重複解消)"`

---

### Task 7: combat/domain DamageCalculator 【model: sonnet】

**Files:**
- Create: `src/main/java/me/lrg/skyblock/core/combat/domain/DamageCalculator.java`
- Test: `src/test/java/me/lrg/skyblock/core/combat/domain/DamageCalculatorTest.java`

**Interfaces:**
- Consumes: `RandomSource`(Task 2)
- Produces:
```java
public final class DamageCalculator {
    public DamageCalculator(RandomSource random);
    public record AttackResult(double damage, boolean critical) {}
    /** 旧 calculateAttackDamage(f1aa796 StatsManager 325-344行)の式:
     *  damage = baseDamage * (1 + max(0,strength)/100)
     *  crit: clamp(criticalChance,0,100) > roll → damage *= 1 + max(0,critDamageStat)/100 */
    public AttackResult calculateAttack(double baseDamage, double strength,
                                        double criticalChance, double critDamageStat);
    /** 旧 calculateDefenseDamage(346-356行): incoming * (100 / (100 + max(0,defense))) */
    public static double applyDefense(double incomingDamage, double defense);
}
```

- [ ] **Step 1: 失敗するテストを書く**

```java
class DamageCalculatorTest {
    private static final RandomSource NEVER_CRIT = () -> 99.999;
    private static final RandomSource ALWAYS_CRIT = () -> 0.0;

    @Test void ストレングス補正が乗る() {
        var r = new DamageCalculator(NEVER_CRIT).calculateAttack(10, 50, 0, 0);
        assertEquals(15.0, r.damage()); assertFalse(r.critical());
    }
    @Test void クリティカルでクリダメ補正が乗る() {
        var r = new DamageCalculator(ALWAYS_CRIT).calculateAttack(10, 0, 100, 50);
        assertEquals(15.0, r.damage()); assertTrue(r.critical());
    }
    @Test void クリティカル率0では発動しない() {
        var r = new DamageCalculator(ALWAYS_CRIT).calculateAttack(10, 0, 0, 50);
        assertFalse(r.critical());
    }
    @Test void 負のストレングスは0扱い() {
        var r = new DamageCalculator(NEVER_CRIT).calculateAttack(10, -30, 0, 0);
        assertEquals(10.0, r.damage());
    }
    @Test void 防御は逓減式で軽減する() {
        assertEquals(50.0, DamageCalculator.applyDefense(100, 100)); // 100 * 100/200
        assertEquals(100.0, DamageCalculator.applyDefense(100, 0));
    }
}
```

crit 判定は `random.nextPercent() < clamp(criticalChance, 0, 100)`(旧 rollCritical 844-847行と同値)。

- [ ] **Step 2: 失敗確認** → **Step 3: 実装** → **Step 4: 成功確認**(`mvn -q test` PASS)
- [ ] **Step 5: コミット** — `git commit -m "combat/domain: ダメージ計算を純粋関数化(Random注入でテスト可能に)"`

---

### Task 8: fortune/domain 一式 【model: opus】

**Files:**
- Create: `src/main/java/me/lrg/skyblock/core/fortune/domain/FortuneCategory.java`
- Create: `src/main/java/me/lrg/skyblock/core/fortune/domain/FortuneRule.java`
- Create: `src/main/java/me/lrg/skyblock/core/fortune/domain/FortuneRuleSet.java`
- Create: `src/main/java/me/lrg/skyblock/core/fortune/domain/VanillaFortuneTable.java`
- Create: `src/main/java/me/lrg/skyblock/core/fortune/domain/FortuneCalculator.java`
- Test: `src/test/java/me/lrg/skyblock/core/fortune/domain/FortuneCalculatorTest.java`
- Test: `src/test/java/me/lrg/skyblock/core/fortune/domain/VanillaFortuneTableTest.java`
- Test: `src/test/java/me/lrg/skyblock/core/fortune/domain/FortuneRuleSetTest.java`

**Interfaces:**
- Consumes: `RandomSource`(Task 2), `StatsType`(Task 5)
- Produces:
```java
public enum FortuneCategory { ORE, BLOCK, GEMSTONE, DWARVEN_METAL, FARMING, FORAGING;
    public static java.util.Optional<FortuneCategory> fromString(String raw); // 旧 model 版と同じ寛容パース
    /** カテゴリ標準の StatsType: ORE→ORE_FORTUNE, BLOCK→BLOCK_FORTUNE, GEMSTONE→GEMSTONE_FORTUNE,
     *  DWARVEN_METAL→DWARVEN_METAL_FORTUNE, FARMING→FARMING_FORTUNE, FORAGING→FORAGING_FORTUNE */
    public StatsType categoryStat();
    /** ORE/BLOCK/GEMSTONE/DWARVEN_METAL のみ true(MINING_FORTUNE とエンチャ換算が加算されるカテゴリ) */
    public boolean isMiningFamily();
}
public record FortuneRule(org.bukkit.Material material, FortuneCategory category,
                          java.util.Optional<StatsType> materialStat, int baseDropAmount,
                          java.util.Set<org.bukkit.Material> allowedDrops,
                          boolean vertical, boolean applyEnchantFortune, boolean fortuneEnabled) {
    public boolean acceptsDrop(org.bukkit.Material dropType); // allowedDrops 空なら material 自身と一致で許可
}
public final class FortuneRuleSet {
    public FortuneRuleSet(java.util.Map<org.bukkit.Material, FortuneRule> rules, double maximumFortune);
    public java.util.Optional<FortuneRule> ruleFor(org.bukkit.Material material);
    public double clampFortune(double value); // maximumFortune <= 0 は無制限(旧挙動)
    public java.util.Collection<FortuneRule> all();
}
public final class VanillaFortuneTable {
    /** 0以下→0, 1→10, 2→20, 3→30, 4→45, n>4→45+(n-4)*15(f1aa796 FortuneToolUtil と同値) */
    public static double miningFortuneFor(int enchantLevel);
}
public final class FortuneCalculator {
    public FortuneCalculator(RandomSource random);
    /** f1aa796 FortuneManager.calculateDropAmount(24-41行)を逐語移植:
     *  baseAmount<=0→0。guaranteed=floor(f/100); result=base*(1+guaranteed);
     *  base 個それぞれについて roll < f%100 なら +1 */
    public int calculateDropAmount(int baseAmount, double fortune);
}
```

- [ ] **Step 1: 移植元を読む** — `git show f1aa796:` で FortuneManager / FortuneToolUtil / FortuneCategory / FortuneTargetRule / FortuneTargetSettings の5ファイル

- [ ] **Step 2: 失敗するテストを書く**

```java
class FortuneCalculatorTest {
    private static final RandomSource NEVER = () -> 99.999;
    private static final RandomSource ALWAYS = () -> 0.0;

    @Test void フォーチュン0はそのままの個数() {
        assertEquals(3, new FortuneCalculator(NEVER).calculateDropAmount(3, 0));
    }
    @Test void フォーチュン100は2倍保証() {
        assertEquals(2, new FortuneCalculator(NEVER).calculateDropAmount(1, 100));
    }
    @Test void 端数はベース個数ぶんロールされる() {
        // fortune 250: 保証 = base*(1+2)=9, 端数50% が base(3)回全部成功 → 12
        assertEquals(12, new FortuneCalculator(ALWAYS).calculateDropAmount(3, 250));
        assertEquals(9,  new FortuneCalculator(NEVER).calculateDropAmount(3, 250));
    }
    @Test void ベース0以下は常に0() {
        assertEquals(0, new FortuneCalculator(ALWAYS).calculateDropAmount(0, 500));
    }
}
class VanillaFortuneTableTest {
    @Test void 換算テーブル() {
        assertEquals(0.0,  VanillaFortuneTable.miningFortuneFor(0));
        assertEquals(10.0, VanillaFortuneTable.miningFortuneFor(1));
        assertEquals(20.0, VanillaFortuneTable.miningFortuneFor(2));
        assertEquals(30.0, VanillaFortuneTable.miningFortuneFor(3));
        assertEquals(45.0, VanillaFortuneTable.miningFortuneFor(4));
        assertEquals(60.0, VanillaFortuneTable.miningFortuneFor(5));
        assertEquals(75.0, VanillaFortuneTable.miningFortuneFor(6));
    }
}
class FortuneRuleSetTest {
    @Test void 最大フォーチュン0以下は無制限() {
        assertEquals(99999.0, new FortuneRuleSet(java.util.Map.of(), 0).clampFortune(99999));
    }
    @Test void 最大フォーチュンでクランプされる() {
        assertEquals(500.0, new FortuneRuleSet(java.util.Map.of(), 500).clampFortune(700));
    }
    @Test void ドロップ許可は明示リストまたは自身() {
        FortuneRule explicit = new FortuneRule(org.bukkit.Material.DIAMOND_ORE, FortuneCategory.ORE,
                java.util.Optional.empty(), 1, java.util.Set.of(org.bukkit.Material.DIAMOND),
                false, true, true);
        assertTrue(explicit.acceptsDrop(org.bukkit.Material.DIAMOND));
        assertFalse(explicit.acceptsDrop(org.bukkit.Material.STONE));
        FortuneRule self = new FortuneRule(org.bukkit.Material.CACTUS, FortuneCategory.FARMING,
                java.util.Optional.of(StatsType.CACTUS_FORTUNE), 1, java.util.Set.of(),
                true, false, true);
        assertTrue(self.acceptsDrop(org.bukkit.Material.CACTUS));
    }
}
```

- [ ] **Step 3: 失敗確認** → **Step 4: 実装** → **Step 5: 成功確認**(`mvn -q test` PASS)
- [ ] **Step 6: コミット** — `git commit -m "fortune/domain: ルールモデル・エンチャ換算・ドロップ数計算を移植(YAML駆動化の土台)"`

---

### Task 9: economy/domain CoinMath 【model: sonnet】

**Files:**
- Create: `src/main/java/me/lrg/skyblock/core/economy/domain/CoinMath.java`
- Test: `src/test/java/me/lrg/skyblock/core/economy/domain/CoinMathTest.java`

**Interfaces:**
- Produces:
```java
public final class CoinMath {  // 旧 CoinManager(f1aa796)の防御的検査を純粋関数化
    /** amount < 0 または overflow なら empty */
    public static java.util.OptionalLong add(long current, long amount);
    /** amount < 0 または残高不足なら empty */
    public static java.util.OptionalLong subtract(long current, long amount);
    /** value < 0 は不正 */
    public static boolean isValidBalance(long value);
}
```

- [ ] **Step 1: 失敗するテストを書く**(`git show f1aa796:src/main/java/me/lrg/skyblock/core/manager/CoinManager.java` の検査を写す: オーバーフロー検査 `Long.MAX_VALUE - current < amount`、負数拒否、残高不足拒否)

```java
class CoinMathTest {
    @Test void 加算できる() { assertEquals(150, CoinMath.add(100, 50).getAsLong()); }
    @Test void 負の加算は拒否() { assertTrue(CoinMath.add(100, -1).isEmpty()); }
    @Test void オーバーフローは拒否() { assertTrue(CoinMath.add(Long.MAX_VALUE, 1).isEmpty()); }
    @Test void 減算できる() { assertEquals(50, CoinMath.subtract(100, 50).getAsLong()); }
    @Test void 残高不足は拒否() { assertTrue(CoinMath.subtract(100, 101).isEmpty()); }
    @Test void 負の減算は拒否() { assertTrue(CoinMath.subtract(100, -1).isEmpty()); }
}
```

- [ ] **Step 2: 失敗確認** → **Step 3: 実装** → **Step 4: 成功確認** → **Step 5: コミット** — `git commit -m "economy/domain: コイン演算の防御的検査を純粋関数化"`

---

### Task 10: stats/application StatsService + stats/adapter StatsRepository 【model: opus】

**Files:**
- Create: `src/main/java/me/lrg/skyblock/core/stats/application/StatsService.java`
- Create: `src/main/java/me/lrg/skyblock/core/stats/adapter/StatsRepository.java`

**Interfaces:**
- Consumes: Task 4 (`Database`, `GameScheduler`, `RepositoryException`), Task 5 (stats/domain 全型), Task 3 (`Messages`)
- Produces:
```java
public final class StatsRepository {  // 旧 repository/StatsRepository の SQL を逐語移植、Database ヘルパー経由に
    public StatsRepository(Database database, java.util.logging.Logger logger);
    public java.util.Optional<StatsProfile> load(java.util.UUID uuid);
    public void create(StatsProfile profile);
    public void save(StatsProfile profile);   // inTransaction 使用
    public boolean exists(java.util.UUID uuid);
}

public final class StatsService {
    public StatsService(GameScheduler scheduler, StatsRepository repository,
                        Messages messages, java.util.logging.Logger logger);
    // --- セッションライフサイクル ---
    public void handleJoin(org.bukkit.entity.Player player);  // 原子的 LOADING 遷移 + 非同期ロード
    public void handleQuit(java.util.UUID uuid);              // 非同期保存(成功時のみキャッシュ除去)
    public StatsLoadState loadState(java.util.UUID uuid);
    public boolean isLoaded(java.util.UUID uuid);
    // --- 読み取り ---
    public java.util.Optional<StatsProfile> profile(java.util.UUID uuid);
    public java.util.Optional<CalculatedStats> calculated(java.util.UUID uuid);
    public double extraStat(java.util.UUID uuid, StatsType type); // 未ロード時は type.getDefaultValue()
    // --- レイヤー操作(旧 StatsCalculationManager API 相当。変更後は statsChangedCallback を発火)---
    public void setLayerBase(java.util.UUID uuid, StatsLayer layer, BaseStatsType type, double value);
    public void setLayerExtra(java.util.UUID uuid, StatsLayer layer, StatsType type, double value);
    public void replaceLayer(java.util.UUID uuid, StatsLayer layer, StatModifiers modifiers);
    public void clearLayer(java.util.UUID uuid, StatsLayer layer);
    public java.util.Map<StatsLayer, StatModifiers> layerSnapshot(java.util.UUID uuid);
    // --- ベースステータス変更(コマンド用。dirty 化 + callback 発火)---
    public boolean setBase(java.util.UUID uuid, BaseStatsType type, double value);   // 未ロードなら false
    public boolean setExtra(java.util.UUID uuid, StatsType type, double value);
    // --- 永続化 ---
    public void saveDirtyAsync();     // オートセーブ本体(全保存経路共通の in-flight ガード)
    public void saveAllBlocking();    // シャットダウン専用(名前で同期を明示)
    public void clearCache();
    // --- 診断(/lrg cache 用)---
    public record CacheDiagnostics(int cached, int dirty, int loading, int failed, int saving) {}
    public CacheDiagnostics diagnostics();
    // --- 配線(bootstrap が設定。ステータス変化時に属性/リソース/アクションバー更新を伝える)---
    public void setStatsChangedCallback(java.util.function.Consumer<java.util.UUID> callback);
}
```

- [ ] **Step 1: 移植元を読む** — `git show f1aa796:src/main/java/me/lrg/skyblock/core/manager/StatsManager.java` と `.../repository/StatsRepository.java` の全体

- [ ] **Step 2: StatsRepository を実装**(SQL文・カラム名は逐語維持。try-with-resources+SQLException→RepositoryException の定型は `Database.withConnection`/`inTransaction` に置き換わるため各メソッド3-5行になるはず)

- [ ] **Step 3: StatsService を実装 — 状態機械の核心**

内部構造(仕様 §4。TOCTOU バグ7・二重保存バグ8の修正):

```java
private sealed interface Entry permits Loading, Loaded, Failed {}
private record Loading() implements Entry {}
private static final class Loaded implements Entry {
    final StatsProfile profile;
    final ConcurrentMap<StatsLayer, StatModifiers> layers = new ConcurrentHashMap<>();
    Loaded(StatsProfile profile) { this.profile = profile; }
}
private record Failed() implements Entry {}

private final ConcurrentMap<UUID, Entry> entries = new ConcurrentHashMap<>();
private final Set<UUID> saving = ConcurrentHashMap.newKeySet();  // 全保存経路共通ガード
```

handleJoin の原子的遷移(check-then-put を compute で一体化):

```java
public void handleJoin(Player player) {
    UUID uuid = player.getUniqueId();
    boolean[] started = {false};
    entries.compute(uuid, (k, cur) -> {
        if (cur instanceof Loading || cur instanceof Loaded) return cur; // 既にロード中/済み → 何もしない
        started[0] = true;
        return new Loading();
    });
    if (started[0]) scheduler.runAsync(() -> loadAsync(uuid));
}
```

- `loadAsync`: 旧 loadOrCreateStats(load → 無ければ createDefault+create)を実行し、`scheduler.runSync` でメインスレッドに戻して「プレイヤーがまだオンラインなら Loaded に遷移+callback、オフラインなら entries から除去」(旧 cacheAndApplyIfOnline 相当)。失敗時は Failed に遷移し、メインスレッドで `messages.get("stats.load-failed")` を送信(旧 markLoadFailed 相当)
- `handleQuit`: entry が Loaded なら非同期で saveWithRetry(旧 SAVE_RETRY_COUNT=2 維持)。**saving ガードを通す**(バグ8修正)。成功時のみ `entries.remove(uuid, entry)`、失敗時は entry を残して SEVERE ログ(次のオートセーブが再試行する — 旧挙動の改善版であることを Javadoc に明記)
- `saveDirtyAsync`: 全 Loaded かつ dirty な profile について、saving.add が成功したものだけ非同期保存(旧 saveDirtyStatsAsynchronously 181-202行 と同じ構造)
- `saveAllBlocking`: 呼び出しスレッドで直列に saveWithRetry(旧 saveAllSynchronously 維持。Database は shutdownMode で警告抑制)
- レイヤー操作: Loaded entry の layers に対し旧 StatsCalculationManager の setBaseStatModifier / setExtraStatModifier / replaceLayer / clearLayer / getLayerSnapshot(86-174行)の意味を移植。**空レイヤーのプルーニングは synchronized(layers) を全ミューテーション経路で一貫して取る**(旧コードの同期不整合の修正)
- `calculated`: `StatsCalculator.calculate(profile, layers)` を都度呼ぶ(旧挙動と同じ・キャッシュしない)

- [ ] **Step 4: コンパイル確認** — Run: `mvn -q clean test-compile` / Expected: BUILD SUCCESS
- [ ] **Step 5: 既存テスト回帰確認** — Run: `mvn -q test` / Expected: PASS
- [ ] **Step 6: コミット** — `git commit -m "stats: StatsService(原子的状態機械・保存ガード統一)とStatsRepositoryを実装(TOCTOU/二重保存バグ修正)"`

---

### Task 11: player モジュール一式 【model: sonnet】

**Files:**
- Create: `src/main/java/me/lrg/skyblock/core/player/domain/PlayerProfile.java`
- Create: `src/main/java/me/lrg/skyblock/core/player/application/PlayerSessionService.java`
- Create: `src/main/java/me/lrg/skyblock/core/player/adapter/PlayerRepository.java`
- Create: `src/main/java/me/lrg/skyblock/core/player/adapter/PlayerConnectionListener.java`

**Interfaces:**
- Consumes: Task 4 (`Database`, `GameScheduler`), Task 2 (`PluginSettings`), Task 3 (`Messages`)
- Produces:
```java
public final class PlayerProfile {  // 旧 model/PlayerData 相当。メインスレッドからのみ変更する規約を Javadoc に明記
    public PlayerProfile(java.util.UUID uuid, String name, long coins);
    public java.util.UUID uuid(); public String name(); public long coins();
    public void setName(String name); public void setCoins(long coins);
}
public final class PlayerRepository {  // 旧 repository/PlayerRepository の SQL 逐語移植、Database ヘルパー経由
    public PlayerRepository(Database database, java.util.logging.Logger logger);
    public boolean exists(java.util.UUID uuid);
    public java.util.Optional<PlayerProfile> load(java.util.UUID uuid);
    public void create(PlayerProfile profile);
    public void save(PlayerProfile profile);
}
public final class PlayerSessionService {
    public PlayerSessionService(GameScheduler scheduler, PlayerRepository repository,
                                long defaultCoins, Messages messages, java.util.logging.Logger logger);
    public void handleJoin(org.bukkit.entity.Player player); // 非同期 load-or-create。失敗時はメインスレッドで kick(messages "player.kick-load-failed")
    public void handleQuit(java.util.UUID uuid);             // キャッシュ除去+非同期保存
    public java.util.Optional<PlayerProfile> profile(java.util.UUID uuid);
    public void saveAllBlocking();
    public void clearCache();
}
public final class PlayerConnectionListener implements org.bukkit.event.Listener {
    public PlayerConnectionListener(PlayerSessionService sessions);
    // PlayerJoinEvent / PlayerQuitEvent → sessions.handleJoin / handleQuit のみ(stats には触れない)
}
```

- [ ] **Step 1: 移植元を読む** — `git show f1aa796:` で PlayerManager / PlayerRepository / PlayerData / PlayerListener
- [ ] **Step 2: 実装**。移植時の必須修正(分析で確認済みの重複):
  - 旧 loadPlayerAsync 内の「デフォルト PlayerData 生成+createPlayer」インライン重複(147-157行)は単一プライベートメソッドに統一
  - 旧 RepositoryException / Exception の同一 catch 2連(169-175行)はマルチキャッチ or 共通ハンドラに統一
  - ロード成功/開始の INFO 冗長ログ(毎ジョイン3-4行)は「開始」「完了」の2行以内に削減(ログ文言は新規で可)
  - キック処理は旧 kickPlayerIfOnline(212-223行)の LegacyComponentSerializer 変換を `messages.component("player.kick-load-failed", Map.of())` に置き換え
- [ ] **Step 3: コンパイル+回帰確認** — Run: `mvn -q clean test` / Expected: PASS
- [ ] **Step 4: コミット** — `git commit -m "player: セッションサービス・リポジトリ・接続リスナーを移植(機能内で完結する依存に整理)"`

---

### Task 12: resource/application + adapter 【model: sonnet】

**Files:**
- Create: `src/main/java/me/lrg/skyblock/core/resource/application/HealthDisplay.java`
- Create: `src/main/java/me/lrg/skyblock/core/resource/application/ResourceService.java`
- Create: `src/main/java/me/lrg/skyblock/core/resource/adapter/BukkitHealthDisplay.java`
- Create: `src/main/java/me/lrg/skyblock/core/resource/adapter/VitalsListener.java`

**Interfaces:**
- Consumes: Task 5 (`StatsDefaults`, `CalculatedStats`), Task 6 (`ResourcePool`, `ManaRegenPolicy`), Task 10 (`StatsService`), Task 4 (`GameScheduler`)
- Produces:
```java
public interface HealthDisplay {  // application 層のポート
    void apply(org.bukkit.entity.Player player, double currentHealth, double maxHealth);
}
public final class BukkitHealthDisplay implements HealthDisplay {
    public BukkitHealthDisplay(java.util.logging.Logger logger);
    // 旧 applyVisualHealth(f1aa796 StatsManager 737-755行)逐語移植:
    // visualMax = min(maxHealth, 40); ratio; 生存中の 0 以下は min(0.5, visualMax) 床; setBaseValue+setHealth
}
public final class ResourceService {
    public ResourceService(StatsService stats, HealthDisplay display);
    // --- 体力(旧 573-705行の意味を維持)---
    public double maxHealth(org.bukkit.entity.Player p);      // calculated().health を [1,10000] クランプ、未ロードは100
    public double currentHealth(org.bukkit.entity.Player p);  // 未記録は maxHealth(満タン)
    public void setCurrentHealth(org.bukkit.entity.Player p, double value); // クランプ+display.apply
    public void heal(org.bukkit.entity.Player p, double amount);
    public void resetHealth(org.bukkit.entity.Player p);
    public void markDead(org.bukkit.entity.Player p);
    public void syncHealthFromBukkit(org.bukkit.entity.Player p); // 旧 syncCurrentHealthFromBukkit 689-705行
    // --- マナ ---
    public double maxMana(org.bukkit.entity.Player p);
    public double currentMana(org.bukkit.entity.Player p);
    public void setCurrentMana(org.bukkit.entity.Player p, double value);
    public boolean hasEnoughMana(org.bukkit.entity.Player p, double amount);
    public boolean consumeMana(org.bukkit.entity.Player p, double amount);
    public void restoreMana(org.bukkit.entity.Player p, double amount);
    public void resetMana(org.bukkit.entity.Player p);
    public void clearMana(org.bukkit.entity.Player p);
    // --- ライフサイクル ---
    public void handleQuit(java.util.UUID uuid);  // 体力・マナ両方の状態を除去(旧の体力側クリーンアップ漏れを統一)
    public void clearAll();
    /** 最大値変化時の比率保存リスケール(旧 applyHealth 707-719 / applyMana 757-770)。
     *  ResourcePool.rescalePreservingRatio を両リソースに適用し、display.apply も行う */
    public void onMaxStatsChanged(org.bukkit.entity.Player p, CalculatedStats stats);
    /** マナ自動回復1tick分(旧 regenerateManaForOnlinePlayers 772-788行) */
    public void regenTick(java.lang.Iterable<? extends org.bukkit.entity.Player> onlinePlayers);
}
public final class VitalsListener implements org.bukkit.event.Listener {
    public VitalsListener(org.bukkit.plugin.Plugin plugin, ResourceService resources, StatsRefreshHook refresh);
    /** bootstrap の StatsRefresher を渡すための最小インターフェース */
    public interface StatsRefreshHook { void refresh(org.bukkit.entity.Player player); }
    // 旧 HealthListener + ManaListener(f1aa796)を統合移植:
    // - EntityDamageEvent/EntityRegainHealthEvent (MONITOR, ignoreCancelled=true) → 次tickで syncHealthFromBukkit
    // - PlayerDeathEvent (MONITOR) → markDead + clearMana
    // - PlayerRespawnEvent (MONITOR) → 次tickで resetHealth + resetMana + refresh.refresh(player)(旧2リスナーの重複足場を1本化)
    // - PlayerQuitEvent (MONITOR) → resources.handleQuit
    // 次tick遅延(runTask)は旧コードの意図(イベント適用後の最終値を読む)を維持し、その旨コメントを付す
}
```

内部状態: `ConcurrentMap<UUID, Vitals>`(Vitals は volatile double currentHealth / currentMana / appliedMaxMana を持つ小さな可変クラス)。未登録時のデフォルト挙動(現在値=最大値)は旧 getOrDefault 意味論を維持。

- [ ] **Step 1: 移植元を読む**(StatsManager 573-803行、HealthListener、ManaListener)
- [ ] **Step 2: 実装** → **Step 3: `mvn -q clean test` PASS 確認**
- [ ] **Step 4: コミット** — `git commit -m "resource: 体力・マナ管理をStatsManagerから分離、リスナー統合と退室クリーンアップ統一"`

---

### Task 13: fortune/application + adapter + fortune-targets.yml 全量 【model: opus】

**Files:**
- Create: `src/main/java/me/lrg/skyblock/core/fortune/application/FortuneService.java`
- Create: `src/main/java/me/lrg/skyblock/core/fortune/adapter/FortuneTargetsLoader.java`
- Create: `src/main/java/me/lrg/skyblock/core/fortune/adapter/FortuneBlockBreakListener.java`
- Create: `src/main/resources/fortune-targets.yml`(全面書き換え)

**Interfaces:**
- Consumes: Task 8 (fortune/domain), Task 10 (`StatsService`), Task 5 (`StatsType`)
- Produces:
```java
public final class FortuneService {
    public FortuneService(StatsService stats, FortuneRuleSet rules, FortuneCalculator calculator);
    /** ブロック×プレイヤー×ツールの実効フォーチュン値。
     *  旧 getMiningFortune/getFarmingFortune/getForagingFortune(f1aa796 FortuneManager 43-122行)の
     *  ステータス合成を逐語維持:
     *   - mining系(ORE/BLOCK/GEMSTONE/DWARVEN_METAL): MINING_FORTUNE + カテゴリstat + (rule.applyEnchantFortune かつ
     *     ツール適格なら VanillaFortuneTable 換算値。ツール適格 = isMiningTool かつ !hasSilkTouch — バグ5修正)
     *   - FARMING: FARMING_FORTUNE + rule.materialStat(作物別)
     *   - FORAGING: FORAGING_FORTUNE のみ
     *  ルールなし/fortuneEnabled=false は 0。結果は rules.clampFortune でクランプ */
    public double effectiveFortune(org.bukkit.entity.Player player, org.bukkit.Material blockType,
                                   org.bukkit.inventory.ItemStack tool);
    public java.util.Optional<FortuneRule> ruleFor(org.bukkit.Material material);
    public int rollDropAmount(int baseAmount, double fortune); // calculator へ委譲
    /** /stats 表示用: エンチャント換算込みの採掘フォーチュン(表示と実効の乖離バグ6修正) */
    public double displayMiningFortune(org.bukkit.entity.Player player, org.bukkit.inventory.ItemStack tool);
}
public final class FortuneTargetsLoader {
    public FortuneTargetsLoader(java.util.logging.Logger logger);
    /** fortune-targets.yml を FortuneRuleSet へ。不正 Material/category/stat は警告してスキップ(旧方針維持) */
    public FortuneRuleSet load(org.bukkit.configuration.file.FileConfiguration config);
}
public final class FortuneBlockBreakListener implements org.bukkit.event.Listener {
    public FortuneBlockBreakListener(FortuneService fortune);
    // BlockBreakEvent ハンドラ1本。制約(旧 MiningFortuneListener の Javadoc を移植):
    //  - イベントをキャンセルしない / ブロックを AIR にしない(LRGMine 互換)
    //  - クリエイティブは対象外(旧3リスナー共通)
    //  - rule が無ければ何もしない(バニラ挙動のまま)
    // 処理: rule 取得 → effectiveFortune 計算 → fortune<=0 かつエンチャ換算も0なら何もしない(旧 short-circuit)
    //  → FortuneToolUtil 相当のエンチャ剥がしツールで block.getDrops → 空なら何もしない
    //  → event.setDropItems(false) → 各ドロップ: rule.acceptsDrop なら rollDropAmount 倍化、そうでなければ原数で dropItemNaturally
    //  → vertical ルール(サトウキビ等)は旧 FarmingFortuneListener.handleVerticalCrop の「上に連なる同種ブロックを数えて
    //    まとめて計算し、上部ブロックは自然破壊に任せず自前でドロップ」ロジックを移植
}
```

- [ ] **Step 1: 移植元を精読** — `git show f1aa796:` で MiningFortuneListener(266行)/ FarmingFortuneListener(177行)/ ForagingFortuneListener(104行)/ FortuneToolUtil / FortuneTargetSettings。**3リスナーの制御フローの差分**(仕様書 §2 バグ4-6 と分析結果)を把握する

- [ ] **Step 2: fortune-targets.yml を全量作成**

3リスナーのハードコード Material を**漏れなく**ルール化する。受け入れ条件: 「旧リスナーで fortune 対象だった(Material, ドロップ)組」と「新 YAML で acceptsDrop が真になる組」が一致すること。作成後、旧リスナーの switch 文と YAML を突き合わせるチェックリストをタスク報告に含める。

書式(Task 8 の FortuneRule に対応):
```yaml
maximum-fortune: 0   # 0以下 = 無制限
targets:
  DIAMOND_ORE:
    category: ORE
    base-drop-amount: 1
    drops: [DIAMOND]
    apply-enchant-fortune: true
  STONE:
    category: BLOCK
    drops: [COBBLESTONE, STONE]
    apply-enchant-fortune: true
  WHEAT:
    category: FARMING
    stat: WHEAT_FORTUNE
    drops: [WHEAT]          # 種はフォーチュン対象外(旧 shouldApplyFortune 準拠で正確に)
  SUGAR_CANE:
    category: FARMING
    stat: SUGAR_CANE_FORTUNE
    vertical: true
  OAK_LOG:
    category: FORAGING
    drops: [OAK_LOG, STRIPPED_OAK_LOG]
  # ... 全対象を列挙
```

- [ ] **Step 3: FortuneTargetsLoader / FortuneService / FortuneBlockBreakListener を実装**(ツール適格判定 isMiningTool / hasSilkTouch は旧 FortuneToolUtil 58-72, 52-56行を fortune/adapter 内の私的ヘルパーとして移植)

- [ ] **Step 4: `mvn -q clean test` PASS 確認**
- [ ] **Step 5: コミット** — `git commit -m "fortune: YAML駆動の統合リスナーへ全面刷新(対象判定の唯一の真実源化、シルクタッチ判定バグ修正)"`

---

### Task 14: combat/adapter + economy/application+adapter 【model: sonnet】

**Files:**
- Create: `src/main/java/me/lrg/skyblock/core/combat/adapter/CombatListener.java`
- Create: `src/main/java/me/lrg/skyblock/core/economy/application/CoinService.java`
- Create: `src/main/java/me/lrg/skyblock/core/economy/adapter/CoinCommand.java`
- Create: `src/main/java/me/lrg/skyblock/core/infra/command/CommandUtil.java`

**Interfaces:**
- Consumes: Task 7 (`DamageCalculator`), Task 10 (`StatsService`), Task 11 (`PlayerSessionService`), Task 9 (`CoinMath`), Task 3 (`Messages`)
- Produces:
```java
public final class CommandUtil {  // 旧4コマンドの重複ユーティリティ集約
    public static java.util.List<String> filterStartsWith(java.util.List<String> candidates, String input);
    public static String formatNumber(double value); // 整数なら整数表記、小数なら %.2f(Locale.US。旧 format 重複の統一)
    public static java.util.Optional<org.bukkit.entity.Player> resolveOnlinePlayer(String name);
}
public final class CoinService {
    public CoinService(PlayerSessionService sessions);
    public java.util.OptionalLong getCoins(java.util.UUID uuid);       // 未ロードは empty
    public boolean addCoins(java.util.UUID uuid, long amount);          // CoinMath.add 使用
    public boolean removeCoins(java.util.UUID uuid, long amount);
    public boolean setCoins(java.util.UUID uuid, long amount);
    public boolean hasEnough(java.util.UUID uuid, long amount);
}
public final class CombatListener implements org.bukkit.event.Listener {
    public CombatListener(StatsService stats, DamageCalculator calculator, Messages messages);
    // EntityDamageByEntityEvent @EventHandler(priority = HIGH, ignoreCancelled = true)(仕様 §8-7 の意図的変更)
    // 攻撃側が Player: calculateAttack(event.getDamage(), strength, criticalChance, CRIT_DAMAGE)
    //   → event.setDamage(result.damage()); critical なら attacker に messages.get("combat.critical")
    // 防御側が Player: applyDefense で軽減(旧 PlayerCombatListener の攻守両処理を維持)
    // ステータス値は stats.calculated(uuid) から取得。未ロード時は素通し(旧挙動)
}
public final class CoinCommand implements org.bukkit.command.CommandExecutor, org.bukkit.command.TabCompleter {
    public CoinCommand(CoinService coins, Messages messages);
    // 旧 CoinCommand(f1aa796, 306行)の UX を移植。権限ノード・サブコマンド体系は同一
    // add/remove/set の3連重複は「(String verb, LongPredicate operation)」型の共通ハンドラへ統合
}
```

- [ ] **Step 1: 移植元を読む**(PlayerCombatListener / CoinCommand / CoinManager)
- [ ] **Step 2: 実装**(CoinCommand の全メッセージは Task 3 の messages.yml キーを使用。キー不足があれば messages.yml に追記し、既存文言は変えない)
- [ ] **Step 3: `mvn -q clean test` PASS 確認**
- [ ] **Step 4: コミット** — `git commit -m "combat/economy: 戦闘リスナー(優先度修正)とコイン系を移植、コマンド共通ユーティリティ追加"`

---

### Task 15: actionbar モジュール + stats/adapter 残り 【model: sonnet】

**Files:**
- Create: `src/main/java/me/lrg/skyblock/core/actionbar/application/ActionBarPreferences.java`
- Create: `src/main/java/me/lrg/skyblock/core/actionbar/application/ActionBarService.java`
- Create: `src/main/java/me/lrg/skyblock/core/actionbar/adapter/PdcActionBarPreferences.java`
- Create: `src/main/java/me/lrg/skyblock/core/actionbar/adapter/ActionBarCommand.java`
- Create: `src/main/java/me/lrg/skyblock/core/stats/adapter/PlayerAttributeApplier.java`
- Create: `src/main/java/me/lrg/skyblock/core/stats/adapter/StatsConnectionListener.java`

**Interfaces:**
- Consumes: Task 10 (`StatsService`), Task 12 (`ResourceService`), Task 3 (`Messages`), Task 5 (`StatsDefaults`, `CalculatedStats`)
- Produces:
```java
public interface ActionBarPreferences {
    boolean isEnabled(org.bukkit.entity.Player player);
    void setEnabled(org.bukkit.entity.Player player, boolean enabled);
}
public final class PdcActionBarPreferences implements ActionBarPreferences {
    public PdcActionBarPreferences(org.bukkit.plugin.Plugin plugin);
    // 旧 ActionBarSettingsManager(f1aa796)の PDC 実装を移植。NamespacedKey 文字列は旧値を維持(既存プレイヤーの設定を引き継ぐ)
}
public final class ActionBarService {
    public ActionBarService(StatsService stats, ResourceService resources,
                            ActionBarPreferences preferences, Messages messages);
    /** 旧 sendStatsActionBar(f1aa796 StatsManager 811-834行): 有効・ロード済みなら
     *  messages.format("actionbar.format", ...) で送信。丸め規則を維持:
     *  currentHealth=ceil / maxHealth=round(クランプ後) / currentMana=floor / maxMana=round */
    public boolean send(org.bukkit.entity.Player player);
    public void broadcastTick();  // 全オンラインへ send(定期タスク本体)
}
public final class ActionBarCommand implements org.bukkit.command.CommandExecutor, org.bukkit.command.TabCompleter {
    public ActionBarCommand(ActionBarPreferences preferences, ActionBarService service, Messages messages);
    // 旧 ActionBarCommand の on|off|toggle|status UX を移植。
    // 追加: sender.hasPermission("lrgskyblock.command.actionbar") チェック(仕様 §8-6。拒否文言は messages)
}
public final class PlayerAttributeApplier {  // stats/adapter
    public PlayerAttributeApplier(java.util.logging.Logger logger);
    /** 旧 applySpeed(790-803行): speed*0.001 を [0,1] クランプして GENERIC_MOVEMENT_SPEED へ */
    public void applySpeed(org.bukkit.entity.Player player, CalculatedStats stats);
}
public final class StatsConnectionListener implements org.bukkit.event.Listener {
    public StatsConnectionListener(StatsService stats);
    // PlayerJoinEvent → stats.handleJoin / PlayerQuitEvent → stats.handleQuit(旧 PlayerListener の stats 側半分)
}
```

- [ ] **Step 1: 移植元を読む**(ActionBarSettingsManager / ActionBarCommand / StatsManager 805-842行)
- [ ] **Step 2: 実装** → **Step 3: `mvn -q clean test` PASS** 
- [ ] **Step 4: コミット** — `git commit -m "actionbar/stats-adapter: アクションバーUI分離(双方向依存解消)、権限強制、属性適用の切り出し"`

---

### Task 16: stats コマンド2種 【model: opus】

**Files:**
- Create: `src/main/java/me/lrg/skyblock/core/stats/adapter/StatsCommand.java`
- Create: `src/main/java/me/lrg/skyblock/core/stats/adapter/StatsAdminCommand.java`

**Interfaces:**
- Consumes: Task 10 (`StatsService`), Task 13 (`FortuneService`), Task 14 (`CommandUtil`), Task 3 (`Messages`), Task 5 (stats/domain), bootstrap の `StatsRefresher`(Task 17 で実装。ここでは `VitalsListener.StatsRefreshHook`(Task 12)を受け取る)
- Produces:
```java
public final class StatsCommand implements org.bukkit.command.CommandExecutor, org.bukkit.command.TabCompleter {
    public StatsCommand(StatsService stats, FortuneService fortune, Messages messages,
                        VitalsListener.StatsRefreshHook refresh);
    // 旧 StatsCommand(f1aa796, 573行)の全 UX を移植:
    //  /stats [player] [all|カテゴリ名] / /stats set <player> <stat> <value>(admin)
    //  権限ノード lrgskyblock.command.stats / lrgskyblock.command.stats.admin(旧値のまま)
    // 移植時の必須修正:
    //  - 採掘フォーチュン行は fortune.displayMiningFortune を使用(バグ6修正 — 表示と実効が一致)
    //  - 「未ロード」ガード3連コピペ → 単一ヘルパー
    //  - 表示名マップ3重複 → BaseStatsType/StatsType のメタデータ+messages を単一ソースに
    //  - set 後の反映は refresh.refresh(player)(旧 applyStatsToPlayer 呼び出し相当)
}
public final class StatsAdminCommand implements org.bukkit.command.CommandExecutor, org.bukkit.command.TabCompleter {
    public StatsAdminCommand(StatsService stats, Messages messages, VitalsListener.StatsRefreshHook refresh);
    // 旧 StatsDebugCommand(391行)の /lrg stats view|set|add|reset|recalculate を移植
    //  + 新設 /lrg cache status|save(旧 StatsCacheCommand の機能。診断値は StatsService.diagnostics())
    // 権限ノードは旧値維持(lrgskyblock.command.lrg.stats / cache 側は lrgskyblock.command.stats.admin)
    // 移植時の必須修正:
    //  - 4連 switch(getValue/getCalculatedValue/getModifierValue/setValue)→ BaseStatsType.fromKey +
    //    StatsProfile.getBase / CalculatedStats.getBase / StatModifiers.getBase / StatsProfile.setBase の enum 駆動へ
    //  - 旧 loadStatsForDebug/saveStatsForDebug のデバッグ専用経路は廃止。オフラインプレイヤー対象の view/set は
    //    「ロード済みキャッシュのみ対象。未ロードなら『対象プレイヤーはオンラインではありません(キャッシュ未ロード)』系の
    //    メッセージで拒否」に単純化(仕様 §3: 実パイプライン再利用。オンライン前提の運用コマンドのため)
}
```

- [ ] **Step 1: 移植元を精読**(StatsCommand / StatsDebugCommand / StatsCacheCommand)。全サブコマンド・全表示行・タブ補完候補を列挙してから書く
- [ ] **Step 2: 実装**(全文言 messages.yml 経由。不足キーは追記、既存文言不変)
- [ ] **Step 3: `mvn -q clean test` PASS 確認**
- [ ] **Step 4: コミット** — `git commit -m "stats/adapter: /statsと/lrgコマンドを移植(enum駆動化で4連switch排除、/lrg cache統合、表示乖離修正)"`

---

### Task 17: bootstrap + リソース + 旧コード削除 + 最終検証 【model: opus】

**Files:**
- Create: `src/main/java/me/lrg/skyblock/core/bootstrap/PluginBootstrap.java`
- Create: `src/main/java/me/lrg/skyblock/core/bootstrap/StatsRefresher.java`
- Modify: `src/main/java/me/lrg/skyblock/core/LRGSkyBlockCore.java`(全面書き換え)
- Modify: `src/main/resources/plugin.yml`
- Delete: 旧パッケージ全部 — `command/` `config/` `database/` `listener/` `manager/` `model/` `repository/` `util/`(`me.lrg.skyblock.core` 直下の旧構成)

**Interfaces:**
- Consumes: これまでの全タスクの公開型
- Produces:
```java
public final class StatsRefresher implements VitalsListener.StatsRefreshHook {
    public StatsRefresher(StatsService stats, ResourceService resources,
                          PlayerAttributeApplier attributes, ActionBarService actionBar);
    /** 旧 applyStatsToPlayer(f1aa796 StatsManager 309-323行)の合成:
     *  calculated → resources.onMaxStatsChanged → attributes.applySpeed → actionBar.send */
    public void refresh(org.bukkit.entity.Player player);
}
public final class PluginBootstrap {
    public PluginBootstrap(org.bukkit.plugin.java.JavaPlugin plugin);
    public void enable();   // 検証→DB→マイグレーション→サービス→リスナー→コマンド→タスク(旧 onEnable 順序を維持)
    public void disable();  // タスク停止→shutdownMode→saveAllBlocking(stats,player)→キャッシュクリア→DB close(旧 onDisable 順序)
}
```

- [ ] **Step 1: PluginBootstrap / StatsRefresher を実装**

配線順(旧 LRGSkyBlockCore.onEnable 44-63行の順序を維持):
1. `saveDefaultConfig()` + `saveResource("messages.yml")` + `saveResource("fortune-targets.yml")`(存在しない場合)
2. `PluginSettings.load`(SettingsValidationException なら全問題を SEVERE ログ→プラグイン無効化)
3. `Database` 構築 → `SchemaMigrator.migrate()`
4. `Messages.load`(データフォルダの messages.yml。無ければ内蔵リソース)
5. `FortuneTargetsLoader.load`
6. サービス構築: PlayerSessionService → StatsService → ResourceService(+BukkitHealthDisplay)→ CoinService → FortuneService → ActionBarService(+PdcActionBarPreferences)→ DamageCalculator(RandomSource.threadLocal())
7. `StatsRefresher` 構築 → `statsService.setStatsChangedCallback(uuid -> オンラインなら refresh)`
8. リスナー登録: PlayerConnectionListener / StatsConnectionListener / VitalsListener / CombatListener / FortuneBlockBreakListener
9. コマンド登録: coins / stats / actionbar / lrg(旧 registerCommands の null ガード+警告ログ方式を維持)
10. タスク起動: actionBar(broadcastTick, 設定間隔)/ manaRegen(resources.regenTick, 20t)/ autoSave(stats.saveDirtyAsync, 6000t)— GameScheduler.repeatSync

LRGSkyBlockCore は 30 行程度(bootstrap 委譲+失敗時 disablePlugin。旧 59-62行 の方針維持)。

- [ ] **Step 2: plugin.yml を更新**

- `statscache` コマンド定義を削除(仕様 §8-8)
- `actionbar` コマンドに `permission: lrgskyblock.command.actionbar` を追加(仕様 §8-6)
- `softdepend: [PlaceholderAPI]` を削除(仕様 §8-11)
- `version: 0.5.0`。main クラス・他のコマンド/permission 定義は不変

- [ ] **Step 3: 旧コードを削除**

```bash
git rm -r src/main/java/me/lrg/skyblock/core/command src/main/java/me/lrg/skyblock/core/config \
  src/main/java/me/lrg/skyblock/core/database src/main/java/me/lrg/skyblock/core/listener \
  src/main/java/me/lrg/skyblock/core/manager src/main/java/me/lrg/skyblock/core/model \
  src/main/java/me/lrg/skyblock/core/repository src/main/java/me/lrg/skyblock/core/util
```

削除後 `grep -rn "me.lrg.skyblock.core.manager\|core.model\|core.repository\|core.listener\|core.command\|core.config\|core.database\|core.util" src/main/java` で新コードに旧参照が残っていないこと確認。

- [ ] **Step 4: フルビルド** — Run: `mvn -q clean verify` / Expected: BUILD SUCCESS(全テストPASS+shaded jar生成)

- [ ] **Step 5: コミット** — `git commit -m "bootstrap: 新アーキテクチャへ配線を切り替え、旧パッケージを削除(v0.5.0)"`

---

### Task 18: 最終検証(オーケストレーターが実施)

- [x] `mvn clean verify` フル実行(quiet なし)で警告確認(BUILD SUCCESS・54テスト通過。警告は shade の MANIFEST 重複等の無害なもののみ)
- [x] マルチエージェント・コードレビュー(10系統探索+指摘ごと3レンズ敵対的検証、37エージェント)を実施し、CONFIRMED 6件+再審1件を修正(裁定は仕様 §11 に記録)
- [x] 挙動維持チェックリスト照合(§8 全8項目、新コードとベースライン f1aa796 の逐語照合で全一致)
- [x] fortune-targets.yml とベースライン3リスナーの Material 対応表を突き合わせ(74エントリ完全一致)
- [x] messages.yml の全キーが実際に参照され、旧文言と一致することを確認(kick-load-failed の `&`→`§` 修正、/lrg stats オフライン系文言を復元)
- [x] README.md 更新(概要・ビルド方法・設定ファイル説明)

## Self-Review 結果

- スペック網羅: 仕様 §2 バグ1(T4-v2)/2(T2)/3(T2,T4)/4(T13)/5(T13)/6(T13,T16)/7(T10)/8(T10)/9(T15)/10(T1)/11(T14)/12(T1) — 全対応。§8 挙動変更 1-12 全て対応タスクあり
- 型整合: `VitalsListener.StatsRefreshHook` を T12 で定義し T16/T17 が消費、`StatsRefresher` が実装 — 一貫。`CommandUtil` は T14 定義、T16 消費 — T14 は T16 より先行
- プレースホルダ: 「あとで埋める」類なし。移植参照は全て `f1aa796` の具体ファイル・行番号
