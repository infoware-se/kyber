package com.hcl.domino.keep.dbrequests;

import com.hcl.domino.data.Database;
import com.hcl.domino.keep.exceptions.KeepException;
import io.vertx.core.json.JsonObject;

/** Hosted-CI stand-in. See {@link com.hcl.domino.keep.exceptions.KeepException}. */
public abstract class AsyncDominoJNXJson {

  public void accessControlCheck(KeepJnxSession session, Database db) throws KeepException {}

  public abstract void process(DbRequestParameters<JsonObject> request) throws Exception;
}
