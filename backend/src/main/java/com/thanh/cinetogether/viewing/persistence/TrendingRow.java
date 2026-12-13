package com.thanh.cinetogether.viewing.persistence;

/** One movie of the most watched, with the people who saw it counted and nothing that says who they are. */
public record TrendingRow(String providerKey, String movieId, String title, String originalTitle, String posterUrl, Integer releaseYear, String type, long viewers) {
}
