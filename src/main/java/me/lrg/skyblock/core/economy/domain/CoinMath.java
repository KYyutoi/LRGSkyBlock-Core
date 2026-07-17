package me.lrg.skyblock.core.economy.domain;

import java.util.OptionalLong;

/**
 * Coins(残高)の加算・減算に伴う防御的検査を純粋関数化したクラス。
 *
 * <p>旧 CoinManager(addCoins / removeCoins)に散らばっていた
 * 「負数拒否」「オーバーフロー検査」「残高不足検査」を一箇所に集約する。</p>
 */
public final class CoinMath {

    private CoinMath() {
    }

    /**
     * 現在値に加算する。
     *
     * <p>加算量が負数、または加算によって {@code long} がオーバーフローする場合は空を返す。</p>
     *
     * @param current 現在値
     * @param amount  加算量
     * @return 加算後の値。不正な場合は空
     */
    public static OptionalLong add(long current, long amount) {
        if (amount < 0L) {
            return OptionalLong.empty();
        }

        if (Long.MAX_VALUE - current < amount) {
            return OptionalLong.empty();
        }

        return OptionalLong.of(current + amount);
    }

    /**
     * 現在値から減算する。
     *
     * <p>減算量が負数、または現在値が減算量に満たない(残高不足)場合は空を返す。</p>
     *
     * @param current 現在値
     * @param amount  減算量
     * @return 減算後の値。不正な場合は空
     */
    public static OptionalLong subtract(long current, long amount) {
        if (amount < 0L) {
            return OptionalLong.empty();
        }

        if (current < amount) {
            return OptionalLong.empty();
        }

        return OptionalLong.of(current - amount);
    }

    /**
     * 残高として有効な値かどうかを判定する。
     *
     * @param value 検査対象の値
     * @return 0以上ならtrue
     */
    public static boolean isValidBalance(long value) {
        return value >= 0L;
    }
}
