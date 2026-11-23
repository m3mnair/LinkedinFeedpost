package deskpost;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class LinksTest {

  @Test
  void acceptsLinkedInHttps() {
    assertEquals(
        "https://www.linkedin.com/posts/example",
        Links.linkedinHttps("https://www.linkedin.com/posts/example"));
  }

  @Test
  void rejectsOtherHostsAndSchemes() {
    assertNull(Links.linkedinHttps("https://example.com/posts/1"));
    assertNull(Links.linkedinHttps("http://www.linkedin.com/posts/1"));
    assertNull(Links.linkedinHttps("javascript:alert(1)"));
    assertNull(Links.linkedinHttps("https://user@linkedin.com/in/someone"));
  }
}
