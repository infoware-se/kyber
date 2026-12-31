package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.Test;

class RequestParamsTest {

  @Test
  void optionalNameDecodesAndTrimsBlankToNull() {
    assertNull(RequestParams.optionalName(new JsonObject()));
    assertNull(RequestParams.optionalName(new JsonObject().put("name", "  ")));
    assertEquals(
        "(SignatureOption)",
        RequestParams.optionalName(new JsonObject().put("name", "%28SignatureOption%29")));
  }

  @Test
  void requireTypeAcceptsNamedApiTypesOnly() throws Exception {
    assertEquals("subform", RequestParams.requireType(new JsonObject().put("type", "subform")));
    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () -> RequestParams.requireType(new JsonObject().put("type", "about")));
    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () -> RequestParams.requireType(new JsonObject().put("type", "designnote")));
  }

  @Test
  void optionalHideReadsClientAndKeepsHideAlias() throws Exception {
    assertNull(RequestParams.optionalHide(new JsonObject()));
    assertEquals("web", RequestParams.optionalHide(new JsonObject().put("client", "web")));
    assertEquals("web", RequestParams.optionalHide(new JsonObject().put("hide", "web")));
    assertEquals("", RequestParams.optionalHide(new JsonObject().put("client", "")));
    assertEquals(
        "notes",
        RequestParams.optionalHide(new JsonObject().put("client", "notes").put("hide", "NOTES")));
    assertThrows(
        KeepExceptionWrongDataRequest.class,
        () ->
            RequestParams.optionalHide(new JsonObject().put("client", "web").put("hide", "notes")));
  }
}
