package deskpost;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/** Turns a Postgres DATABASE_URL into JDBC pieces without logging the secret. */
public final class DatabaseUrls {

  public record Spec(String jdbcUrl, String username, String password) {}

  private DatabaseUrls() {}

  public static Spec parse(String raw) {
    if (raw == null || raw.isBlank()) {
      throw new IllegalArgumentException("empty");
    }
    String value = raw.trim();
    if (value.startsWith("jdbc:postgresql:")) {
      return new Spec(value, null, null);
    }
    if (!value.startsWith("postgres://") && !value.startsWith("postgresql://")) {
      throw new IllegalArgumentException("scheme");
    }
    URI uri = URI.create(value);
    String host = uri.getHost();
    if (host == null || host.isBlank()) {
      throw new IllegalArgumentException("host");
    }
    if (host.indexOf(':') >= 0) {
      host = "[" + host + "]";
    }
    String path = uri.getPath();
    if (path == null || path.length() < 2) {
      throw new IllegalArgumentException("database");
    }
    int port = uri.getPort() > 0 ? uri.getPort() : 5432;
    String jdbc = "jdbc:postgresql://" + host + ":" + port + path;
    if (uri.getRawQuery() != null && !uri.getRawQuery().isBlank()) {
      jdbc += "?" + uri.getRawQuery();
    }
    String username = "";
    String password = "";
    String userInfo = uri.getRawUserInfo();
    if (userInfo != null && !userInfo.isEmpty()) {
      int colon = userInfo.indexOf(':');
      if (colon < 0) {
        username = decode(userInfo);
      } else {
        username = decode(userInfo.substring(0, colon));
        password = decode(userInfo.substring(colon + 1));
      }
    }
    return new Spec(jdbc, username, password);
  }

  private static String decode(String raw) {
    return URLDecoder.decode(raw.replace("+", "%2B"), StandardCharsets.UTF_8);
  }
}
