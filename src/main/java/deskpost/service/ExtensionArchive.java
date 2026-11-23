package deskpost.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import deskpost.RequestProblem;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

/** Builds the Chrome extension zip for one numbered release. */
@Component
public class ExtensionArchive {

  private static final Pattern FILE_NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,80}");

  private final ReleaseCatalog releases;
  private final ObjectMapper mapper;

  public ExtensionArchive(ReleaseCatalog releases, ObjectMapper mapper) {
    this.releases = releases;
    this.mapper = mapper;
  }

  public byte[] zip(String version) {
    if (!releases.downloadable(version)) {
      throw new RequestProblem(404, "No extension was published for that version.");
    }
    String pattern = version.equals(releases.version())
        ? "classpath:extension/*"
        : "classpath:extension-releases/" + version + "/*";
    try {
      Resource[] files = new PathMatchingResourcePatternResolver().getResources(pattern);
      ByteArrayOutputStream buffer = new ByteArrayOutputStream();
      int stored = 0;
      try (ZipOutputStream zip = new ZipOutputStream(buffer, StandardCharsets.UTF_8)) {
        for (Resource file : files) {
          String name = file.getFilename();
          if (name == null || !FILE_NAME.matcher(name).matches() || !file.isReadable()) {
            continue;
          }
          byte[] bytes = file.getContentAsByteArray();
          if ("manifest.json".equals(name)) {
            bytes = withVersion(bytes, version);
          }
          zip.putNextEntry(new ZipEntry(name));
          zip.write(bytes);
          zip.closeEntry();
          stored++;
        }
        zip.putNextEntry(new ZipEntry("INSTALL.txt"));
        zip.write(installNotes(version).getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
      }
      if (stored < 4) {
        throw new RequestProblem(500, "The extension files for " + version + " are incomplete.");
      }
      return buffer.toByteArray();
    } catch (IOException exception) {
      throw new RequestProblem(500, "The extension zip for " + version + " could not be built.");
    }
  }

  private byte[] withVersion(byte[] manifest, String version) throws IOException {
    ObjectNode tree = (ObjectNode) mapper.readTree(manifest);
    tree.put("version", version);
    return mapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(tree);
  }

  private static String installNotes(String version) {
    return """
        LinkedinFeedpost extension %s

        1. Unzip this folder.
        2. In Chrome, open chrome://extensions
        3. Turn on Developer mode.
        4. Click Load unpacked and choose this folder.
        5. Open the desk at http://127.0.0.1:8744 and reload that page.
        6. The local key in the extension options is for the icon. The desk page sends its own key.

        Chrome lists this extension as version %s.
        """.formatted(version, version);
  }
}
