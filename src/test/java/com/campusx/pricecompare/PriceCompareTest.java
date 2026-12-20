package com.campusx.pricecompare;

import com.campusx.common.RateLimiter;
import com.campusx.listing.ListingRepository;
import com.campusx.pricecompare.PriceDtos.Offer;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PriceCompareTest {

    @Test
    void serpApiResultsAreParsedAndBadRowsSkipped() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/search.json", ex -> {
            assertThat(ex.getRequestURI().getQuery()).contains("engine=google_shopping").contains("gl=in");
            byte[] body = """
                    {"shopping_results":[
                      {"title":"Casio fx-991EX","source":"Amazon.in","extracted_price":1145.0,
                       "product_link":"https://example.com/a","thumbnail":"https://example.com/a.jpg"},
                      {"title":"No price","source":"X","link":"https://example.com/x"},
                      {"title":"Casio fx-991EX ClassWiz","source":"Flipkart","extracted_price":1099,
                       "link":"https://example.com/b"}]}""".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
        try {
            var provider = new SerpApiPriceProvider("key",
                    "http://localhost:" + server.getAddress().getPort() + "/search.json");
            List<Offer> offers = provider.search("casio fx-991ex");
            assertThat(offers).extracting(Offer::store).containsExactly("Amazon.in", "Flipkart");
            assertThat(offers.get(1).price()).isEqualByComparingTo("1099");
        } finally {
            server.stop(0);
        }
        assertThat(new SerpApiPriceProvider("", "http://unused").isEnabled()).isFalse();
    }

    @Test
    @SuppressWarnings("unchecked")
    void cheapestOfferIsPickedResultsAreCachedAndLinksAlwaysPresent() {
        PriceProvider provider = mock(PriceProvider.class);
        when(provider.isEnabled()).thenReturn(true);
        when(provider.search("casio calculator")).thenReturn(List.of(
                new Offer("Amazon.in", "Casio", new BigDecimal("1145"), "https://a", null),
                new Offer("Flipkart", "Casio", new BigDecimal("1099"), "https://f", null)));
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        RateLimiter limiter = mock(RateLimiter.class);
        when(limiter.tryAcquire(anyString(), anyInt(), any())).thenReturn(true);
        var service = new PriceCompareService(provider, mock(ListingRepository.class), redis,
                JsonMapper.builder().build(), limiter, Clock.systemUTC());

        var result = service.forQuery(1L, "  casio   calculator ");

        assertThat(result.query()).isEqualTo("casio calculator");
        assertThat(result.cheapestOnline().store()).isEqualTo("Flipkart");
        assertThat(result.offers()).hasSize(2);
        assertThat(result.storeLinks()).extracting(PriceDtos.StoreLink::store).contains("Amazon", "Flipkart", "OLX (used)");
        assertThat(result.storeLinks().getFirst().url()).isEqualTo("https://www.amazon.in/s?k=casio+calculator");
        verify(values).set(anyString(), anyString(), any(java.time.Duration.class));

        // Without an API key: links only, provider never called
        when(provider.isEnabled()).thenReturn(false);
        var linksOnly = service.forQuery(1L, "hero cycle");
        assertThat(linksOnly.livePrices()).isFalse();
        assertThat(linksOnly.offers()).isEmpty();
        verify(provider, never()).search("hero cycle");
    }
}
