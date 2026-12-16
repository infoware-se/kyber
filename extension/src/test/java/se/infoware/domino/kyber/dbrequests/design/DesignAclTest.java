package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hcl.domino.keep.exceptions.KeepExceptionWrongDataRequest;
import com.hcl.domino.security.AclFlag;
import com.hcl.domino.security.AclLevel;
import io.vertx.core.json.JsonArray;
import java.util.Collection;
import org.junit.jupiter.api.Test;

class DesignAclTest {

  @Test
  void parseLevelAcceptsCommonAliases() throws Exception {
    assertEquals(AclLevel.NOACCESS, DesignAcl.parseLevel("noaccess"));
    assertEquals(AclLevel.NOACCESS, DesignAcl.parseLevel("NOACCESS"));
    assertEquals(AclLevel.NOACCESS, DesignAcl.parseLevel("No Access"));
    assertEquals(AclLevel.NOACCESS, DesignAcl.parseLevel("no_access"));
    assertEquals(AclLevel.EDITOR, DesignAcl.parseLevel("editor"));
    assertEquals(AclLevel.MANAGER, DesignAcl.parseLevel("MANAGER"));
    assertEquals(AclLevel.AUTHOR, DesignAcl.parseLevel("author"));
  }

  @Test
  void parseLevelRejectsBlankAndUnknown() {
    assertThrows(KeepExceptionWrongDataRequest.class, () -> DesignAcl.parseLevel(null));
    assertThrows(KeepExceptionWrongDataRequest.class, () -> DesignAcl.parseLevel("  "));
    KeepExceptionWrongDataRequest bad =
        assertThrows(KeepExceptionWrongDataRequest.class, () -> DesignAcl.parseLevel("superuser"));
    assertTrue(bad.getMessage().contains("Unknown ACL level"));
  }

  @Test
  void parseFlagsAcceptsEnumNames() throws Exception {
    Collection<AclFlag> flags =
        DesignAcl.parseFlags(new JsonArray().add("person").add("AUTHOR_NOCREATE").add("no-delete"));
    assertTrue(flags.contains(AclFlag.PERSON));
    assertTrue(flags.contains(AclFlag.AUTHOR_NOCREATE));
    assertTrue(flags.contains(AclFlag.NODELETE));
    assertTrue(DesignAcl.parseFlags(null).isEmpty());
    assertTrue(DesignAcl.parseFlags(new JsonArray()).isEmpty());
  }

  @Test
  void parseFlagsRejectsUnknown() {
    KeepExceptionWrongDataRequest bad =
        assertThrows(
            KeepExceptionWrongDataRequest.class,
            () -> DesignAcl.parseFlags(new JsonArray().add("not_a_flag")));
    assertTrue(bad.getMessage().contains("Unknown ACL flag"));
  }

  @Test
  void protectedEntriesAreDetected() {
    assertTrue(DesignAcl.isProtectedEntry("-Default-"));
    assertTrue(DesignAcl.isProtectedEntry("-default-"));
    assertTrue(DesignAcl.isProtectedEntry("LocalDomainServers"));
    assertTrue(DesignAcl.isProtectedEntry("localdomainservers"));
    assertFalse(DesignAcl.isProtectedEntry("Anonymous"));
    assertFalse(DesignAcl.isProtectedEntry(null));
    assertFalse(DesignAcl.isProtectedEntry("  "));
  }

}
