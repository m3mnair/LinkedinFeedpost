package deskpost.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FeedSignInTest {

  @Test
  void detectsTheSignInWall() {
    assertTrue(FeedSignIn.required("https://www.linkedin.com/login", "Sign in"));
    assertTrue(FeedSignIn.required("https://www.linkedin.com/authwall", "LinkedIn"));
    assertFalse(FeedSignIn.required("https://www.linkedin.com/feed/foryou/", "Feed | LinkedIn"));
  }
}
