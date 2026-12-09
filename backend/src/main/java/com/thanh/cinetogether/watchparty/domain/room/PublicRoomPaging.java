package com.thanh.cinetogether.watchparty.domain.room;

/** Which page of the public room list is asked for (api.md §2.4): from page 0, 20 rooms by default, at most 50. */
public record PublicRoomPaging(int page, int size) {

    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 50;

    public PublicRoomPaging {
        if (page < 0) {
            throw new InvalidPagingException("page must be 0 or more.");
        }
        if (size < 1 || size > MAX_SIZE) {
            throw new InvalidPagingException("size must be between 1 and " + MAX_SIZE + ".");
        }
    }

    public static PublicRoomPaging of(Integer page, Integer size) {
        return new PublicRoomPaging(page == null ? 0 : page, size == null ? DEFAULT_SIZE : size);
    }

}
