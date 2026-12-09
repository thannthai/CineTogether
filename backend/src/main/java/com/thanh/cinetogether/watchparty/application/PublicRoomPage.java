package com.thanh.cinetogether.watchparty.application;

import java.util.List;

/** One page of the public room list, in the standard pagination envelope of the API. */
public record PublicRoomPage(List<PublicRoomSummary> items, int page, int size, boolean hasNext) {
}
