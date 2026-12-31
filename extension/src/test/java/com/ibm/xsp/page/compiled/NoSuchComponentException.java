package com.ibm.xsp.page.compiled;

public class NoSuchComponentException extends Exception {
  public NoSuchComponentException(int id) {
    super(String.valueOf(id));
  }

  public NoSuchComponentException(String id) {
    super(id);
  }
}
