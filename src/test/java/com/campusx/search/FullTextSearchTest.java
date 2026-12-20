package com.campusx.search;

import com.campusx.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

class FullTextSearchTest extends IntegrationTest {

    /** A made-up word of letters only, so no other test's data can contain it. */
    private static String word() {
        StringBuilder sb = new StringBuilder("q");
        for (int i = 0; i < 9; i++) {
            sb.append((char) ('a' + ThreadLocalRandom.current().nextInt(26)));
        }
        return sb.toString();
    }

    private JsonNode search(String token, String q) throws Exception {
        return read(mockMvc.perform(get("/api/v1/listings").param("q", q).header("Authorization", token)).andReturn());
    }

    @Test
    void findsWordsPrefixesAndTypos() throws Exception {
        String token = tokenOfNewUser();
        String brand = word();
        String model = word();
        long id = createListing(token, Map.of("type", "SALE", "title", brand + " scientific calculator",
                "description", "Model " + model + ", barely used", "categoryId", 1, "price", 700));

        // Whole word in the title, a word from the description, and a prefix
        assertThat(search(token, brand).get("content").get(0).get("id").asLong()).isEqualTo(id);
        assertThat(search(token, model).get("totalElements").asLong()).isEqualTo(1);
        assertThat(search(token, brand.substring(0, 6)).get("totalElements").asLong()).isEqualTo(1);
        // Every word must match: a word that appears nowhere gives nothing
        assertThat(search(token, brand + " " + word()).get("totalElements").asLong()).isZero();

        // One letter wrong (and one letter missing) still finds it, and says what it searched for
        String typo = brand.substring(0, 4) + (brand.charAt(4) == 'x' ? 'y' : 'x') + brand.substring(5);
        JsonNode fixed = search(token, typo);
        assertThat(fixed.get("totalElements").asLong()).isEqualTo(1);
        assertThat(fixed.get("correctedQuery").asString()).isEqualTo(brand);
        assertThat(search(token, brand.substring(0, 7) + brand.substring(8)).get("totalElements").asLong()).isEqualTo(1);

        // Stopwords and short words do not break the query
        assertThat(search(token, "the " + brand).get("totalElements").asLong()).isEqualTo(1);
        // An exact hit has no correction
        assertThat(search(token, brand).has("correctedQuery")).isFalse();
    }

    @Test
    void editDistance() {
        assertThat(EditDistance.levenshtein("calculater", "calculator", 2)).isEqualTo(1);
        assertThat(EditDistance.levenshtein("cycle", "cycel", 2)).isEqualTo(2);
        assertThat(EditDistance.levenshtein("abc", "abcdefg", 2)).isEqualTo(3);   // stops early: more than max
        assertThat(SearchVocabulary.words("Casio fx-991EX, 2 yrs!")).containsExactly("casio", "fx", "991ex", "2", "yrs");
    }
}
