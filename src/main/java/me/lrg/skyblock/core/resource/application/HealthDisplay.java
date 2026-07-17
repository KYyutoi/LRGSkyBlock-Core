package me.lrg.skyblock.core.resource.application;

import org.bukkit.entity.Player;

/**
 * 論理的な体力値をプレイヤーの見た目(Bukkitの体力バー・属性)へ反映するためのポート。
 *
 * <p>実装はBukkit APIへの実際の書き込みを担うadapter層({@code BukkitHealthDisplay})に置く。
 * {@link ResourceService} はこのインターフェースを通じてのみ見た目を更新し、Bukkitの属性APIへ
 * 直接依存しない(体力値の変更ロジックと見た目反映の分離)。</p>
 */
public interface HealthDisplay {

    /**
     * 論理的な現在体力・最大体力を、プレイヤーの見た目の体力表現へ反映する。
     *
     * @param player        対象プレイヤー
     * @param currentHealth 論理的な現在体力
     * @param maxHealth     論理的な最大体力
     */
    void apply(Player player, double currentHealth, double maxHealth);
}
