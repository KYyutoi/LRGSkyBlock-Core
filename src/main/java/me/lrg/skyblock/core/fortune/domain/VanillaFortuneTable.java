package me.lrg.skyblock.core.fortune.domain;

/**
 * バニラの幸運エンチャントレベルを Mining Fortune 値へ換算するテーブル。
 *
 * <p>旧 {@code me.lrg.skyblock.core.util.FortuneToolUtil.getMiningFortuneFromEnchant}
 * (f1aa796)の Hypixel 風換算値を、道具依存を除いた純粋関数として移植する。</p>
 */
public final class VanillaFortuneTable {

    private static final double FORTUNE_AFTER_LEVEL_FOUR = 15.0;

    private VanillaFortuneTable() {
    }

    /**
     * 幸運エンチャントレベルを Mining Fortune 値へ換算する。
     *
     * <p>0 以下→0、1→10、2→20、3→30、4→45、5 以降は 1 レベルごとに +15
     * (すなわち {@code n>4} で {@code 45 + (n-4)*15})。f1aa796 の FortuneToolUtil と同値。</p>
     *
     * @param enchantLevel 幸運エンチャントレベル
     * @return 換算後の Mining Fortune 値
     */
    public static double miningFortuneFor(int enchantLevel) {
        if (enchantLevel <= 0) {
            return 0.0;
        }

        return switch (enchantLevel) {
            case 1 -> 10.0;
            case 2 -> 20.0;
            case 3 -> 30.0;
            case 4 -> 45.0;
            default -> 45.0 + ((enchantLevel - 4) * FORTUNE_AFTER_LEVEL_FOUR);
        };
    }
}
