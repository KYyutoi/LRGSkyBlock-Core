package me.lrg.skyblock.core.stats.adapter;

import me.lrg.skyblock.core.stats.domain.CalculatedStats;
import me.lrg.skyblock.core.stats.domain.StatsDefaults;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;

import java.util.Objects;
import java.util.logging.Logger;

/**
 * 計算後のステータスをBukkitのAttributeへ反映するアダプタ。
 *
 * <p>旧 {@code StatsManager#applySpeed}(f1aa796 790-803行)を逐語移植する。
 * {@code Speed} ステータスを {@link Attribute#GENERIC_MOVEMENT_SPEED} のベース値へ変換して
 * 適用する部分だけを切り出したもので、体力・マナの見た目反映は
 * {@link me.lrg.skyblock.core.resource.application.HealthDisplay}(Task 12)の責務。</p>
 */
public final class PlayerAttributeApplier {

    private final Logger logger;

    /**
     * @param logger ログ出力先
     */
    public PlayerAttributeApplier(Logger logger) {
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Speedステータスを {@link Attribute#GENERIC_MOVEMENT_SPEED} へ反映する(旧
     * {@code applySpeed} 相当)。{@code speed * }{@link StatsDefaults#SPEED_TO_MOVEMENT_SPEED_RATE}
     * を {@link StatsDefaults#MIN_MOVEMENT_SPEED}〜{@link StatsDefaults#MAX_MOVEMENT_SPEED}
     * へクランプしてベース値に設定する。
     *
     * @param player 対象プレイヤー
     * @param stats  適用元の最終ステータス
     */
    public void applySpeed(Player player, CalculatedStats stats) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(stats, "stats");

        AttributeInstance movementSpeedAttribute = player.getAttribute(Attribute.GENERIC_MOVEMENT_SPEED);
        if (movementSpeedAttribute == null) {
            logger.warning("GENERIC_MOVEMENT_SPEED が取得できませんでした。player=" + player.getName());
            return;
        }

        double rawMovementSpeed = stats.getSpeed() * StatsDefaults.SPEED_TO_MOVEMENT_SPEED_RATE;
        double movementSpeed = Math.max(
                StatsDefaults.MIN_MOVEMENT_SPEED,
                Math.min(StatsDefaults.MAX_MOVEMENT_SPEED, rawMovementSpeed)
        );
        movementSpeedAttribute.setBaseValue(movementSpeed);
    }
}
