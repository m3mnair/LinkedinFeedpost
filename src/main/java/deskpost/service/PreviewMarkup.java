package deskpost.service;

/** Local feed-card HTML rendered by headless Chrome. Not a LinkedIn page. */
public final class PreviewMarkup {

  private PreviewMarkup() {}

  public static String document(String css, String displayName, String headline, String composed, int length) {
    String name = displayName == null || displayName.isBlank() ? "You" : displayName.trim();
    String role = headline == null ? "" : headline.trim();
    String copy = composed == null ? "" : composed;
    boolean over = length > PostText.LINKEDIN_LIMIT;
    StringBuilder html = new StringBuilder();
    html.append("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\"><style>");
    html.append(css == null ? "" : css);
    html.append("html,body{margin:0;background:#efeae2;}body{padding:28px;}");
    html.append("</style></head><body>");
    html.append("<article class=\"feed-card");
    if (over) {
      html.append(" over");
    }
    html.append("\" id=\"card\">");
    html.append("<header class=\"feed-head\"><div class=\"avatar\" aria-hidden=\"true\">");
    html.append(PostText.escapeHtml(PostText.initials(name)));
    html.append("</div><div><p class=\"name\">");
    html.append(PostText.escapeHtml(name));
    html.append("</p><p class=\"headline\">");
    html.append(PostText.escapeHtml(role));
    html.append("</p><p class=\"meta\">Local preview · not published</p></div></header>");
    html.append("<div class=\"copy\">");
    html.append(PostText.escapeHtml(copy));
    html.append("</div><footer class=\"feed-foot\"><span>");
    html.append(formatCount(length));
    html.append(" / 3,000</span></footer></article></body></html>");
    return html.toString();
  }

  static String formatCount(int length) {
    return String.format(java.util.Locale.US, "%,d", length);
  }
}
