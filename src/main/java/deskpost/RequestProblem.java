package deskpost;

/** A failure with a message that is safe to show in the UI. */
public final class RequestProblem extends RuntimeException {

  private final int status;

  public RequestProblem(int status, String message) {
    super(message);
    this.status = status;
  }

  public int status() {
    return status;
  }
}
