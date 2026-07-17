package me.lrg.skyblock.core.resource.domain;

/**
 * 体力・マナなど「最大値と現在値を持つリソース」に共通する純粋計算をまとめたクラス。
 *
 * <p>旧 StatsManager の applyHealth / applyMana に重複していた
 * 「最大値変更時に現在値の比率を保存してリスケールする」ロジックを一箇所に集約する。</p>
 */
public final class ResourcePool {

    private ResourcePool() {
    }

    /**
     * 値を [min, max] の範囲に収める。
     *
     * @param value 対象値
     * @param min   下限
     * @param max   上限
     * @return クランプ後の値
     */
    public static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * 最大値の変更前後で現在値の比率(現在値 / 最大値)を保存したままリスケールする。
     *
     * <p>旧最大値が0以下の場合は比率を1として扱う(=新最大値をそのまま現在値とする)。</p>
     *
     * @param oldMax     変更前の最大値
     * @param oldCurrent 変更前の現在値
     * @param newMax     変更後の最大値
     * @return 比率を保存した変更後の現在値(0 以上 newMax 以下にクランプ済み)
     */
    public static double rescalePreservingRatio(double oldMax, double oldCurrent, double newMax) {
        double ratio = oldMax <= 0.0 ? 1.0 : clamp(oldCurrent / oldMax, 0.0, 1.0);
        return clamp(newMax * ratio, 0.0, newMax);
    }
}
