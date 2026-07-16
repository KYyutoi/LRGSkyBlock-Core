package me.lrg.skyblock.core.stats.domain;

/**
 * プレイヤーごとのステータス読み込み状態。
 */
public enum StatsLoadState {
    NOT_LOADED,
    LOADING,
    LOADED,
    FAILED
}
