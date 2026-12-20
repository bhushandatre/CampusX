package com.campusx.watchlist;

import com.campusx.auth.AuthUser;
import com.campusx.events.PriceDroppedEvent;
import com.campusx.events.Topics;
import com.campusx.watchlist.WatchlistService.WatchedItem;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

@RestController
@Tag(name = "Wishlist")
public class WatchlistController {

    private final WatchlistService watchlist;
    private final JsonMapper jsonMapper;

    public WatchlistController(WatchlistService watchlist, JsonMapper jsonMapper) {
        this.watchlist = watchlist;
        this.jsonMapper = jsonMapper;
    }

    @PutMapping("/api/v1/listings/{id}/watch")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void watch(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        watchlist.watch(user.id(), id);
    }

    @DeleteMapping("/api/v1/listings/{id}/watch")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unwatch(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        watchlist.unwatch(user.id(), id);
    }

    @GetMapping("/api/v1/listings/{id}/watch")
    public Map<String, Boolean> isWatching(@AuthenticationPrincipal AuthUser user, @PathVariable Long id) {
        return Map.of("watching", watchlist.isWatching(user.id(), id));
    }

    @GetMapping("/api/v1/watchlist")
    public List<WatchedItem> list(@AuthenticationPrincipal AuthUser user) {
        return watchlist.list(user.id());
    }

    /** Group campusx-watchers: fans one price change out to every watcher. */
    @KafkaListener(topics = Topics.PRICE_DROPPED, groupId = "campusx-watchers")
    public void onPriceDropped(ConsumerRecord<String, String> record) {
        watchlist.onPriceDropped(jsonMapper.readValue(record.value(), PriceDroppedEvent.class));
    }
}
