package com.campusx.listing;

import com.campusx.listing.dto.CategoryResponse;
import com.campusx.listing.dto.ListingResponse;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/**
 * MapStruct writes the implementation (ListingMapperImpl) at compile time: plain getter calls,
 * no reflection, and the build fails if a target field is left unmapped (unmappedTargetPolicy=ERROR).
 * Open target/generated-sources/annotations to see the generated code.
 */
@Mapper
public interface ListingMapper {

    @Mapping(target = "categoryId", source = "category.id")
    @Mapping(target = "categoryName", source = "category.name")
    @Mapping(target = "ownerId", source = "owner.id")
    @Mapping(target = "ownerName", source = "owner.name")
    @Mapping(target = "ownerRating", source = "owner.ratingAverage")
    @Mapping(target = "ownerRatingCount", source = "owner.ratingCount")
    @Mapping(target = "imageUrls", expression = "java(java.util.List.of())")
    ListingResponse toResponse(Listing listing);

    CategoryResponse toResponse(Category category);
}
