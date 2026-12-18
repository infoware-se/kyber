package se.infoware.domino.kyber.dbrequests.design;

import io.vertx.core.json.JsonObject;
import java.util.List;

/**
 * @deprecated Prefer {@link ExactTitleDedupFix} — Domino same-title UPSERT collapse applies to all
 *     design types. Kept as a thin delegate so older call sites / tests keep compiling.
 */
@Deprecated
final class SharedActionsDedupFix {

  private SharedActionsDedupFix() {}

  static List<JsonObject> prepareBatch(List<JsonObject> elements) {
    return ExactTitleDedupFix.prepareBatch(elements);
  }

  static int actionCount(String dxl) {
    return ExactTitleDedupFix.actionCount(dxl);
  }
}
