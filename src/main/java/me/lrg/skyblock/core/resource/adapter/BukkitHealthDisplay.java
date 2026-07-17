package me.lrg.skyblock.core.resource.adapter;

import me.lrg.skyblock.core.resource.application.HealthDisplay;
import me.lrg.skyblock.core.resource.domain.ResourcePool;
import me.lrg.skyblock.core.stats.domain.StatsDefaults;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;

import java.util.Objects;
import java.util.logging.Logger;

/**
 * {@link HealthDisplay} のBukkit実装。論理体力をBukkitの
 * {@code GENERIC_MAX_HEALTH} 属性・実体力値へ書き込む。
 *
 * <p>旧 {@code StatsManager#applyVisualHealth}(f1aa796 737-755行)を逐語移植する。
 * 論理最大体力は {@link StatsDefaults#MAX_HEALTH}(10000)まで大きくなり得るが、
 * Bukkitのハートバー表示はそのままでは破綻するため、{@link StatsDefaults#MAX_VISUAL_HEALTH}
 * (=40)を上限に圧縮した「視覚上の体力」を実体力属性へ設定する。</p>
 */
public final class BukkitHealthDisplay implements HealthDisplay {

    private final Logger logger;

    /**
     * @param logger ログ出力先
     */
    public BukkitHealthDisplay(Logger logger) {
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * 論理体力を視覚上限({@link StatsDefaults#MAX_VISUAL_HEALTH})以内に圧縮し、
     * {@code GENERIC_MAX_HEALTH} のベース値と実体力へ反映する。
     *
     * <p>比率がゼロ以下になった場合、生存中のプレイヤーは最低でも 0.5 の実体力を維持する
     * (体力0のまま生存扱いになる表示崩れを防ぐため。旧実装の挙動を維持)。</p>
     *
     * @param player        対象プレイヤー
     * @param currentHealth 論理的な現在体力
     * @param maxHealth     論理的な最大体力
     */
    @Override
    public void apply(Player player, double currentHealth, double maxHealth) {
        Objects.requireNonNull(player, "player");

        AttributeInstance maxHealthAttribute = player.getAttribute(Attribute.GENERIC_MAX_HEALTH);
        if (maxHealthAttribute == null) {
            logger.warning("GENERIC_MAX_HEALTH が取得できませんでした。player=" + player.getName());
            return;
        }

        double visualMaxHealth = Math.min(maxHealth, StatsDefaults.MAX_VISUAL_HEALTH);
        maxHealthAttribute.setBaseValue(visualMaxHealth);

        double ratio = maxHealth <= 0.0 ? 0.0 : ResourcePool.clamp(currentHealth / maxHealth, 0.0, 1.0);
        double visualCurrentHealth = visualMaxHealth * ratio;

        if (visualCurrentHealth <= 0.0 && !player.isDead()) {
            visualCurrentHealth = Math.min(0.5, visualMaxHealth);
        }

        player.setHealth(ResourcePool.clamp(visualCurrentHealth, 0.0, visualMaxHealth));
    }
}
