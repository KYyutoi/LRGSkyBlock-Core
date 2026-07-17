package me.lrg.skyblock.core.combat.domain;

import me.lrg.skyblock.core.common.RandomSource;

import java.util.Objects;

/**
 * 攻撃力・防御力に基づくダメージ計算を行う純粋関数群。
 *
 * <p>旧 StatsManager の calculateAttackDamage / calculateDefenseDamage / rollCritical
 * (f1aa796 時点 325-356行, 844-847行)を Bukkit API 非依存の純粋計算として移植する。</p>
 */
public final class DamageCalculator {

    private final RandomSource random;

    /**
     * @param random クリティカル判定に用いる乱数源
     */
    public DamageCalculator(RandomSource random) {
        this.random = Objects.requireNonNull(random, "random");
    }

    /**
     * 攻撃ダメージの計算結果。
     *
     * @param damage   最終ダメージ
     * @param critical クリティカルが発動したか
     */
    public record AttackResult(double damage, boolean critical) {
    }

    /**
     * 攻撃ダメージを計算する。
     *
     * <p>旧 calculateAttackDamage(f1aa796 StatsManager 325-344行)の式:
     * damage = baseDamage * (1 + max(0,strength)/100)。
     * クリティカル発動時はさらに damage *= 1 + max(0,critDamageStat)/100 を乗じる。</p>
     *
     * @param baseDamage      基礎ダメージ
     * @param strength        力ステータス(負の値は0として扱う)
     * @param criticalChance  クリティカル発生率(%, [0,100]にクランプ)
     * @param critDamageStat  クリティカルダメージ補正ステータス(負の値は0として扱う)
     * @return 計算後のダメージとクリティカル発動有無
     */
    public AttackResult calculateAttack(double baseDamage, double strength,
                                         double criticalChance, double critDamageStat) {
        double effectiveStrength = Math.max(0.0, strength);
        double damage = baseDamage * (1.0 + (effectiveStrength / 100.0));

        boolean critical = rollCritical(criticalChance);
        if (critical) {
            double effectiveCritDamage = Math.max(0.0, critDamageStat);
            damage *= 1.0 + (effectiveCritDamage / 100.0);
        }

        return new AttackResult(damage, critical);
    }

    /**
     * 防御力による被ダメージ軽減を計算する。
     *
     * <p>旧 calculateDefenseDamage(346-356行)の式:
     * incomingDamage * (100 / (100 + max(0,defense)))。</p>
     *
     * @param incomingDamage 軽減前の被ダメージ
     * @param defense        防御力ステータス(負の値は0として扱う)
     * @return 軽減後の被ダメージ
     */
    public static double applyDefense(double incomingDamage, double defense) {
        double effectiveDefense = Math.max(0.0, defense);
        return incomingDamage * (100.0 / (100.0 + effectiveDefense));
    }

    /**
     * クリティカル判定を行う。
     *
     * <p>旧 rollCritical(844-847行)と同値:
     * random.nextPercent() &lt; clamp(criticalChance, 0, 100)。</p>
     *
     * @param criticalChance クリティカル発生率(%)
     * @return クリティカルが発動したか
     */
    private boolean rollCritical(double criticalChance) {
        double clampedChance = Math.max(0.0, Math.min(100.0, criticalChance));
        return random.nextPercent() < clampedChance;
    }
}
