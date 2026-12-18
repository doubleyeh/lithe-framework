package io.nova.starter;

/** Sole public application entry point for NOVA Framework. */
public final class Nova {

  private Nova() {}

  public static ApplicationBuilder create() {
    return new ApplicationBuilder();
  }
}
