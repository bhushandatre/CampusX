package com.campusx.matching;

import com.campusx.listing.dto.ListingResponse;

import java.util.List;

/** One possible match for a listing: the other listing, a 0-100 score and why it matched. */
public record MatchResponse(ListingResponse listing, int score, List<String> reasons) {
}
