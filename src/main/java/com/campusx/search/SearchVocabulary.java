package com.campusx.search;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Typo tolerance for search, built on what people actually post.
 *
 * Every listing's words are counted in search_terms (word, freq). When a searched word is not in that
 * vocabulary we look for known words within a small edit distance (Levenshtein: insert, delete or replace
 * one letter) and search for both: "calculater" finds "calculator". Ties go to the more frequent word.
 *
 * Why not OpenSearch? It does this (fuzzy queries) and more, but it is another 1-2 GB JVM to run and keep in
 * sync. At campus scale (tens of thousands of posts) MySQL FULLTEXT plus this table is enough; the
 * Specification is the only place that would change if we moved.
 */
@Component
public class SearchVocabulary {

    private static final Logger log = LoggerFactory.getLogger(SearchVocabulary.class);

    /** InnoDB's default full-text stopwords: a "+word" for one of these would match nothing. */
    static final Set<String> FT_STOPWORDS = Set.of("a", "about", "an", "are", "as", "at", "be", "by", "com", "de",
            "en", "for", "from", "how", "i", "in", "is", "it", "la", "of", "on", "or", "that", "the", "this", "to",
            "was", "what", "when", "where", "who", "will", "with", "und", "www");
    /** innodb_ft_min_token_size default: shorter words are not in the index. */
    static final int MIN_TOKEN = 3;
    static final int MAX_TERM = 40;

    private final JdbcTemplate jdbc;

    public SearchVocabulary(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Lower-case Latin words and numbers ("Casio fx-991EX" -> casio, fx, 991ex). */
    public static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        for (String w : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (!w.isEmpty() && w.length() <= MAX_TERM) {
                out.add(w);
            }
        }
        return out;
    }

    /** Count the words of a new or edited listing. Runs in the caller's transaction. */
    public void learn(String... texts) {
        Set<String> terms = new LinkedHashSet<>();
        for (String text : texts) {
            for (String w : words(text)) {
                if (w.length() >= MIN_TOKEN && !FT_STOPWORDS.contains(w) && !w.chars().allMatch(Character::isDigit)) {
                    terms.add(w);
                }
            }
        }
        if (terms.isEmpty()) {
            return;
        }
        // Sorted, so two transactions lock the same rows in the same order (no deadlock).
        List<Object[]> rows = terms.stream().sorted().map(t -> new Object[]{t}).toList();
        jdbc.batchUpdate("INSERT INTO search_terms (term, freq) VALUES (?, 1) ON DUPLICATE KEY UPDATE freq = freq + 1", rows);
    }

    public SearchQuery parse(String q) {
        if (q == null || q.isBlank()) {
            return new SearchQuery(null, List.of(), null);
        }
        List<String> words = words(q);
        if (words.isEmpty()) {
            // e.g. Hindi text: the full-text parser only knows our Latin tokens, so search the raw text with LIKE
            return new SearchQuery(null, List.of(q.trim()), null);
        }
        StringBuilder bool = new StringBuilder();
        List<String> like = new ArrayList<>();
        List<String> correctedWords = new ArrayList<>();
        boolean anyCorrection = false;
        for (String w : words) {
            if (FT_STOPWORDS.contains(w)) {
                correctedWords.add(w);
                continue;
            }
            if (w.length() < MIN_TOKEN) {
                like.add(w);
                correctedWords.add(w);
                continue;
            }
            String fix = correct(w);
            if (fix != null) {
                anyCorrection = true;
                bool.append(" +(").append(w).append("* ").append(fix).append("*)");
                correctedWords.add(fix);
            } else {
                bool.append(" +").append(w).append('*');   // prefix match: "calc" finds "calculator"
                correctedWords.add(w);
            }
        }
        String booleanQuery = bool.isEmpty() ? null : bool.toString().trim();
        if (booleanQuery == null && like.isEmpty()) {
            return new SearchQuery(null, List.of(q.trim()), null);   // only stopwords: plain LIKE
        }
        return new SearchQuery(booleanQuery, like, anyCorrection ? String.join(" ", correctedWords) : null);
    }

    /** Closest known word within 1 edit (words up to 5 letters) or 2 edits (longer), or null if the word is known. */
    String correct(String word) {
        int maxDistance = word.length() <= 5 ? 1 : 2;
        Map<String, Integer> candidates = new LinkedHashMap<>();
        jdbc.query("SELECT term, freq FROM search_terms WHERE CHAR_LENGTH(term) BETWEEN ? AND ? ORDER BY freq DESC LIMIT 20000",
                rs -> {
                    candidates.put(rs.getString(1), rs.getInt(2));
                }, word.length() - maxDistance, word.length() + maxDistance);
        if (candidates.containsKey(word)) {
            return null;
        }
        // A prefix of a known word is not a typo: the prefix search ("calc*") already finds it.
        for (String term : candidates.keySet()) {
            if (term.startsWith(word)) {
                return null;
            }
        }
        String best = null;
        int bestDistance = Integer.MAX_VALUE;
        int bestFreq = -1;
        for (var e : candidates.entrySet()) {
            int d = EditDistance.levenshtein(word, e.getKey(), maxDistance);
            if (d <= maxDistance && (d < bestDistance || (d == bestDistance && e.getValue() > bestFreq))) {
                best = e.getKey();
                bestDistance = d;
                bestFreq = e.getValue();
            }
        }
        return best;
    }

    /** First start after this feature shipped: count the words of the posts that already exist. */
    @EventListener(ApplicationReadyEvent.class)
    public void backfillIfEmpty() {
        try {
            Integer terms = jdbc.queryForObject("SELECT COUNT(*) FROM search_terms", Integer.class);
            if (terms != null && terms == 0) {
                List<String[]> texts = jdbc.query("SELECT title, description FROM listings",
                        (rs, i) -> new String[]{rs.getString(1), rs.getString(2)});
                texts.forEach(t -> learn(t[0], t[1]));
                if (!texts.isEmpty()) {
                    log.info("Search vocabulary built from {} existing listings", texts.size());
                }
            }
        } catch (RuntimeException ex) {
            log.warn("Could not build the search vocabulary: {}", ex.getMessage());
        }
    }
}
