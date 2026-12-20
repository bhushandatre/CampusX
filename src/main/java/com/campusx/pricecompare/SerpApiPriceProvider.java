package com.campusx.pricecompare;

import com.campusx.pricecompare.PriceDtos.Offer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Google Shopping results for India through SerpApi (https://serpapi.com/google-shopping-api).
 * Disabled unless SERPAPI_KEY is set; the app then shows store search links only.
 * Short timeouts: a slow third party must never make our page hang.
 */
@Component
public class SerpApiPriceProvider implements PriceProvider {

    private static final Logger log = LoggerFactory.getLogger(SerpApiPriceProvider.class);

    private final RestClient http;
    private final String apiKey;

    public SerpApiPriceProvider(@Value("${campusx.prices.serpapi-key:}") String apiKey,
                                @Value("${campusx.prices.serpapi-url:https://serpapi.com/search.json}") String url) {
        this.apiKey = apiKey;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3_000);
        factory.setReadTimeout(8_000);
        this.http = RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }

    @Override
    public boolean isEnabled() {
        return apiKey != null && !apiKey.isBlank();
    }

    @Override
    public List<Offer> search(String query) {
        try {
            JsonNode body = http.get()
                    .uri(b -> b.queryParam("engine", "google_shopping").queryParam("q", query)
                            .queryParam("gl", "in").queryParam("hl", "en").queryParam("api_key", apiKey).build())
                    .retrieve()
                    .body(JsonNode.class);
            List<Offer> offers = new ArrayList<>();
            if (body != null && body.has("shopping_results")) {
                for (JsonNode r : body.get("shopping_results")) {
                    JsonNode price = r.get("extracted_price");
                    String link = text(r, "product_link") != null ? text(r, "product_link") : text(r, "link");
                    if (price == null || !price.isNumber() || link == null) {
                        continue;
                    }
                    offers.add(new Offer(text(r, "source"), text(r, "title"), price.decimalValue(), link,
                            text(r, "thumbnail")));
                }
            }
            return offers;
        } catch (RestClientException ex) {
            log.warn("Price lookup failed for '{}': {}", query, ex.getMessage());
            return List.of();   // degrade to store links
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v.asString();
    }
}
