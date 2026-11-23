package deskpost.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PostText {

  public static final int LINKEDIN_LIMIT = 3000;

  private static final Pattern HASHTAG = Pattern.compile("#[\\p{L}\\p{N}_-]+");
  private static final Pattern PAGE_NUMBER = Pattern.compile("(?i)^\\d+\\s*/\\s*\\d+$");
  private static final Set<String> NOISE = Set.of("linkedin", "view profile", "follow", "connect");

  private PostText() {}

  public static int count(String value) {
    String text = value == null ? "" : value;
    return text.codePointCount(0, text.length());
  }

  public static String compose(String hook, String body, String hashtags) {
    List<String> parts = new ArrayList<>();
    addIfPresent(parts, hook);
    addIfPresent(parts, body);
    addIfPresent(parts, hashtags);
    return String.join("\n\n", parts);
  }

  public record DraftParts(String title, String body, String hashtags, boolean trimmed) {}

  public static DraftParts fromExtracted(String raw, String filename) {
    String cleaned = cleanExtracted(raw);
    String tags = joinTags(cleaned);
    String withoutTags = HASHTAG.matcher(cleaned).replaceAll("");
    withoutTags = withoutTags.replaceAll("[ \\t]{2,}", " ");
    withoutTags = withoutTags.replaceAll(" *\\n", "\n").trim();
    String fallbackTitle = filenameTitle(filename);
    String title;
    String body;
    String[] blocks = withoutTags.split("\\n\\s*\\n", 2);
    if (blocks.length == 2 && count(blocks[0]) <= 140 && !blocks[0].contains("\n")) {
      title = blocks[0].trim();
      body = blocks[1].trim();
    } else if (!withoutTags.isBlank()) {
      title = fallbackTitle;
      body = withoutTags;
    } else {
      title = fallbackTitle;
      body = "";
    }
    if (body.isBlank()) {
      body = title;
      title = fallbackTitle;
    }
    boolean trimmed = false;
    if (count(title) > 180) {
      title = clip(title, 180);
      trimmed = true;
    }
    if (count(body) > LINKEDIN_LIMIT) {
      body = clip(body, LINKEDIN_LIMIT);
      trimmed = true;
    }
    if (count(tags) > 500) {
      tags = clip(tags, 500);
      trimmed = true;
    }
    return new DraftParts(title, body, tags, trimmed);
  }

  public static String clip(String value, int maxCodePoints) {
    String text = value == null ? "" : value;
    if (count(text) <= maxCodePoints) {
      return text;
    }
    int end = text.offsetByCodePoints(0, maxCodePoints);
    return text.substring(0, end).trim();
  }

  public static String initials(String name) {
    if (name == null || name.isBlank()) {
      return "Y";
    }
    StringBuilder letters = new StringBuilder();
    for (String part : name.trim().split("\\s+")) {
      if (part.isEmpty()) {
        continue;
      }
      int point = part.codePointAt(0);
      letters.appendCodePoint(Character.toUpperCase(point));
      if (letters.codePointCount(0, letters.length()) == 2) {
        break;
      }
    }
    return letters.isEmpty() ? "Y" : letters.toString();
  }

  public static String escapeHtml(String value) {
    String text = value == null ? "" : value;
    StringBuilder out = new StringBuilder(text.length() + 16);
    for (int i = 0; i < text.length(); ) {
      int point = text.codePointAt(i);
      switch (point) {
        case '&' -> out.append("&amp;");
        case '<' -> out.append("&lt;");
        case '>' -> out.append("&gt;");
        case '"' -> out.append("&quot;");
        case '\'' -> out.append("&#39;");
        default -> out.appendCodePoint(point);
      }
      i += Character.charCount(point);
    }
    return out.toString();
  }

  private static void addIfPresent(List<String> parts, String value) {
    if (value == null) {
      return;
    }
    String trimmed = value.trim();
    if (!trimmed.isEmpty()) {
      parts.add(trimmed);
    }
  }

  private static String cleanExtracted(String raw) {
    if (raw == null) {
      return "";
    }
    String normalized = raw.replace("\r\n", "\n").replace('\r', '\n').replace('\f', '\n');
    StringBuilder kept = new StringBuilder();
    for (String line : normalized.split("\n", -1)) {
      String trimmed = line.trim();
      if (NOISE.contains(trimmed.toLowerCase(Locale.ROOT)) || PAGE_NUMBER.matcher(trimmed).matches()) {
        continue;
      }
      kept.append(trimmed).append('\n');
    }
    return kept.toString().replaceAll("\\n{3,}", "\n\n").trim();
  }

  private static String joinTags(String text) {
    LinkedHashSet<String> tags = new LinkedHashSet<>();
    Matcher matcher = HASHTAG.matcher(text);
    while (matcher.find()) {
      tags.add(matcher.group());
    }
    return String.join(" ", tags);
  }

  static String filenameTitle(String filename) {
    if (filename == null || filename.isBlank()) {
      return "Imported post";
    }
    String name = filename.trim();
    int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
    if (slash >= 0) {
      name = name.substring(slash + 1);
    }
    if (name.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
      name = name.substring(0, name.length() - 4);
    }
    name = name.replace('_', ' ').replace('-', ' ').trim();
    return name.isBlank() ? "Imported post" : name;
  }
}
