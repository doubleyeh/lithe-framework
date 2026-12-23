package io.lithe.web;

import io.lithe.router.PathParams;

final class EmptyPathParams implements PathParams {

  static final EmptyPathParams INSTANCE = new EmptyPathParams();

  private EmptyPathParams() {}

  @Override
  public int size() {
    return 0;
  }

  @Override
  public String nameAt(int index) {
    throw new IndexOutOfBoundsException("index out of range: " + index);
  }

  @Override
  public String valueAt(int index) {
    throw new IndexOutOfBoundsException("index out of range: " + index);
  }

  @Override
  public String get(String name) {
    return null;
  }
}
