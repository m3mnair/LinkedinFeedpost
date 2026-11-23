package deskpost;

import java.util.HashMap;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Maps DATABASE_URL into Spring's datasource when the variable is present.
 * The URL itself is never logged.
 */
public class DatabaseUrlEnvironmentPostProcessor implements EnvironmentPostProcessor {

  @Override
  public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
    if ("true".equalsIgnoreCase(System.getenv("DESKPOST_IGNORE_DATABASE_URL"))) {
      return;
    }
    String raw = environment.getProperty("DATABASE_URL");
    if (raw == null || raw.isBlank()) {
      return;
    }
    DatabaseUrls.Spec spec;
    try {
      spec = DatabaseUrls.parse(raw);
    } catch (RuntimeException exception) {
      throw new IllegalStateException("DATABASE_URL is set but is not a Postgres URL this app can use.");
    }
    Map<String, Object> map = new HashMap<>();
    map.put("spring.datasource.url", spec.jdbcUrl());
    map.put("spring.datasource.driver-class-name", "org.postgresql.Driver");
    map.put("spring.jpa.database-platform", "org.hibernate.dialect.PostgreSQLDialect");
    if (spec.username() != null) {
      map.put("spring.datasource.username", spec.username());
      map.put("spring.datasource.password", spec.password() == null ? "" : spec.password());
    }
    environment.getPropertySources().addFirst(new MapPropertySource("deskpostDatabaseUrl", map));
  }
}
