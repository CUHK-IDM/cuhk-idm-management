package com.shimi.gogoscrum.delivery;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** A warming API may answer health checks, but must not run the active site's jobs. */
public final class ScheduledJobOwner {
  private static final String RELEASE = System.getenv("MANAGEMENT_RELEASE_ID");

  private ScheduledJobOwner() {}

  public static boolean active() {
    return active(RELEASE, Path.of("/srv/schedule/active"));
  }

  static boolean active(String release, Path marker) {
    if (release == null) return true; // Standalone development and tests.
    try {
      return !release.isBlank() && release.equals(Files.readString(marker).trim());
    } catch (IOException unavailable) {
      return false;
    }
  }
}
