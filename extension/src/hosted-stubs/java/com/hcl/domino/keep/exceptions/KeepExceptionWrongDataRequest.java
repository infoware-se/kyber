package com.hcl.domino.keep.exceptions;

/** Hosted-CI stand-in. See {@link KeepException}. */
public class KeepExceptionWrongDataRequest extends KeepException {

  public KeepExceptionWrongDataRequest(String message, Object... args) {
    super(message, args);
  }

  public KeepExceptionWrongDataRequest(int errorId, Object... args) {
    super(errorId, args);
  }
}
