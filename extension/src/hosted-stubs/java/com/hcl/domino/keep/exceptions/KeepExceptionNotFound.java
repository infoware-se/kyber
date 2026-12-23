package com.hcl.domino.keep.exceptions;

/** Hosted-CI stand-in. See {@link KeepException}. */
public class KeepExceptionNotFound extends KeepException {

  public KeepExceptionNotFound(String message, Object... args) {
    super(message, args);
  }

  public KeepExceptionNotFound(int errorId, Object... args) {
    super(errorId, args);
  }
}
