package io.lithe.security;

import java.security.SecureRandom;
import java.util.Objects;
import org.mindrot.jbcrypt.BCrypt;

/** BCrypt password encoder compatible with existing {@code $2a$} hashes. */
public final class BCryptPasswordEncoder implements PasswordEncoder {

  public static final int DEFAULT_COST = 10;
  public static final int MIN_COST = 4;
  public static final int MAX_COST = 31;

  private final int cost;
  private final SecureRandom random = new SecureRandom();

  public BCryptPasswordEncoder() {
    this(DEFAULT_COST);
  }

  public BCryptPasswordEncoder(int cost) {
    if (cost < MIN_COST || cost > MAX_COST) {
      throw new IllegalArgumentException("cost must be between " + MIN_COST + " and " + MAX_COST);
    }
    this.cost = cost;
  }

  public int cost() {
    return cost;
  }

  @Override
  public String encode(CharSequence rawPassword) {
    Objects.requireNonNull(rawPassword, "rawPassword");
    if (rawPassword.length() == 0) {
      throw new IllegalArgumentException("rawPassword must not be empty");
    }
    return BCrypt.hashpw(rawPassword.toString(), BCrypt.gensalt(cost, random));
  }

  @Override
  public boolean matches(CharSequence rawPassword, String encodedPassword) {
    if (rawPassword == null
        || rawPassword.length() == 0
        || encodedPassword == null
        || encodedPassword.isEmpty()) {
      return false;
    }
    try {
      return BCrypt.checkpw(rawPassword.toString(), encodedPassword);
    } catch (IllegalArgumentException ex) {
      return false;
    }
  }
}
