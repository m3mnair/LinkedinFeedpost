package deskpost.web;

import deskpost.RequestProblem;
import deskpost.web.dto.Records.ErrorView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@RestControllerAdvice
public class ApiExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

  @ExceptionHandler(RequestProblem.class)
  public ResponseEntity<ErrorView> problem(RequestProblem problem) {
    return ResponseEntity.status(problem.status()).body(new ErrorView(problem.getMessage()));
  }

  @ExceptionHandler(MethodArgumentNotValidException.class)
  public ResponseEntity<ErrorView> invalid(MethodArgumentNotValidException exception) {
    String message = exception.getBindingResult().getFieldErrors().stream()
        .map(error -> error.getDefaultMessage() == null ? "Check the form and try again." : error.getDefaultMessage())
        .findFirst()
        .orElse("Check the form and try again.");
    return ResponseEntity.badRequest().body(new ErrorView(message));
  }

  @ExceptionHandler(MaxUploadSizeExceededException.class)
  public ResponseEntity<ErrorView> tooLarge(MaxUploadSizeExceededException exception) {
    return ResponseEntity.status(413).body(new ErrorView("PDF must be 8 MB or smaller."));
  }

  @ExceptionHandler(NoResourceFoundException.class)
  public ResponseEntity<ErrorView> missing(NoResourceFoundException exception) {
    return ResponseEntity.status(404).body(new ErrorView("Not found."));
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ErrorView> unexpected(Exception exception) {
    log.error("Unhandled request error", exception);
    return ResponseEntity.internalServerError().body(new ErrorView("Something went wrong. Try that again."));
  }
}
