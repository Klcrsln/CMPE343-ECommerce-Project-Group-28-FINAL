package util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Reads the keys of outside services. They come from an environment variable or from the file {@code .env},
 * which is never uploaded.
 */
public final class EnvFile {

    private EnvFile() {
    }

    /**
     * Looks up a key.
     *
     * @param name name of the key, for example {@code GEMINI_API_KEY}
     * @return its value, or an empty text if it has not been set up on this computer
     */
    public static String read(String name) {
        String value = System.getenv(name);
        Path file = Path.of(".env");
        if (value == null && Files.exists(file)) {
            try {
                for (String line : Files.readAllLines(file)) {
                    if (line.startsWith(name + "=")) value = line.substring(line.indexOf('=') + 1);
                }
            } catch (IOException e) {
                return "";
            }
        }
        return value == null ? "" : value.replace("\"", "").trim();
    }
}
