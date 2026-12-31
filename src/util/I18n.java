package util;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.PropertyResourceBundle;
import java.util.ResourceBundle;

/**
 * Turkish / English texts, read from {@code GroupFxml/messages_*.properties}.
 * FXML files reach the same texts with the {@code %key} syntax.
 */
public final class I18n {

    private static boolean turkish = true;
    private static ResourceBundle bundle = load();

    private I18n() {
    }

    private static ResourceBundle load() {
        String file = turkish ? "messages_tr.properties" : "messages_en.properties";
        try (var reader = Files.newBufferedReader(Paths.get("GroupFxml", file), StandardCharsets.UTF_8)) {
            return new PropertyResourceBundle(reader);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** @return texts of the active language, handed to every FXMLLoader */
    public static ResourceBundle bundle() {
        return bundle;
    }

    /** @return true if Turkish is active */
    public static boolean isTurkish() {
        return turkish;
    }

    /** Switches between Turkish and English. */
    public static void toggle() {
        turkish = !turkish;
        bundle = load();
    }

    /**
     * Looks up a text and fills its {@code %s} placeholders.
     *
     * @param key  message key
     * @param args placeholder values
     * @return localized text, or the key itself if it is missing
     */
    public static String t(String key, Object... args) {
        if (!bundle.containsKey(key)) return key;
        String text = bundle.getString(key);
        return args.length == 0 ? text : String.format(text, args);
    }

    /**
     * Translates a main category while the database keeps its English name.
     *
     * @param mainCategory category name in the database, or {@code ALL}
     * @return localized category name
     */
    public static String category(String mainCategory) {
        return t("cat." + mainCategory.replace(" ", ""));
    }

    /**
     * Translates a subcategory, whose Turkish name is stored in the database.
     *
     * @param categoryId  subcategory ID
     * @param turkishName name in the database, used if there is no translation
     * @return localized subcategory name
     */
    public static String subcategory(int categoryId, String turkishName) {
        String key = "sub." + categoryId;
        return bundle.containsKey(key) ? bundle.getString(key) : turkishName;
    }

    /**
     * Chooses between the two languages of a text that was entered by a user.
     *
     * @param turkishText text that always exists
     * @param englishText translation, may be missing
     * @return text of the active language, or the Turkish one if there is no translation
     */
    public static String pick(String turkishText, String englishText) {
        return turkish || englishText == null || englishText.isBlank() ? turkishText : englishText;
    }
}
