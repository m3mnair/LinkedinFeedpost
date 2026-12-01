package deskpost;

import java.net.URI;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Links {

  private static final Pattern URL_IN_TEXT = Pattern.compile("https://[^\\s<>\"]+");

  private Links() {}

  /** Returns the URL when it is an https LinkedIn address, otherwise null. */
  public static String linkedinHttps(String raw) {
    return httpsHost(raw, false);
  }

  /**
   * A post link from LinkedIn's Copy link action, including lnkd.in short links.
   * Accepts a clipboard string that has extra words around the URL.
   */
  public static String postLink(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String direct = httpsHost(raw.trim(), true);
    if (direct != null) {
      return direct;
    }
    Matcher matcher = URL_IN_TEXT.matcher(raw);
    while (matcher.find()) {
      String found = httpsHost(matcher.group(), true);
      if (found != null) {
        return found;
      }
    }
    return null;
  }

  /**
   * A link copied from Saved posts and articles. LinkedIn links are kept, and so is
   * the https address of an article whose copy action returns the publisher's page.
   */
  public static String savedLink(String raw) {
    String linkedin = postLink(raw);
    if (linkedin != null) {
      return linkedin;
    }
    if (raw == null || raw.isBlank()) {
      return null;
    }
    Matcher matcher = URL_IN_TEXT.matcher(raw);
    String candidate = matcher.find() ? matcher.group() : raw.trim();
    while (candidate.endsWith(".") || candidate.endsWith(",") || candidate.endsWith(")")) {
      candidate = candidate.substring(0, candidate.length() - 1);
    }
    if (candidate.length() > 800) {
      return null;
    }
    URI uri;
    try {
      uri = URI.create(candidate);
    } catch (IllegalArgumentException exception) {
      return null;
    }
    if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) {
      return null;
    }
    return uri.toString();
  }

  private static String httpsHost(String raw, boolean allowShortener) {
    if (raw == null || raw.isBlank() || raw.length() > 800) {
      return null;
    }
    String trimmed = raw.trim();
    while (trimmed.endsWith(".") || trimmed.endsWith(",") || trimmed.endsWith(")")) {
      trimmed = trimmed.substring(0, trimmed.length() - 1);
    }
    URI uri;
    try {
      uri = URI.create(trimmed);
    } catch (IllegalArgumentException exception) {
      return null;
    }
    if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getUserInfo() != null) {
      return null;
    }
    String host = uri.getHost();
    if (host == null) {
      return null;
    }
    host = host.toLowerCase();
    boolean linkedin = host.equals("linkedin.com") || host.endsWith(".linkedin.com");
    boolean shortener = allowShortener && (host.equals("lnkd.in") || host.endsWith(".lnkd.in"));
    if (!linkedin && !shortener) {
      return null;
    }
    return uri.toString();
  }
}
