package com.thanh.cinetogether.watchparty.application;

/** What a room member needs to join the call of the room: the media server's address and a short-lived token made for them alone. */
public record MediaAccess(String url, String token) {
}
