package deskpost;

import deskpost.config.DeskpostProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(DeskpostProperties.class)
public class DeskpostApplication {

  public static void main(String[] args) {
    try {
      Files.createDirectories(Path.of("data", "previews"));
    } catch (IOException exception) {
      throw new IllegalStateException("Could not create the data directory.", exception);
    }
    SpringApplication.run(DeskpostApplication.class, args);
  }
}
