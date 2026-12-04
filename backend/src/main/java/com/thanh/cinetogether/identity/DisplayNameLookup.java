package com.thanh.cinetogether.identity;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.thanh.cinetogether.identity.persistence.AppUser;
import com.thanh.cinetogether.identity.persistence.AppUsers;

/** Public API of the identity module for other modules: the display names of some users, in one query. */
@Component
public class DisplayNameLookup {

    private final AppUsers appUsers;

    DisplayNameLookup(AppUsers appUsers) {
        this.appUsers = appUsers;
    }

    // A user without a profile is simply missing from the map.
    public Map<UUID, String> displayNames(Collection<UUID> userIds) {
        Map<UUID, String> names = new HashMap<>();
        for (AppUser user : appUsers.findAllById(userIds)) {
            names.put(user.getId(), user.getDisplayName());
        }
        return names;
    }

}
