package com.shimi.gogoscrum.delivery;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class ScheduledJobOwnerTest {
  @Test void onlyTheActiveReleaseRunsJobs(@TempDir Path temp) throws Exception {
    var file = temp.resolve("active");
    assertTrue(ScheduledJobOwner.active(null, file));
    assertFalse(ScheduledJobOwner.active("old", file));
    Files.writeString(file, "old\n");
    assertTrue(ScheduledJobOwner.active("old", file));
    assertFalse(ScheduledJobOwner.active("new", file));
    Files.writeString(file, "new\n");
    assertTrue(ScheduledJobOwner.active("new", file));
    assertFalse(ScheduledJobOwner.active("old", file));
  }
}
