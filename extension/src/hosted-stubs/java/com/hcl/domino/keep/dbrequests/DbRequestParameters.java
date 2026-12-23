package com.hcl.domino.keep.dbrequests;

import com.hcl.domino.data.Database;
import io.vertx.core.json.JsonObject;

/** Hosted-CI stand-in. See {@link com.hcl.domino.keep.exceptions.KeepException}. */
public class DbRequestParameters<T> {

  public final JsonObject incoming;
  public final Database db;
  public final KeepJnxSession session;

  public DbRequestParameters(KeepJnxSession session, Database db, JsonObject incoming) {
    this.session = session;
    this.db = db;
    this.incoming = incoming;
  }

  public Database db() {
    return db;
  }

  public KeepJnxSession session() {
    return session;
  }

  public T emit(T value) {
    return value;
  }
}
