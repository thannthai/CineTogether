package com.thanh.cinetogether.viewing.application;

/** A movie of the most watched: how many people have seen it, and what is needed to show it. Nothing about who they are. */
public record TrendingMovie(String providerKey, String movieId, String title, String originalTitle, String posterUrl, Integer releaseYear, String type, long viewers) {
}
