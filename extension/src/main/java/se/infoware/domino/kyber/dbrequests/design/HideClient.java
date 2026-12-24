package se.infoware.domino.kyber.dbrequests.design;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Designer client hide fingerprint. DXL {@code hide=} uses {@code notes}/{@code web}/{@code
 * mobile}; live notes store the same clients as {@code $Flags} {@code n}/{@code w}/{@code 1}.
 */
final class HideClient {

  private HideClient() {}

  static String hideKey(String dxl) {
    if (dxl == null || dxl.isBlank()) {
      return "";
    }
    return normalizeHide(DxlScan.hideValue(dxl));
  }

  /**
   * Client names from {@code $Flags}. Version-hide digits ({@code 3}–{@code 9}) stay out of the
   * fingerprint so they do not collide with DXL {@code hide=} client lists.
   */
  static String hideFromFlags(String flags) {
    if (flags == null || flags.isEmpty()) {
      return "";
    }
    List<String> clients = new ArrayList<>(3);
    if (flags.indexOf('n') >= 0) {
      clients.add("notes");
    }
    if (flags.indexOf('w') >= 0) {
      clients.add("web");
    }
    if (flags.indexOf('1') >= 0) {
      clients.add("mobile");
    }
    return String.join(" ", clients);
  }

  static String normalizeHide(String raw) {
    if (raw == null || raw.isBlank()) {
      return "";
    }
    String[] parts = raw.trim().toLowerCase(Locale.ROOT).split("\\s+");
    List<String> clients = new ArrayList<>(parts.length);
    for (String p : parts) {
      if (!p.isEmpty() && !clients.contains(p)) {
        clients.add(p);
      }
    }
    return String.join(" ", clients);
  }

  /**
   * Rewrite {@code $Flags} client bits {@code n}/{@code w}/{@code 1} from a DXL {@code hide=}
   * fingerprint. Other flag characters stay in place.
   */
  static String flagsWithClientHide(String currentFlags, String hideKey) {
    String flags = currentFlags == null ? "" : currentFlags;
    StringBuilder kept = new StringBuilder(flags.length() + 3);
    for (int i = 0; i < flags.length(); i++) {
      char c = flags.charAt(i);
      if (c != 'n' && c != 'w' && c != '1') {
        kept.append(c);
      }
    }
    String hide = normalizeHide(hideKey);
    if (!hide.isEmpty()) {
      for (String client : hide.split(" ")) {
        if ("notes".equals(client)) {
          kept.append('n');
        } else if ("web".equals(client)) {
          kept.append('w');
        } else if ("mobile".equals(client)) {
          kept.append('1');
        }
      }
    }
    return kept.toString();
  }
}
