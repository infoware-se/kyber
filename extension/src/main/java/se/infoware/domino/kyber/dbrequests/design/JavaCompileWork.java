package se.infoware.domino.kyber.dbrequests.design;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Owner-only work directories and the shared {@code javac} launch used by Java design compile and
 * XPage compile.
 */
final class JavaCompileWork {

  private static final Set<PosixFilePermission> DIR_PERMS =
      EnumSet.of(
          PosixFilePermission.OWNER_READ,
          PosixFilePermission.OWNER_WRITE,
          PosixFilePermission.OWNER_EXECUTE);
  private static final Set<PosixFilePermission> FILE_PERMS =
      EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);

  private JavaCompileWork() {}

  static Path tempDirectory(String prefix) throws IOException {
    Path dir = unique(prefix);
    if (posix(dir)) {
      Files.createDirectory(dir, ownerDir());
    } else {
      Files.createDirectory(dir);
    }
    return dir;
  }

  static Path tempFile(String prefix, String suffix) throws IOException {
    Path file = unique(prefix + suffix);
    if (posix(file)) {
      Files.createFile(file, ownerFile());
    } else {
      Files.createFile(file);
    }
    return file;
  }

  static Path createDirectory(Path dir) throws IOException {
    if (dir == null) {
      throw new IOException("Compile path is missing");
    }
    if (Files.notExists(dir)) {
      if (posix(dir)) {
        Files.createDirectory(dir, ownerDir());
      } else {
        Files.createDirectory(dir);
      }
    } else if (posix(dir)) {
      Files.setPosixFilePermissions(dir, DIR_PERMS);
    }
    return dir;
  }

  static Path inside(Path work, String fileName) throws IOException {
    if (work == null || fileName == null || fileName.isBlank()) {
      throw new IOException("Compile path is missing");
    }
    Path root = work.toAbsolutePath().normalize();
    Path file = root.resolve(fileName).normalize();
    if (!file.startsWith(root)) {
      throw new IOException("Compile path escaped the work directory");
    }
    return file;
  }

  static void writeSource(Path file, String source) throws IOException {
    if (posix(file)) {
      if (!Files.exists(file)) {
        Files.createFile(file, ownerFile());
      } else {
        Files.setPosixFilePermissions(file, FILE_PERMS);
      }
    }
    Files.writeString(file, source, StandardCharsets.UTF_8);
    if (posix(file)) {
      Files.setPosixFilePermissions(file, FILE_PERMS);
    }
  }

  static void runJavac(Path work, List<String> command) throws IOException, InterruptedException {
    Process process = new ProcessBuilder(command).directory(work.toFile()).start();
    String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
    if (!process.waitFor(60, TimeUnit.SECONDS)) {
      process.destroyForcibly();
      throw new IOException("javac timed out");
    }
    if (process.exitValue() != 0) {
      throw new IOException("javac failed: " + stderr.trim());
    }
  }

  static Map<String, byte[]> classFiles(Path work) throws IOException {
    Map<String, byte[]> classes = new LinkedHashMap<>();
    try (var stream = Files.walk(work)) {
      for (Path path : stream.filter(p -> p.getFileName().toString().endsWith(".class")).toList()) {
        classes.put(work.relativize(path).toString().replace('\\', '/'), Files.readAllBytes(path));
      }
    }
    return classes;
  }

  static void deleteTree(Path root) {
    if (root == null || !Files.exists(root)) {
      return;
    }
    try (var stream = Files.walk(root)) {
      stream
          .sorted((a, b) -> b.compareTo(a))
          .forEach(path -> {
            try {
              Files.deleteIfExists(path);
            } catch (IOException ignored) {
              // Temp cleanup is best-effort.
            }
          });
    } catch (IOException ignored) {
      // Temp cleanup is best-effort.
    }
  }

  private static Path unique(String prefix) {
    String safe = prefix == null || prefix.isBlank() ? "kyber-" : prefix;
    return Path.of(System.getProperty("java.io.tmpdir"), safe + UUID.randomUUID());
  }

  private static boolean posix(Path path) {
    return path.getFileSystem().supportedFileAttributeViews().contains("posix");
  }

  private static FileAttribute<Set<PosixFilePermission>> ownerDir() {
    return PosixFilePermissions.asFileAttribute(DIR_PERMS);
  }

  private static FileAttribute<Set<PosixFilePermission>> ownerFile() {
    return PosixFilePermissions.asFileAttribute(FILE_PERMS);
  }
}
