package com.shimi.gogoscrum.delivery;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BailianPublisherTest {
  @TempDir Path dir;
  private final String text = "KB_WORKSPACE=test\nKB_CHAT_ID=aid-test\nDASHSCOPE_API_KEY=fake-secret-123\n";

  @Test void malformedSourcesCannotPublish() throws Exception {
    for (String data : new String[]{"", text+"KB_WORKSPACE=duplicate", text+"OTHER=x",
        text.replace("aid-test", "test"), text.replace("fake-secret-123", "sk-xxxx")})
      assertThrows(ApiProblem.class, () -> BailianStartup.parse(data));
    var config = BailianStartup.parse("\ufeff# file\r\n"+text);
    assertArrayEquals(text.getBytes(), config.bytes());
    assertFalse(config.toString().contains("secret"));
    assertEquals("disabled", new BailianPublisher(null, 0, dir.toString()).state(1));
  }

  @Test void oneWayCache() throws Exception {
    org.junit.jupiter.api.Assumptions.assumeTrue(dir.getFileSystem().supportedFileAttributeViews().contains("posix"));
    Path path = dir.resolve("bailian.env");
    var config = BailianStartup.parse(text).bytes();
    assertTrue(BailianPublisher.publish(path, config));
    assertFalse(BailianPublisher.publish(path, config));
    assertEquals("rw-r-----", PosixFilePermissions.toString(Files.getPosixFilePermissions(path)));
    var changed = BailianStartup.parse(text.replace("aid-test", "aid-updated")).bytes();
    try (var in = Files.newInputStream(path)) {
      assertTrue(BailianPublisher.publish(path, changed));
      assertArrayEquals(config, in.readAllBytes());
    }
    assertArrayEquals(changed, Files.readAllBytes(path));
    assertThrows(ApiProblem.class, () -> BailianStartup.contents(
        new BailianStartup.Source(1, "link", Files.createSymbolicLink(dir.resolve("link"), path))));
    assertArrayEquals(changed, Files.readAllBytes(path));
  }
}
