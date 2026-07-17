package me.lrg.skyblock.core.fortune.domain;

import me.lrg.skyblock.core.common.RandomSource;

import java.util.Objects;

/**
 * フォーチュン値に基づくドロップ個数計算を行う純粋関数。
 *
 * <p>旧 {@code me.lrg.skyblock.core.manager.FortuneManager.calculateDropAmount}
 * (f1aa796 24-41行)を Bukkit API 非依存で移植する。フォーチュン値の上限クランプは
 * 呼び出し側({@link FortuneRuleSet#clampFortune})の責務とし、本クラスは受け取った値をそのまま用いる。</p>
 */
public final class FortuneCalculator {

    private final RandomSource random;

    /**
     * @param random 端数分のボーナス判定に用いる乱数源
     */
    public FortuneCalculator(RandomSource random) {
        this.random = Objects.requireNonNull(random, "random");
    }

    /**
     * フォーチュン値からドロップ個数を計算する。
     *
     * <p>旧 calculateDropAmount(f1aa796 FortuneManager 24-41行)を逐語移植:
     * {@code baseAmount <= 0} は 0。100 ごとの整数部
     * {@code guaranteed = floor(fortune/100)} を確定ボーナスとし
     * {@code result = baseAmount * (1 + guaranteed)}。さらに端数 {@code fortune % 100}(%) を
     * ベース個数ぶん抽選し、当たるごとに 1 加算する。</p>
     *
     * @param baseAmount 基礎ドロップ個数
     * @param fortune    フォーチュン値(クランプ済みを想定)
     * @return 計算後のドロップ個数
     */
    public int calculateDropAmount(int baseAmount, double fortune) {
        if (baseAmount <= 0) {
            return 0;
        }

        int guaranteedExtraDrops = (int) Math.floor(fortune / 100.0);
        double bonusChance = fortune % 100.0;
        int result = baseAmount * (1 + guaranteedExtraDrops);

        for (int i = 0; i < baseAmount; i++) {
            if (rollChance(bonusChance)) {
                result++;
            }
        }

        return result;
    }

    /**
     * ボーナスドロップの抽選を行う。
     *
     * <p>旧 FortuneManager.rollChance(f1aa796)と同値:
     * {@code random.nextPercent() < clamp(chancePercent, 0, 100)}。</p>
     *
     * @param chancePercent 当選確率(%)
     * @return 当選したか
     */
    private boolean rollChance(double chancePercent) {
        double clampedChance = Math.max(0.0, Math.min(chancePercent, 100.0));
        return random.nextPercent() < clampedChance;
    }
}
