package io.lithe.web;

/** Next middleware invocation handle; each instance may be invoked at most once. */
@FunctionalInterface
public interface Next {
  void run() throws Exception;
}
