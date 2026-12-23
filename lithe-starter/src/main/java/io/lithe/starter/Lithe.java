package io.lithe.starter;

/** Sole public application entry point for LITHE Framework. */
public final class Lithe {

  private Lithe() {}

  public static ApplicationBuilder create() {
    return new ApplicationBuilder();
  }
}
