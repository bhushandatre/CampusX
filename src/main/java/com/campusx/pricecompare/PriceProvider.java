package com.campusx.pricecompare;

import com.campusx.pricecompare.PriceDtos.Offer;

import java.util.List;

/** A source of live online prices. Swappable: SerpApi today, a retailer affiliate API tomorrow. */
public interface PriceProvider {

    boolean isEnabled();

    List<Offer> search(String query);
}
