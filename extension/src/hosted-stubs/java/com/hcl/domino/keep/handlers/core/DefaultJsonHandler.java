package com.hcl.domino.keep.handlers.core;

import io.vertx.core.Future;
import io.vertx.core.MultiMap;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.RoutingContext;

/** Hosted-CI stand-in. See {@link com.hcl.domino.keep.exceptions.KeepException}. */
public class DefaultJsonHandler {

  protected Future<JsonObject> prepareRequestBody(RoutingContext context, MultiMap headers) {
    return Future.succeededFuture(new JsonObject());
  }
}
