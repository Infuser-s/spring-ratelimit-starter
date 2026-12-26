package in.infusers.library.ratelimit.core;

import java.util.regex.Pattern;

/**
 * Reduces the spellings of one request path to a single form before it is compared with a rule.
 * {@code getRequestURI()} returns the path as the caller sent it, while the application routes on the
 * decoded path, so without this {@code /reset%2Dpassword} reaches {@code /reset-password} and misses its rule.
 *
 * <p>Path parameters ({@code ;name=value}) are removed, repeated slashes collapsed, and percent escapes
 * decoded only for letters, digits and {@code - . _ ~ @ +}. Every other escape stays as sent: decoding it
 * could move a segment boundary or put line breaks and markup into logs and alerts.
 */
public final class PathCanonicalizer {

    private static final Pattern PATH_PARAMETERS = Pattern.compile(";[^/]*");
    private static final Pattern REPEATED_SLASHES = Pattern.compile("/{2,}");
    private static final Pattern PERCENT_ESCAPE = Pattern.compile("%([0-9a-fA-F]{2})");
    private static final String DECODABLE_PUNCTUATION = "-._~@+";

    private PathCanonicalizer() {
    }

    public static String canonicalize(String path) {
        if (path == null) {
            return "";
        }
        String withoutParameters = PATH_PARAMETERS.matcher(path).replaceAll("");
        String decoded = PERCENT_ESCAPE.matcher(withoutParameters).replaceAll(escape -> {
            char character = (char) Integer.parseInt(escape.group(1), 16);
            return isDecodable(character) ? String.valueOf(character) : escape.group();
        });
        return REPEATED_SLASHES.matcher(decoded).replaceAll("/");
    }

    private static boolean isDecodable(char character) {
        return (character < 128 && Character.isLetterOrDigit(character))
                || DECODABLE_PUNCTUATION.indexOf(character) >= 0;
    }
}
