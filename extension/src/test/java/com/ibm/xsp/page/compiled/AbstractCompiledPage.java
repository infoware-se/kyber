package com.ibm.xsp.page.compiled;

import javax.faces.component.UIComponent;
import javax.faces.component.UIViewRoot;
import javax.faces.context.FacesContext;

public abstract class AbstractCompiledPage {
  public AbstractCompiledPage(int pageIndex, ComponentInfo[] infos) {}

  protected void initViewRoot(UIViewRoot root) {}

  public abstract int getComponentForId(String id) throws NoSuchComponentException;

  public abstract UIComponent createComponent(
      int id, FacesContext context, UIComponent parent, PageExpressionEvaluator evaluator)
      throws NoSuchComponentException;

  public static class ComponentInfo {
    public static final ComponentInfo EMPTY_MARKUP = new ComponentInfo(true);
    public static final ComponentInfo EMPTY_NORMAL = new ComponentInfo(false);

    public ComponentInfo(boolean markup) {}

    public ComponentInfo(boolean markup, int[] children) {}
  }
}
