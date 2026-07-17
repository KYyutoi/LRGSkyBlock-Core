package me.lrg.skyblock.core.actionbar.application;

import me.lrg.skyblock.core.infra.message.Messages;
import me.lrg.skyblock.core.resource.application.ResourceService;
import me.lrg.skyblock.core.resource.domain.ResourcePool;
import me.lrg.skyblock.core.stats.application.StatsService;
import me.lrg.skyblock.core.stats.domain.CalculatedStats;
import me.lrg.skyblock.core.stats.domain.StatsDefaults;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Health・ManaのActionBar表示を組み立てて送るアプリケーションサービス。
 *
 * <p>旧 {@code StatsManager#sendStatsActionBar}(f1aa796 811-834行)と
 * {@code StatsManager#sendActionBarToOnlinePlayers}(805-809行)を切り出す。旧実装は
 * {@code StatsManager} と {@code ActionBarSettingsManager} が互いを直接参照する
 * 双方向依存になっていたが、本サービスは {@link StatsService}(ステータス計算)・
 * {@link ResourceService}(現在体力・現在マナ)・{@link ActionBarPreferences}(表示設定)を
 * それぞれ一方向に参照するだけの構成に整理する。</p>
 */
public final class ActionBarService {

    private final StatsService stats;
    private final ResourceService resources;
    private final ActionBarPreferences preferences;
    private final Messages messages;

    /**
     * @param stats       ステータス計算・キャッシュを保持するサービス
     * @param resources   現在体力・現在マナを保持するサービス
     * @param preferences プレイヤーごとのActionBar表示設定
     * @param messages    ユーザー向け文字列カタログ
     */
    public ActionBarService(
            StatsService stats,
            ResourceService resources,
            ActionBarPreferences preferences,
            Messages messages
    ) {
        this.stats = Objects.requireNonNull(stats, "stats");
        this.resources = Objects.requireNonNull(resources, "resources");
        this.preferences = Objects.requireNonNull(preferences, "preferences");
        this.messages = Objects.requireNonNull(messages, "messages");
    }

    /**
     * 指定プレイヤーへHealth・ManaのActionBarを送信する(旧 {@code sendStatsActionBar} 相当)。
     *
     * <p>オフライン、表示設定が無効、またはステータス未ロードのいずれかであれば何もせず
     * false を返す。丸め規則は旧実装を厳密に維持する:
     * 現在体力={@link Math#ceil(double)} / 最大体力=クランプ後 {@link Math#round(double)} /
     * 現在マナ={@link Math#floor(double)} / 最大マナ=クランプ後 {@link Math#round(double)}。</p>
     *
     * @param player 対象プレイヤー
     * @return 送信できた場合 true
     */
    public boolean send(Player player) {
        Objects.requireNonNull(player, "player");

        if (!player.isOnline() || !preferences.isEnabled(player)) {
            return false;
        }

        Optional<CalculatedStats> calculatedStatsOptional = stats.calculated(player.getUniqueId());
        if (calculatedStatsOptional.isEmpty()) {
            return false;
        }

        CalculatedStats statsData = calculatedStatsOptional.get();

        int displayedCurrentHealth = (int) Math.ceil(resources.currentHealth(player));
        int displayedMaxHealth = (int) Math.round(
                ResourcePool.clamp(statsData.getHealth(), StatsDefaults.MIN_HEALTH, StatsDefaults.MAX_HEALTH));
        int displayedCurrentMana = (int) Math.floor(resources.currentMana(player));
        int displayedMaxMana = (int) Math.round(
                ResourcePool.clamp(statsData.getMana(), StatsDefaults.MIN_MANA, StatsDefaults.MAX_MANA));

        Component component = messages.component("actionbar.format", Map.of(
                "current_health", displayedCurrentHealth,
                "max_health", displayedMaxHealth,
                "current_mana", displayedCurrentMana,
                "max_mana", displayedMaxMana
        ));

        player.sendActionBar(component);
        return true;
    }

    /**
     * 全オンラインプレイヤーへ {@link #send(Player)} を送る(旧
     * {@code sendActionBarToOnlinePlayers} 相当。定期タスク本体)。
     */
    public void broadcastTick() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            send(player);
        }
    }
}
