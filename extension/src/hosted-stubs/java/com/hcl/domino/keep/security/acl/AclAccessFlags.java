package com.hcl.domino.keep.security.acl;

/** Hosted-CI stand-in. See {@link com.hcl.domino.keep.exceptions.KeepException}. */
public enum AclAccessFlags {
  CreateDocuments,
  DeleteDocuments,
  CreatePrivateAgents,
  CreatePersonalFoldersViews,
  CreateSharedFoldersViews,
  CreateLotusScriptJavaScriptAgents,
  ReadPublicDocuments,
  WritePublicDocuments,
  ReplicateOrCopyDocuments
}
