package deskpost.service;

import deskpost.RequestProblem;
import java.io.IOException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;

public final class PdfDocuments {

  static final int MAX_PAGES = 30;
  static final int MAX_BYTES = 8 * 1024 * 1024;

  private PdfDocuments() {}

  public static String extractText(byte[] bytes) {
    if (bytes == null || bytes.length == 0) {
      throw new RequestProblem(400, "That PDF is empty.");
    }
    if (bytes.length > MAX_BYTES) {
      throw new RequestProblem(400, "PDF must be 8 MB or smaller.");
    }
    try (PDDocument document = Loader.loadPDF(bytes)) {
      if (document.isEncrypted()) {
        throw new RequestProblem(400, "This PDF is password-protected. Export an unlocked copy and try again.");
      }
      if (document.getNumberOfPages() > MAX_PAGES) {
        throw new RequestProblem(400, "PDF must be 30 pages or fewer.");
      }
      PDFTextStripper stripper = new PDFTextStripper();
      stripper.setSortByPosition(true);
      String text = stripper.getText(document);
      if (text == null || text.isBlank()) {
        throw new RequestProblem(400, "No text found in that PDF.");
      }
      return text;
    } catch (InvalidPasswordException exception) {
      throw new RequestProblem(400, "This PDF is password-protected. Export an unlocked copy and try again.");
    } catch (IOException exception) {
      throw new RequestProblem(400, "That file is not a readable PDF.");
    }
  }
}
