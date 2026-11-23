package deskpost.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PostTextTest {

  @Test
  void composesSectionsAndSkipsBlanks() {
    assertEquals("Hook\n\nBody\n\n#one", PostText.compose(" Hook ", "Body", "#one"));
    assertEquals("Body", PostText.compose("  ", "Body", ""));
  }

  @Test
  void countsCodePoints() {
    assertEquals(1, PostText.count("\uD83D\uDE00"));
    assertEquals(2, "\uD83D\uDE00".length());
  }

  @Test
  void splitsExtractedPost() {
    PostText.DraftParts parts = PostText.fromExtracted(
        "LinkedIn\n\nA short title\n\nThe body of the post #writing\n1 / 2\n",
        "Linedin Post.pdf");
    assertEquals("A short title", parts.title());
    assertEquals("The body of the post", parts.body());
    assertEquals("#writing", parts.hashtags());
    assertFalse(parts.trimmed());
  }

  @Test
  void usesFilenameWhenThePdfIsOneBlock() {
    PostText.DraftParts parts = PostText.fromExtracted("Just one paragraph.", "quarterly-note.pdf");
    assertEquals("quarterly note", parts.title());
    assertEquals("Just one paragraph.", parts.body());
  }

  @Test
  void escapesMarkup() {
    assertEquals("hello &lt;script&gt;", PostText.escapeHtml("hello <script>"));
  }

  @Test
  void markupDoesNotTreatTextAsHtml() {
    String html = PreviewMarkup.document("body{}", "A <b>", "role", "hello <script>", 15);
    assertFalse(html.contains("<script>"));
    assertTrue(html.contains("&lt;script&gt;"));
    assertTrue(html.contains("A &lt;b&gt;"));
  }
}
