package deskpost.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public final class Records {

  private Records() {}

  public record PostWrite(
      @NotBlank(message = "Title is required.")
      @Size(max = 180, message = "Title must be 180 characters or fewer.")
      String title,
      @Size(max = 600, message = "Hook must be 600 characters or fewer.")
      String hook,
      @NotBlank(message = "Body is required.")
      @Size(max = 3000, message = "Body must be 3,000 characters or fewer.")
      String body,
      @Size(max = 500, message = "Hashtags must be 500 characters or fewer.")
      String hashtags,
      String status,
      String scheduledAt,
      String source) {}

  public record InboxWrite(
      @Size(max = 180, message = "Title must be 180 characters or fewer.")
      String title,
      @NotBlank(message = "The captured post was empty.")
      @Size(max = 20000, message = "Captured text is too long.")
      String body,
      @NotBlank(message = "A LinkedIn URL is required.")
      @Size(max = 800, message = "That URL is too long.")
      String sourceUrl) {}

  public record SettingsWrite(
      @NotBlank(message = "Display name is required.")
      @Size(max = 80, message = "Display name must be 80 characters or fewer.")
      String displayName,
      @NotBlank(message = "Headline is required.")
      @Size(max = 160, message = "Headline must be 160 characters or fewer.")
      String headline) {}

  public record PostView(
      long id,
      String title,
      String hook,
      String body,
      String hashtags,
      String composed,
      int composedLength,
      boolean overLimit,
      String status,
      String source,
      String sourceUrl,
      String sourceLabel,
      Instant scheduledAt,
      Instant createdAt,
      Instant updatedAt,
      boolean previewReady,
      Instant previewAt) {}

  public record SettingsView(String displayName, String headline, Instant updatedAt) {}

  public record HealthView(String status, String browser, String detail, int port) {}

  public record ErrorView(String error) {}
}
