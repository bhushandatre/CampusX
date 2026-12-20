package com.campusx.matching;

import com.campusx.listing.Listing;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Scores how likely a LOST post and a FOUND post describe the same item, from 0 to 100.
 *
 *   35  same category
 *   45  shared keywords (overlap coefficient of title words, or 0.7 x overlap of title+description words)
 *   10  location texts share a word ("Room 204" vs "room 204, academic block")
 *   10  posted close together (full points same day, 0 at 14 days)
 *
 * At least one shared keyword is required: category + place + time alone (55 points) must not match
 * every black wallet with every blue umbrella. Overlap coefficient |A∩B| / min(|A|,|B|) is used instead of
 * Jaccard because a short title ("Lost calculator") vs a long one should still score high when every word
 * of the short one appears in the long one.
 *
 * Photos (once the image worker has hashed them): up to 25 extra points when the closest pair of photos is
 * within 12 of 64 bits (perceptual hash, see PerceptualHash), capped at 100 in total. Near-identical photos
 * (8 bits or fewer) in the same category count as a match even without a shared word, because people
 * describe the same item differently ("specs" vs "glasses") but a photo is a photo.
 *
 * Deliberately simple and explainable. Upgrades: TF-IDF weights so rare words ("fx-991ex") count more than
 * common ones, embeddings for synonyms, or image embeddings instead of perceptual hashes.
 */
@Component
public class MatchScorer {

    public static final int THRESHOLD = 50;
    static final int PHOTO_MAX_DISTANCE = 12;
    static final int PHOTO_SURE_DISTANCE = 8;
    static final Duration WINDOW = Duration.ofDays(14);

    private static final Set<String> STOPWORDS = Set.of(
            "lost", "found", "lose", "losing", "find", "finding", "my", "the", "a", "an", "near", "in", "on", "at",
            "of", "and", "or", "with", "for", "it", "its", "is", "was", "this", "that", "someone", "please", "left",
            "item", "from", "to", "i", "me", "has", "have", "if", "you", "your", "by", "be", "around", "some",
            "who", "any", "one", "there", "here", "today", "yesterday", "morning", "evening", "name",
            "after", "before", "back", "written", "while", "during", "last", "class", "lecture", "kept", "put", "got",
            "will", "can", "could", "call", "contact", "dm", "thanks", "also", "but", "not", "no", "all", "very");

    public record Result(int score, List<String> reasons, Set<String> sharedWords, boolean photosAlike) {
        public boolean isMatch() {
            return score >= THRESHOLD && (!sharedWords.isEmpty() || photosAlike);
        }
    }

    public Result score(Listing a, Listing b) {
        return score(a, b, null);
    }

    /** @param photoDistance smallest Hamming distance between the two posts' photo hashes, or null if either has none */
    public Result score(Listing a, Listing b, Integer photoDistance) {
        List<String> reasons = new ArrayList<>();
        double points = 0;

        if (a.getCategory().getId().equals(b.getCategory().getId())) {
            points += 35;
            reasons.add("Same category");
        }

        Set<String> titleA = tokens(a.getTitle());
        Set<String> titleB = tokens(b.getTitle());
        Set<String> allA = union(titleA, tokens(a.getDescription()));
        Set<String> allB = union(titleB, tokens(b.getDescription()));
        double keyword = Math.max(overlap(titleA, titleB), 0.7 * overlap(allA, allB));
        // Title words first: they are the most telling ("casio", "calculator" before "grey")
        Set<String> shared = new LinkedHashSet<>(new TreeSet<>(intersect(titleA, titleB)));
        shared.addAll(new TreeSet<>(intersect(allA, allB)));
        points += 45 * keyword;
        if (!shared.isEmpty()) {
            List<String> shown = shared.stream().limit(4).toList();
            int more = shared.size() - shown.size();
            reasons.add("Both mention " + String.join(", ", shown) + (more > 0 ? " +" + more + " more" : ""));
        }

        if (a.getLocationText() != null && b.getLocationText() != null
                && overlap(tokens(a.getLocationText()), tokens(b.getLocationText())) > 0) {
            points += 10;
            reasons.add("Same place");
        }

        long hours = Math.abs(Duration.between(a.getCreatedAt(), b.getCreatedAt()).toHours());
        if (hours <= WINDOW.toHours()) {
            points += 10 * (1 - (double) hours / WINDOW.toHours());
            long days = hours / 24;
            reasons.add(days == 0 ? "Posted the same day" : "Posted " + days + (days == 1 ? " day" : " days") + " apart");
        }

        boolean sameCategory = a.getCategory().getId().equals(b.getCategory().getId());
        boolean photosAlike = false;
        if (photoDistance != null && photoDistance <= PHOTO_MAX_DISTANCE) {
            points += 25 * (1 - (double) photoDistance / (PHOTO_MAX_DISTANCE + 1));
            reasons.add(photoDistance <= PHOTO_SURE_DISTANCE ? "Photos look almost the same" : "Photos look alike");
            photosAlike = sameCategory && photoDistance <= PHOTO_SURE_DISTANCE;
        }

        return new Result((int) Math.min(100, Math.round(points)), reasons, shared, photosAlike);
    }

    /** Lower-case words without punctuation and stopwords, reduced to singular ("keys" -> "key"). */
    static Set<String> tokens(String text) {
        Set<String> out = new LinkedHashSet<>();
        if (text == null) {
            return out;
        }
        for (String raw : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (raw.length() < 2 || STOPWORDS.contains(raw)) {
                continue;
            }
            out.add(singular(raw));
        }
        return out;
    }

    /** Tiny plural stemmer: glasses -> glass, watches -> watch, batteries -> battery, keys -> key, bus stays. */
    static String singular(String w) {
        if (w.length() <= 3) {
            return w;
        }
        if (w.endsWith("sses") || w.endsWith("ches") || w.endsWith("shes") || w.endsWith("xes")) {
            return w.substring(0, w.length() - 2);
        }
        if (w.endsWith("ies") && w.length() > 4) {
            return w.substring(0, w.length() - 3) + "y";
        }
        if (w.endsWith("s") && !w.endsWith("ss") && !w.endsWith("us")) {
            return w.substring(0, w.length() - 1);
        }
        return w;
    }

    static double overlap(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) {
            return 0;
        }
        Set<String> common = new LinkedHashSet<>(a);
        common.retainAll(b);
        return (double) common.size() / Math.min(a.size(), b.size());
    }

    private static Set<String> intersect(Set<String> a, Set<String> b) {
        Set<String> out = new LinkedHashSet<>(a);
        out.retainAll(b);
        return out;
    }

    private static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> u = new LinkedHashSet<>(a);
        u.addAll(b);
        return u;
    }
}
