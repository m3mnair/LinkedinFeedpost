package deskpost.web;

import deskpost.config.TokenAuthFilter;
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

  public PageController(TokenService tokens) {
    this.tokens = tokens;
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

  private void remember(HttpServletRequest request, HttpServletResponse response, Model model) {
    model.addAttribute("token", tokens.token());
    ResponseCookie cookie = ResponseCookie.from(TokenAuthFilter.COOKIE, tokens.token())
        .httpOnly(true)
        .sameSite("Strict")
        .path("/")
        .maxAge(Duration.ofDays(400))
        .secure(request.isSecure())
        .build();
    response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
  }
}
