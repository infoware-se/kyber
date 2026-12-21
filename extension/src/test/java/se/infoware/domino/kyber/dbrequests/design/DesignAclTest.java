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
  void parseMaxInternetAccessReadsRootLevel() throws Exception {
    String dxl =
        """
        <acl xmlns='http://www.lotus.com/dxl' maxinternetaccess='reader'>
        <aclentry name='-Default-' default='true' level='noaccess'/>
        <aclentry name='LocalDomainServers' type='servergroup' level='manager'/>
        </acl>
        """;
    var root = DesignDxl.parseAclRoot(dxl);
    assertEquals(AclLevel.READER, DesignAcl.parseMaxInternetAccess(root));
  }

  @Test
  void parseMaxInternetAccessReturnsNullWhenAbsent() throws Exception {
    String dxl =
        """
        <acl xmlns='http://www.lotus.com/dxl'>
        <aclentry name='-Default-' default='true' level='noaccess'/>
        <aclentry name='LocalDomainServers' type='servergroup' level='manager'/>
        </acl>
        """;
    var root = DesignDxl.parseAclRoot(dxl);
    assertEquals(null, DesignAcl.parseMaxInternetAccess(root));
  }

  @Test
  void parseDxlEntriesReadsNameLevelAndType() throws Exception {
    String dxl =
        """
        <acl xmlns='http://www.lotus.com/dxl' adminserver='CN=Dantooine/O=onInfoware'>
        <aclentry name='-Default-' default='true' level='noaccess' deletedocs='false'/>
        <aclentry name='LocalDomainServers' type='servergroup' level='manager' deletedocs='true'/>
        <aclentry name='CN=Mathias Blom/O=Infoware' type='person' level='manager' deletedocs='true'/>
        </acl>
        """;
    var root = DesignDxl.parseAclRoot(dxl);
    var entries = DesignAcl.parseDxlEntries(root);
    assertEquals(3, entries.size());
    assertEquals("-Default-", entries.get(0).name());
    assertEquals(AclLevel.NOACCESS, entries.get(0).level());
    assertTrue(entries.get(0).flags().contains(AclFlag.NODELETE));
    assertEquals("LocalDomainServers", entries.get(1).name());
    assertTrue(entries.get(1).flags().contains(AclFlag.SERVER));
    assertTrue(entries.get(1).flags().contains(AclFlag.GROUP));
    assertEquals(AclLevel.MANAGER, entries.get(2).level());
    assertTrue(entries.get(2).flags().contains(AclFlag.PERSON));
  }

  @Test
  void parseDxlEntriesReadsCreateFlags() throws Exception {
    String dxl =
        """
        <acl xmlns='http://www.lotus.com/dxl'>
        <aclentry name='-Default-' default='true' level='noaccess'/>
        <aclentry name='LocalDomainServers' type='servergroup' level='manager'/>
        <aclentry name='$DB_Editors' type='persongroup' level='editor' deletedocs='true'
          createlsjavaagents='true' createpersonalagents='true' createpersonalviews='true'
          createsharedviews='true'/>
        <aclentry name='$DB_Authors' type='persongroup' level='author' createdocs='false'/>
        </acl>
        """;
    var root = DesignDxl.parseAclRoot(dxl);
    var entries = DesignAcl.parseDxlEntries(root);
    assertEquals(4, entries.size());
    assertTrue(entries.get(2).flags().contains(AclFlag.CREATE_LOTUSSCRIPT));
    assertTrue(entries.get(2).flags().contains(AclFlag.CREATE_PRAGENT));
    assertTrue(entries.get(2).flags().contains(AclFlag.CREATE_PRFOLDER));
    assertTrue(entries.get(2).flags().contains(AclFlag.CREATE_FOLDER));
    assertTrue(entries.get(3).flags().contains(AclFlag.AUTHOR_NOCREATE));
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
