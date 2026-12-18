package io.nova.jdbc;

import io.nova.config.ConfigObject;
import io.nova.config.ConfigProperty;
import io.nova.config.Max;
import io.nova.config.Min;
import io.nova.config.NotBlank;
import java.time.Duration;
import java.util.Objects;

/** Immutable JDBC datasource configuration bindable from configuration records. */
@ConfigObject(prefix = "nova.datasource")
public record JdbcConfig(
    @NotBlank String url,
    @ConfigProperty(defaultValue = "") String username,
    @ConfigProperty(defaultValue = "") String password,
    @ConfigProperty(required = false) String driverClassName,
    @Min(1) @Max(1000) @ConfigProperty(defaultValue = "10") int maxPoolSize,
    @ConfigProperty(defaultValue = "30s") Duration connectionTimeout) {

  public JdbcConfig {
    Objects.requireNonNull(url, "url");
    if (url.isBlank()) {
      throw new IllegalArgumentException("url must not be blank");
    }
    username = username == null ? "" : username;
    password = password == null ? "" : password;
    if (maxPoolSize <= 0) {
      throw new IllegalArgumentException("maxPoolSize must be greater than 0");
    }
    Objects.requireNonNull(connectionTimeout, "connectionTimeout");
    if (connectionTimeout.isZero() || connectionTimeout.isNegative()) {
      throw new IllegalArgumentException("connectionTimeout must be greater than 0");
    }
  }

  public static JdbcConfig h2InMemory(String name) {
    return new JdbcConfig(
        "jdbc:h2:mem:" + name + ";DB_CLOSE_DELAY=-1", "sa", "", null, 10, Duration.ofSeconds(5));
  }

  /** Builder using safe defaults for optional fields. */
  public static Builder builder() {
    return new Builder();
  }

  public static final class Builder {
    private String url;
    private String username = "";
    private String password = "";
    private String driverClassName;
    private int maxPoolSize = 10;
    private Duration connectionTimeout = Duration.ofSeconds(30);

    private Builder() {}

    public Builder url(String url) {
      this.url = url;
      return this;
    }

    public Builder username(String username) {
      this.username = username;
      return this;
    }

    public Builder password(String password) {
      this.password = password;
      return this;
    }

    public Builder driverClassName(String driverClassName) {
      this.driverClassName = driverClassName;
      return this;
    }

    public Builder maxPoolSize(int maxPoolSize) {
      this.maxPoolSize = maxPoolSize;
      return this;
    }

    public Builder connectionTimeout(Duration connectionTimeout) {
      this.connectionTimeout = connectionTimeout;
      return this;
    }

    public JdbcConfig build() {
      return new JdbcConfig(
          url, username, password, driverClassName, maxPoolSize, connectionTimeout);
    }
  }
}
