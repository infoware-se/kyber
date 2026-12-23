package com.hcl.domino.keep.security.acl;

import com.hcl.domino.security.AclLevel;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Hosted-CI stand-in. See {@link com.hcl.domino.keep.exceptions.KeepException}. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface MinimumAcl {
  AclLevel value();

  boolean allowPublicRead() default false;

  boolean allowPublicWrite() default false;
}
