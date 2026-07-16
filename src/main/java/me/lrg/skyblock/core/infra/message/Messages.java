package me.lrg.skyblock.core.infra.message;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Logger;

/**
 * messages.yml から読み込んだ、ユーザー向け文字列のカタログ。
 *
 * <p>{@link #load(FileConfiguration)} で全キーを読み込み、不変な内部Mapとして保持する。
 * {@link #get(String)} でキーから生の文字列を取得し、{@link #format(String, Map)} で
 * {name} 形式のプレースホルダを置換し、{@link #component(String, Map)} で
 * §レガシーカラーコード付き文字列を Adventure の {@link Component} に変換する。
 */
public final class Messages {

    private static final Logger LOGGER = Logger.getLogger(Messages.class.getName());

    private final Map<String, String> catalog;

    private Messages(Map<String, String> catalog) {
        this.catalog = Objects.requireNonNull(catalog, "catalog");
    }

    /**
     * FileConfiguration(messages.yml の内容)から全メッセージを読み込む。
     *
     * <p>ネストされたYAML構造の末端の値のみを対象とし、全てString化した上で
     * 不変なMapとして保持する。
     *
     * @param config 読み込み対象の設定
     * @return 読み込んだメッセージカタログ
     */
    public static Messages load(FileConfiguration config) {
        Objects.requireNonNull(config, "config");

        Map<String, String> loaded = new HashMap<>();

        for (String key : config.getKeys(true)) {
            if (config.isConfigurationSection(key)) {
                continue;
            }

            Object value = config.get(key);

            if (value == null) {
                continue;
            }

            loaded.put(key, String.valueOf(value));
        }

        return new Messages(Map.copyOf(loaded));
    }

    /**
     * キーに対応する文字列を取得する。
     *
     * <p>キーが未定義の場合は "!key!" を返し、起動後に気付けるよう警告ログを出力する。
     *
     * @param key メッセージキー
     * @return キーに対応する文字列、未定義なら "!key!"
     */
    public String get(String key) {
        Objects.requireNonNull(key, "key");

        String value = catalog.get(key);

        if (value == null) {
            LOGGER.warning("メッセージキーが未定義です: " + key);
            return "!" + key + "!";
        }

        return value;
    }

    /**
     * キーに対応する文字列の {name} 形式のプレースホルダを置換する。
     *
     * <p>値は {@link String#valueOf(Object)} で文字列化する。プレースホルダに対応する
     * 値が渡されなかった場合、そのプレースホルダは置換されずそのまま残る。
     *
     * @param key          メッセージキー
     * @param placeholders プレースホルダ名と置換値の対応
     * @return プレースホルダ置換後の文字列
     */
    public String format(String key, Map<String, ?> placeholders) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(placeholders, "placeholders");

        String template = get(key);

        for (Map.Entry<String, ?> entry : placeholders.entrySet()) {
            String placeholder = "{" + entry.getKey() + "}";
            String replacement = String.valueOf(entry.getValue());
            template = template.replace(placeholder, replacement);
        }

        return template;
    }

    /**
     * プレースホルダ置換後の文字列を、§レガシーカラーコードを解釈した
     * Adventure の {@link Component} に変換する。
     *
     * @param key          メッセージキー
     * @param placeholders プレースホルダ名と置換値の対応
     * @return 変換後のComponent
     */
    public Component component(String key, Map<String, ?> placeholders) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(placeholders, "placeholders");

        return LegacyComponentSerializer.legacySection().deserialize(format(key, placeholders));
    }
}
