package com.campusx.claim;

import jakarta.validation.constraints.Size;

/** Optional body of POST /listings/{id}/claim: the answer to the finder's question. */
public record ClaimRequest(@Size(max = 500) String answer) {
}
