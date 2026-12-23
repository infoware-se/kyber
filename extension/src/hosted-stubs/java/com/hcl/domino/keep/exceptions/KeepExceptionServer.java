package com.hcl.domino.keep.exceptions;

/** Hosted-CI stand-in. See {@link KeepException}. */
public class KeepExceptionServer extends KeepException {

  public KeepExceptionServer(String message, Object... args) {
    super(message, args);
  }

  public KeepExceptionServer(int errorId, Object... args) {
    super(errorId, args);
  }
}
