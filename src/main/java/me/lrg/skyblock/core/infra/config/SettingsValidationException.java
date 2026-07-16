package me.lrg.skyblock.core.infra.config;

import java.util.List;
import java.util.Objects;

/**
 * 設定値の検証に失敗した際にスローされる例外。
 *
 * <p>検証で見つかった全ての問題を {@link #problems()} で一括して取得できる。
 * 一件目で即座に例外を投げず、全項目を検証し終えてからまとめて通知する設計とする。
 */
public class SettingsValidationException extends RuntimeException {

    private final List<String> problems;

    /**
     * 検証で見つかった問題一覧から例外を生成する。
     *
     * @param problems 検証で見つかった問題のメッセージ一覧(1件以上)
     */
    public SettingsValidationException(List<String> problems) {
        super(String.join(" / ", Objects.requireNonNull(problems, "problems")));
        this.problems = List.copyOf(problems);
    }

    /**
     * 検証で見つかった問題一覧を返す。
     *
     * @return 変更不可な問題メッセージのリスト
     */
    public List<String> problems() {
        return problems;
    }
}
