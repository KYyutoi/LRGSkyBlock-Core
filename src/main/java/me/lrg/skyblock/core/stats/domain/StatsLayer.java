package me.lrg.skyblock.core.stats.domain;

/**
 * ステータス補正のレイヤー。
 *
 * <p>装備・スキル・ペット・アクセサリー・一時効果ごとに補正を分けて管理し、
 * ベースステータスへ合算する。</p>
 */
public enum StatsLayer {

    EQUIPMENT,
    SKILL,
    PET,
    ACCESSORY,
    TEMPORARY
}
