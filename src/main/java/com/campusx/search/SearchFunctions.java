package com.campusx.search;

import org.hibernate.boot.model.FunctionContributions;
import org.hibernate.boot.model.FunctionContributor;
import org.hibernate.type.StandardBasicTypes;

/**
 * Teaches Hibernate the MySQL full-text syntax, which JPQL/Criteria has no words for:
 *   match_against(title, description, :q)  ->  MATCH(title, description) AGAINST (? IN BOOLEAN MODE)
 * Registered through META-INF/services/org.hibernate.boot.model.FunctionContributor.
 * The columns must be exactly the ones of the FULLTEXT index (V1: ft_listings_title_description).
 */
public class SearchFunctions implements FunctionContributor {

    public static final String MATCH_AGAINST = "match_against";

    @Override
    public void contributeFunctions(FunctionContributions functions) {
        functions.getFunctionRegistry().registerPattern(MATCH_AGAINST,
                "match(?1, ?2) against (?3 in boolean mode)",
                functions.getTypeConfiguration().getBasicTypeRegistry().resolve(StandardBasicTypes.DOUBLE));
    }
}
