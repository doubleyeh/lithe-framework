package io.lithe.router;

/** Immutable view over decoded path parameters of a matched route. */
public interface PathParams {
  int size();

  String nameAt(int index);

  String valueAt(int index);

  /**
   * Returns the decoded value of the named parameter.
   *
   * @param name parameter name
   * @return decoded value, or null when the parameter does not exist
   */
  String get(String name);
}
