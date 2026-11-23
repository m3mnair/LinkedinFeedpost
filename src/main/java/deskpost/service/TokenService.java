package deskpost.service;

import deskpost.config.DeskpostProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;
import org.springframework.stereotype.Service;

@Service
public class TokenService {

  private final String token;

  public TokenService(DeskpostProperties properties) {
    String configured = properties.getToken() == null ? "" : properties.getToken().trim();
    if (!configured.isEmpty()) {
      this.token = configured;
      return;
    }
    Path file = Path.of("data", "local-token");
    try {
      if (Files.exists(file)) {
        String saved = Files.readString(file).trim();
        if (!saved.isEmpty()) {
          this.token = saved;
          return;
        }
      }
      byte[] bytes = new byte[24];
      new SecureRandom().nextBytes(bytes);
      this.token = HexFormat.of().formatHex(bytes);
      Files.createDirectories(file.getParent());
      Files.writeString(file, this.token + "\n");
    } catch (IOException exception) {
      throw new IllegalStateException("Could not store the local key.", exception);
    }
  }

  public String token() {
    return token;
  }

  public boolean matches(String presented) {
    if (presented == null) {
      return false;
    }
    return MessageDigest.isEqual(token.getBytes(java.nio.charset.StandardCharsets.UTF_8),
        presented.trim().getBytes(java.nio.charset.StandardCharsets.UTF_8));
  }
}
