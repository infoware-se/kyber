package com.hcl.domino.keep.dbrequests;

import com.hcl.domino.DominoClient;
import com.hcl.domino.data.Database;
import com.hcl.domino.dxl.DxlImporter;
import com.hcl.domino.keep.exceptions.KeepException;
import com.hcl.domino.keep.exceptions.KeepExceptionInsufficientAccess;
import com.hcl.domino.keep.security.acl.AclAccessFlags;
import com.hcl.domino.security.AclLevel;
import com.hcl.domino.security.ServerAclType;
import java.util.Set;

/** Hosted-CI stand-in. See {@link com.hcl.domino.keep.exceptions.KeepException}. */
public class KeepJnxSession implements AutoCloseable {

  @Override
  public void close() {}

  public DominoClient getClient() {
    return null;
  }

  public String getUserName() {
    return "";
  }

  public void validateServerAcl(ServerAclType type) throws KeepExceptionInsufficientAccess {}

  public DxlImporter getDxlImporter() {
    return null;
  }

  public Database getDatabaseDomino(String path) throws KeepExceptionInsufficientAccess {
    return null;
  }

  public Database getDatabaseDomino(
      String path, AclLevel level, Set<AclAccessFlags> flags, Set<String> roles)
      throws KeepException {
    return null;
  }
}
