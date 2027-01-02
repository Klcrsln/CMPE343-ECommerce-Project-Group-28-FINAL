package util;

import java.util.Locale;

/**
 * Turkish-aware live fuzzy search matcher using diacritic normalization and Levenshtein edit distance
 * so products filter as the user types while tolerating small typos.
 */
public final class FuzzySearch {

    private FuzzySearch() {
    }

    /**
     * Normalizes Turkish and ASCII text to lowercase base Latin characters for typo-tolerant comparison.
     *
     * @param text raw text
     * @return folded text
     */
    public static String fold(String text) {
        if (text == null) return "";
        String lower = text.toLowerCase(new Locale("tr", "TR"));
        StringBuilder sb = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            switch (c) {
                case 'ç': sb.append('c'); break;
                case 'ğ': sb.append('g'); break;
                case 'ı': sb.append('i'); break;
                case 'i': sb.append('i'); break;
                case 'ö': sb.append('o'); break;
                case 'ş': sb.append('s'); break;
                case 'ü': sb.append('u'); break;
                default: sb.append(c);
            }
        }
        return sb.toString().trim();
    }

    /**
     * Scores how well a query matches a candidate text. Returns {@code > 0} on match (exact, substring,
     * prefix, two swapped letters, or typo within Levenshtein distance 1-2), or {@code 0} when unrelated.
     *
     * @param query live search query
     * @param candidate product name/category/description
     * @return match score (0 = no match, higher = better match)
     */
    public static int score(String query, String candidate) {
        String q = fold(query);
        if (q.isEmpty()) return 100;
        String t = fold(candidate);
        if (t.isEmpty()) return 0;
        if (t.contains(q)) {
            return t.startsWith(q) ? 100 : 85;
        }

        String[] qTokens = q.split("\\s+");
        String[] tTokens = t.split("[\\s,/()-]+");
        int total = 0;
        for (String qt : qTokens) {
            if (qt.isEmpty()) continue;
            int bestTokenScore = 0;
            if (t.contains(qt)) {
                bestTokenScore = 80;
            } else if (qt.length() >= 3) {
                int maxDist = qt.length() >= 6 ? 2 : 1;
                for (String tt : tTokens) {
                    if (tt.isEmpty()) continue;
                    if (startsWithSwap(tt, qt)) bestTokenScore = Math.max(bestTokenScore, 55);
                    String cmp = tt.length() > qt.length() + maxDist
                            ? tt.substring(0, Math.min(tt.length(), qt.length() + 1))
                            : tt;
                    int d = levenshtein(qt, cmp);
                    int dFull = levenshtein(qt, tt);
                    int minD = Math.min(d, dFull);
                    if (minD <= maxDist) {
                        bestTokenScore = Math.max(bestTokenScore, 70 - minD * 15);
                    }
                }
            }
            if (bestTokenScore == 0) {
                return 0;
            }
            total += bestTokenScore;
        }
        return total / Math.max(1, qTokens.length);
    }

    /**
     * Checks whether a word starts with the query once two neighboring letters of the query are swapped,
     * such as "mosue" for "mouse". Levenshtein distance counts a swap as two typos, too many for a short word.
     */
    private static boolean startsWithSwap(String word, String query) {
        int i = 0;
        while (i < query.length() && i < word.length() && query.charAt(i) == word.charAt(i)) i++;
        return i + 1 < query.length() && i + 1 < word.length()
                && query.charAt(i) == word.charAt(i + 1) && query.charAt(i + 1) == word.charAt(i)
                && word.startsWith(query.substring(i + 2), i + 2);
    }

    /**
     * Computes bounded Levenshtein edit distance between two strings.
     */
    public static int levenshtein(String a, String b) {
        int n = a.length();
        int m = b.length();
        int[] prev = new int[m + 1];
        int[] curr = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            curr[0] = i;
            for (int j = 1; j <= m; j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[m];
    }
}
