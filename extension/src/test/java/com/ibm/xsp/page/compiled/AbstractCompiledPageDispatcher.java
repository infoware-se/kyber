package com.ibm.xsp.page.compiled;

public abstract class AbstractCompiledPageDispatcher {
  public AbstractCompiledPageDispatcher() {}

  public AbstractCompiledPageDispatcher(String version) {}

  protected abstract AbstractCompiledPage createPage(int pageIndex);

  protected boolean isCustomControl() {
    return false;
  }
}
