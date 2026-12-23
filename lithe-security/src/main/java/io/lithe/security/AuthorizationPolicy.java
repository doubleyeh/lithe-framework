package io.lithe.security;

import io.lithe.web.RequestContext;

/** Decides whether the current security context may access the request. */
@FunctionalInterface
public interface AuthorizationPolicy {

  boolean isAllowed(SecurityContext context, RequestContext request) throws Exception;
}
