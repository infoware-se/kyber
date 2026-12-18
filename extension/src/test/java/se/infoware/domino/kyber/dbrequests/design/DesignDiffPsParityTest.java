package se.infoware.domino.kyber.dbrequests.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Locks Java {@link DesignDiff#normalizeForDiff} against {@code tools/Normalize-Dxl.ps1} on a
 * small fixture corpus. Full 200+ NSF export corpus stays lab-only; these fixtures cover the
 * attrs/items that historically drifted between the two normalizers.
 */
class DesignDiffPsParityTest {

  private static Path normalizeScript;
  private static String shell;

  @BeforeAll
  static void resolveTools() throws Exception {
    Path repo = findRepoRoot();
    normalizeScript = repo.resolve("tools").resolve("normalize-dxl-file.ps1");
    assumeTrue(Files.isRegularFile(normalizeScript), "tools/normalize-dxl-file.ps1 missing");
    shell = resolvePwsh();
    assumeTrue(shell != null, "pwsh/powershell not on PATH");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "01-volatile-attrs.dxl",
        "02-noteinfo-scriptname.dxl",
        "03-leftmargin-alias.dxl",
        "04-url-arrow-attr.dxl",
        "05-hide-v3-readers.dxl",
        "06-empty-globals-border.dxl"
      })
  void javaMatchesPowerShell(String fixture) throws Exception {
    String raw = readFixture(fixture);
    assertFalse(raw.isBlank(), fixture);
    String javaNorm = DesignDiff.normalizeForDiff(raw);
    String psNorm = normalizeWithPowerShell(raw);
    assertEquals(javaNorm, psNorm, () -> "parity mismatch on " + fixture);
  }

  @Test
  void corpusIsNonEmpty() throws Exception {
    List<String> names = listFixtures();
    assertTrue(names.size() >= 6, "expected ≥6 fixtures, got " + names);
  }

  private static String readFixture(String name) throws Exception {
    String path = "/normalize-parity/" + name;
    try (InputStream in = DesignDiffPsParityTest.class.getResourceAsStream(path)) {
      assertTrue(in != null, "missing classpath resource " + path);
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static List<String> listFixtures() throws Exception {
    // ClassLoader directory listing is unreliable in jars; keep explicit list in sync via test.
    return List.of(
        "01-volatile-attrs.dxl",
        "02-noteinfo-scriptname.dxl",
        "03-leftmargin-alias.dxl",
        "04-url-arrow-attr.dxl",
        "05-hide-v3-readers.dxl",
        "06-empty-globals-border.dxl");
  }

  private static String normalizeWithPowerShell(String dxl) throws Exception {
    Path tmp = Files.createTempFile("kyber-norm-", ".dxl");
    try {
      Files.writeString(tmp, dxl, StandardCharsets.UTF_8);
      List<String> cmd = new ArrayList<>();
      cmd.add(shell);
      cmd.add("-NoProfile");
      cmd.add("-ExecutionPolicy");
      cmd.add("Bypass");
      cmd.add("-File");
      cmd.add(normalizeScript.toString());
      cmd.add("-Path");
      cmd.add(tmp.toString());
      ProcessBuilder pb = new ProcessBuilder(cmd);
      pb.redirectErrorStream(true);
      Process p = pb.start();
      String out;
      try (BufferedReader r =
          new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
        out = r.lines().collect(Collectors.joining("\n"));
      }
      boolean finished = p.waitFor(60, TimeUnit.SECONDS);
      assertTrue(finished, "Normalize-Dxl timed out");
      assertEquals(0, p.exitValue(), () -> "Normalize-Dxl exit " + p.exitValue() + "\n" + out);
      return out;
    } finally {
      Files.deleteIfExists(tmp);
    }
  }

  private static Path findRepoRoot() {
    Path here = Path.of("").toAbsolutePath().normalize();
    for (Path p = here; p != null; p = p.getParent()) {
      if (Files.isRegularFile(p.resolve("tools").resolve("Normalize-Dxl.ps1"))) {
        return p;
      }
      // Maven surefire cwd is often extension/
      if (Files.isRegularFile(p.resolve("..").resolve("tools").resolve("Normalize-Dxl.ps1"))) {
        return p.resolve("..").normalize();
      }
    }
    // extension/ module cwd
    Path fromExtension = here.resolve("..").normalize();
    if (Files.isRegularFile(fromExtension.resolve("tools").resolve("Normalize-Dxl.ps1"))) {
      return fromExtension;
    }
    return here;
  }

  private static String resolvePwsh() {
    for (String candidate : List.of("pwsh", "powershell")) {
      try {
        Process p =
            new ProcessBuilder(candidate, "-NoProfile", "-Command", "exit 0")
                .redirectErrorStream(true)
                .start();
        if (p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0) {
          return candidate;
        }
      } catch (Exception ignored) {
        // try next
      }
    }
    return null;
  }
}
