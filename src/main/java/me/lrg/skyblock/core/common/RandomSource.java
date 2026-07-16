package me.lrg.skyblock.core.common;

import java.util.concurrent.ThreadLocalRandom;

/**
 * 乱数生成の抽象。combat/fortune 両 domain が使う乱数抽象。
 *
 * <p>domain 層はこのインターフェースにのみ依存し、
 * 具体的な乱数実装({@link ThreadLocalRandom} 等)には直接依存しない。
 */
@FunctionalInterface
public interface RandomSource {

    /**
     * [0.0, 100.0) の一様乱数を返す。
     *
     * @return 0.0 以上100.0未満の一様乱数
     */
    double nextPercent();

    /**
     * {@link ThreadLocalRandom} を用いた標準実装を返す。
     *
     * @return スレッドローカル乱数に基づく {@link RandomSource}
     */
    static RandomSource threadLocal() {
        return () -> ThreadLocalRandom.current().nextDouble(100.0);
    }
}
