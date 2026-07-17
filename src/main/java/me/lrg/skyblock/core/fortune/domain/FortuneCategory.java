package me.lrg.skyblock.core.fortune.domain;

import me.lrg.skyblock.core.stats.domain.StatsType;

import java.util.Locale;
import java.util.Optional;

/**
 * Fortune 対象ブロックのカテゴリ。
 *
 * <p>各カテゴリはそのカテゴリ標準のフォーチュン {@link StatsType} を持ち、
 * 採掘系(Mining Fortune とバニラエンチャ換算が加算される)かどうかを判別できる。
 * 旧 {@code me.lrg.skyblock.core.model.FortuneCategory}(f1aa796)を Bukkit API 非依存で移植する。</p>
 */
public enum FortuneCategory {

    ORE(StatsType.ORE_FORTUNE, true),
    BLOCK(StatsType.BLOCK_FORTUNE, true),
    GEMSTONE(StatsType.GEMSTONE_FORTUNE, true),
    DWARVEN_METAL(StatsType.DWARVEN_METAL_FORTUNE, true),
    FARMING(StatsType.FARMING_FORTUNE, false),
    FORAGING(StatsType.FORAGING_FORTUNE, false);

    private final StatsType categoryStat;
    private final boolean miningFamily;

    FortuneCategory(StatsType categoryStat, boolean miningFamily) {
        this.categoryStat = categoryStat;
        this.miningFamily = miningFamily;
    }

    /**
     * 文字列からカテゴリを寛容にパースする。
     *
     * <p>旧 {@code FortuneCategory.fromString}(f1aa796 model 版)と同じ挙動:
     * null または空白のみは {@link Optional#empty()}、前後の空白を除去し
     * {@link Locale#ROOT} で大文字化して照合、未知の値は {@link Optional#empty()} を返す。</p>
     *
     * @param value パース対象の文字列(null 可)
     * @return 対応するカテゴリ。該当なしは空
     */
    public static Optional<FortuneCategory> fromString(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }

        try {
            return Optional.of(valueOf(value.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    /**
     * カテゴリ標準のフォーチュン {@link StatsType} を返す。
     *
     * <p>ORE→ORE_FORTUNE, BLOCK→BLOCK_FORTUNE, GEMSTONE→GEMSTONE_FORTUNE,
     * DWARVEN_METAL→DWARVEN_METAL_FORTUNE, FARMING→FARMING_FORTUNE, FORAGING→FORAGING_FORTUNE。</p>
     *
     * @return このカテゴリに対応する {@link StatsType}
     */
    public StatsType categoryStat() {
        return categoryStat;
    }

    /**
     * 採掘系カテゴリ(Mining Fortune とバニラエンチャ換算が加算される)かどうか。
     *
     * <p>ORE / BLOCK / GEMSTONE / DWARVEN_METAL のみ {@code true}。</p>
     *
     * @return 採掘系なら {@code true}
     */
    public boolean isMiningFamily() {
        return miningFamily;
    }
}
