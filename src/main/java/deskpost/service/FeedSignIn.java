package deskpost.service;

/** Decides whether the open Chrome page is LinkedIn's sign-in wall. */
public final class FeedSignIn {

  private FeedSignIn() {}

  public static boolean required(String url, String title) {
    String location = url == null ? "" : url.toLowerCase();
    String heading = title == null ? "" : title.toLowerCase();
    if (location.contains("/login")
        || location.contains("/authwall")
        || location.contains("/checkpoint")
        || location.contains("/uas/")) {
      return true;
    }
    return heading.contains("sign in") || heading.contains("join linkedin");
  }
}
