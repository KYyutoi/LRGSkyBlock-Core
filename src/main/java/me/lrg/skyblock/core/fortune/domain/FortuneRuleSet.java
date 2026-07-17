package me.lrg.skyblock.core.fortune.domain;

import org.bukkit.Material;

import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * ブロックごとの {@link FortuneRule} 一式と、フォーチュン値の上限を保持する不変コレクション。
 *
 * <p>旧 {@code me.lrg.skyblock.core.config.FortuneTargetSettings}(f1aa796)の
 * ルール保持・検索・クランプ処理を Bukkit API 非依存で移植する。
 * YAML の読み込みは application 層(Task 13)が担う。</p>
 */
public final class FortuneRuleSet {

    private final Map<Material, FortuneRule> rules;
    private final double maximumFortune;

    /**
     * @param rules          ブロック {@link Material} からルールへの対応表(不変コピーされる)
     * @param maximumFortune フォーチュン値の上限。0 以下は無制限(旧挙動)として扱う
     */
    public FortuneRuleSet(Map<Material, FortuneRule> rules, double maximumFortune) {
        this.rules = Map.copyOf(Objects.requireNonNull(rules, "rules"));
        this.maximumFortune = maximumFortune <= 0.0 ? Double.MAX_VALUE : maximumFortune;
    }

    /**
     * 指定ブロックに対応するルールを返す。
     *
     * @param material 対象ブロックの {@link Material}
     * @return 対応するルール。なければ空
     */
    public Optional<FortuneRule> ruleFor(Material material) {
        Objects.requireNonNull(material, "material");
        return Optional.ofNullable(rules.get(material));
    }

    /**
     * フォーチュン値を有効範囲へクランプする。
     *
     * <p>旧 {@code FortuneTargetSettings.clampFortune} と同値で {@code [0, maximumFortune]} に収める。
     * 上限 {@code maximumFortune} が 0 以下のときは無制限(旧挙動)として下限 0 のみ適用する。</p>
     *
     * @param value クランプ対象のフォーチュン値
     * @return {@code [0, maximumFortune]} に収めた値
     */
    public double clampFortune(double value) {
        return Math.max(0.0, Math.min(value, maximumFortune));
    }

    /**
     * 保持している全ルールを返す。
     *
     * @return 全 {@link FortuneRule} のコレクション
     */
    public Collection<FortuneRule> all() {
        return rules.values();
    }
}
