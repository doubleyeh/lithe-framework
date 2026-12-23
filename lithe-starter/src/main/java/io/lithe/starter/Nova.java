package io.lithe.starter;

/**
 * Deprecated alias for {@link Lithe}.
 *
 * @deprecated use {@link Lithe#create()} instead; kept temporarily for compatibility with the
 *     published 0.1.0 artifact.
 */
@Deprecated
public final class Nova {

  private Nova() {}

  public static ApplicationBuilder create() {
    return Lithe.create();
  }
}
