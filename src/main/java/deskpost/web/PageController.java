package deskpost.web;

import deskpost.ExtensionClient;
import deskpost.config.TokenAuthFilter;
import deskpost.service.ReleaseCatalog;
import deskpost.service.TokenService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class PageController {

  private final TokenService tokens;
  private final ReleaseCatalog releases;

  public PageController(TokenService tokens, ReleaseCatalog releases) {
    this.tokens = tokens;
    this.releases = releases;
  }

  @GetMapping("/")
  public String index(HttpServletRequest request, HttpServletResponse response, Model model) {
    remember(request, response, model);
    return "index";
  }

  @GetMapping({"/feed", "/feed/"})
  public String feed(HttpServletRequest request, HttpServletResponse response, Model model) {
    remember(request, response, model);
    return "feed";
  }

  @GetMapping({"/saved", "/saved/"})
  public String saved(HttpServletRequest request, HttpServletResponse response, Model model) {
    remember(request, response, model);
    return "saved";
  }

  private void remember(HttpServletRequest request, HttpServletResponse response, Model model) {
    model.addAttribute("token", tokens.token());
    model.addAttribute("version", releases.version());
    model.addAttribute("extensionId", ExtensionClient.ID);
    model.addAttribute("releases", releases.releases());
    ResponseCookie cookie = ResponseCookie.from(TokenAuthFilter.COOKIE, tokens.token())
        .httpOnly(true)
        .sameSite("Strict")
        .path("/")
        .maxAge(Duration.ofDays(400))
        .secure(request.isSecure())
        .build();
    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
  }
}
