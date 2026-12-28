package com.shimi.gogoscrum.delivery;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** One-way local delivery to the MissGel gateway. No browser session or member token involved. */
@Service
class BailianPublisher {
  private final DeveloperFiles files;
  private final long project;
  private final Path target;
  private boolean failing;

  BailianPublisher(DeveloperFiles files, @Value("${MISSGEL_BAILIAN_PROJECT:0}") long project,
      @Value("${MISSGEL_BAILIAN_DIRECTORY:/srv/missgel-bailian}") String directory) {
    this.files = files;
    this.project = project;
    this.target = Path.of(directory, "bailian.env");
  }

  private byte[] current() {
    return BailianStartup.contents(BailianStartup.source(files, project)).bytes();
  }

  private static boolean matches(Path path, byte[] data) throws IOException {
    if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return false;
    try (var in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
      return Arrays.equals(data, in.readNBytes(BailianStartup.LIMIT + 1));
    }
  }

  String state(long p) {
    if (project <= 0 || p != project) return "disabled";
    try {
      return matches(target, current()) ? "synced" : "pending";
    } catch (ApiProblem invalid) {
      return "invalid";
    } catch (IOException unavailable) {
      return "pending";
    }
  }

  static boolean publish(Path path, byte[] data) throws IOException {
    if (matches(path, data)) return false;
    // The setgid directory gives new files the gateway's read-only group.
    Path temp = Files.createTempFile(path.getParent(), ".pending-", ".tmp",
        PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
    try {
      Files.write(temp, data, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
      Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-r-----"));
      Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      return true;
    } finally {
      Files.deleteIfExists(temp);
    }
  }

  @Scheduled(initialDelay = 15000, fixedDelay = 60000)
  public void sync() {
    refresh(project);
  }

  synchronized void refresh(long p) {
    if (project <= 0 || p != project || !ScheduledJobOwner.active()) return;
    try {
      byte[] config = current();
      if (!ScheduledJobOwner.active()) return;
      if (publish(target, config) || failing)
        LoggerFactory.getLogger(BailianPublisher.class).info("MissGel Bailian configuration synchronized");
      failing = false;
    } catch (IOException | RuntimeException failure) {
      if (!failing) warn(failure instanceof ApiProblem problem ? problem.code : "unavailable");
      failing = true;
    }
  }

  static void warn(String reason) {
    LoggerFactory.getLogger(BailianPublisher.class)
        .warn("MissGel Bailian synchronization issue ({}), retrying on next cycle", reason);
  }
}
