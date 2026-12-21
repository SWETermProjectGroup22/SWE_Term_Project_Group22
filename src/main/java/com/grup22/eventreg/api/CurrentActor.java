package com.grup22.eventreg.api;

import com.grup22.eventreg.domain.Actor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

/**
 * ADR-003 decision point 2: the caller of an endpoint is taken from the login, not from the request.
 * The id is the login name (e.g. ORG-01, S-0001) and the role comes from the ROLE_ authority that
 * SecurityConfig gives the user. It stays in the api package, so the domain and the services do not
 * read the security context (ADR-003 decision point 3; agreed with Gökçe for EVR-36, 19 Dec).
 * EVR-38 uses it for the attendance endpoint; EVR-36 uses it for cancel and register.
 */
final class CurrentActor {

    private static final String ROLE_PREFIX = "ROLE_";

    private CurrentActor() {
    }

    static Actor from(Authentication authentication) {
        return new Actor(authentication.getName(), roleOf(authentication));
    }

    /** The security chain lets only users with a role reach an endpoint, so this never fails in practice. */
    private static Actor.Role roleOf(Authentication authentication) {
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            String name = authority.getAuthority();
            if (name != null && name.startsWith(ROLE_PREFIX)) {
                for (Actor.Role role : Actor.Role.values()) {
                    if (role.name().equals(name.substring(ROLE_PREFIX.length()))) {
                        return role;
                    }
                }
            }
        }
        throw new IllegalStateException("Logged-in user " + authentication.getName() + " has no known role");
    }
}
