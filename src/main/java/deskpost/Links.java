package deskpost;

import java.net.URI;

public final class Links {

  private Links() {}

  /** Returns the URL when it is an https LinkedIn address, otherwise null. */
  public static String linkedinHttps(String raw) {
    if (raw == null || raw.isBlank() || raw.length() > 800) {
      return null;
    }
    URI uri;
    try {
      uri = URI.create(raw.trim());
    } catch (IllegalArgumentException exception) {
      return null;
    }
    if (!"https".equalsIgnoreCase(uri.getScheme())) {
      return null;
    }
    if (uri.getUserInfo() != null) {
      return null;
    }
    String host = uri.getHost();
    if (host == null) {
      return null;
    }
    host = host.toLowerCase();
    if (!host.equals("linkedin.com") && !host.endsWith(".linkedin.com")) {
      return null;
    }
    return uri.toString();
  }
}
