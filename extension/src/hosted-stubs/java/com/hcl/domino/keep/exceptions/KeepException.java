package com.hcl.domino.keep.exceptions;

/**
 * Hosted-CI stand-in for the KEEP exception type. GitHub-hosted unit tests compile against this
 * class because the proprietary KEEP jars are not on Maven Central. The full suite uses the real
 * jars from {@code DRAPI_HOME}.
 */
public class KeepException extends Exception {

  public KeepException(String message, Object... args) {
    super(format(message, args));
  }

  public KeepException(int errorId, Object... args) {
    super(format(String.valueOf(errorId), args));
  }

  public static KeepException status(String message, ErrorClassification classification) {
    return new KeepException(message);
  }

  public static KeepException status(int errorId, ErrorClassification classification) {
    return new KeepException(errorId);
  }

  static String format(String message, Object... args) {
    if (message == null) {
      return "";
    }
    if (args == null || args.length == 0) {
      return message;
    }
    try {
      return String.format(message, args);
    } catch (RuntimeException ignored) {
      return message;
    }
  }
}
