package com.hcl.domino.keep.exceptions;

/** Hosted-CI stand-in. See {@link KeepException}. */
public class KeepExceptionInsufficientAccess extends KeepException {

  public KeepExceptionInsufficientAccess(int errorId, Object... args) {
    super(errorId, args);
  }

  public KeepExceptionInsufficientAccess(String message, Object... args) {
    super(message, args);
  }
}
