package me.lrg.skyblock.core.fortune.domain;

import me.lrg.skyblock.core.stats.domain.StatsType;
import org.bukkit.Material;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 単一ブロックに対する Fortune 適用ルール。
 *
 * <p>旧 {@code me.lrg.skyblock.core.model.FortuneTargetRule}(f1aa796)を
 * Bukkit の値型 {@link Material} のみ用いる不変レコードとして移植する。</p>
 *
 * @param material           対象ブロックの {@link Material}
 * @param category           所属する {@link FortuneCategory}
 * @param materialStat       この Material 固有のフォーチュン {@link StatsType}(なければ空)
 * @param baseDropAmount     Fortune 計算に用いる基礎ドロップ個数
 * @param allowedDrops       Fortune を適用してよいドロップ {@link Material} の集合(空なら material 自身のみ)
 * @param vertical           縦方向(上下)のブロックも対象に含めるか
 * @param applyEnchantFortune バニラの幸運エンチャント換算を加算するか
 * @param fortuneEnabled     このルールで Fortune を有効にするか
 */
public record FortuneRule(Material material, FortuneCategory category,
                          Optional<StatsType> materialStat, int baseDropAmount,
                          Set<Material> allowedDrops,
                          boolean vertical, boolean applyEnchantFortune, boolean fortuneEnabled) {

    /**
     * 各参照フィールドの非 null 検査と {@code allowedDrops} の不変コピーを行う。
     */
    public FortuneRule {
        Objects.requireNonNull(material, "material");
        Objects.requireNonNull(category, "category");
        Objects.requireNonNull(materialStat, "materialStat");
        allowedDrops = Set.copyOf(Objects.requireNonNull(allowedDrops, "allowedDrops"));
    }

    /**
     * 指定ドロップに Fortune を適用してよいか判定する。
     *
     * <p>{@code allowedDrops} が空の場合はこのルールの {@link #material} 自身と
     * 一致するときのみ許可し、空でない場合はその集合に含まれるときのみ許可する。</p>
     *
     * @param dropType 判定対象のドロップ {@link Material}
     * @return Fortune を適用してよいなら {@code true}
     */
    public boolean acceptsDrop(Material dropType) {
        Objects.requireNonNull(dropType, "dropType");
        return allowedDrops.isEmpty()
                ? dropType == material
                : allowedDrops.contains(dropType);
    }
}
