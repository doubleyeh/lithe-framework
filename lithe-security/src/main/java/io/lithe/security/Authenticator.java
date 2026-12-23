package io.lithe.security;

import io.lithe.web.RequestContext;
import java.util.Optional;

/** Resolves an authenticated principal from the current request. */
@FunctionalInterface
public interface Authenticator {

  Optional<Principal> authenticate(RequestContext request) throws Exception;
}
