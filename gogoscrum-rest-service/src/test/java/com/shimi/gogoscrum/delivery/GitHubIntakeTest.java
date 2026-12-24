package com.shimi.gogoscrum.delivery;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class GitHubIntakeTest {
  @Test void personalAccountFormats() {
    for(String input: new String[]{"User-3"," @User-3 ","https://github.com/User-3/","https://GITHUB.COM/User-3"})
      assertEquals("User-3",GitHubCaptureApi.parseLogin(input));
    for(String input: new String[]{"", "user@example.com", "bad name", "张三", "foo_bar", "-dev", "dev-",
        "dev--one", "a".repeat(40), "https://github.com/dev/repo", "https://github.com/dev?x=1",
        "https://github.com.evil.org/user", "http://github.com/user", "https://github.com/@dev", "dev/"})
      assertThrows(RuntimeException.class,()->GitHubCaptureApi.parseLogin(input));
  }

  @Test void uniqueNumberOnly() {
    assertEquals(25,GitHubIntake.number("MALL","[MALL-T25] 修复权限","develop"));
    for(String message:new String[]{"25","[MALL-R25]","[DEV-T25]","[MALL-T1] [MALL-T2]","[MALL-T0]","[MALL-T100000000000]"})
      assertNull(GitHubIntake.number("MALL",message,"develop"));
    assertNull(GitHubIntake.number("MALL","[MALL-T25]","feature/MALL-T35"));
  }

  @Test void signedBytes() {
    String secret="It's a Secret to Everybody";
    String sig="sha256=757107ea0eb2509fc211221cce984b8a37570b6d7586c22c46f4379c8b043e17";
    byte[] body="Hello, World!".getBytes(StandardCharsets.UTF_8);
    assertTrue(GitHubHook.signed(secret,body,sig));
    assertFalse(GitHubHook.signed(secret,new byte[0],sig));
    assertFalse(GitHubHook.signed(secret,body,null));
    assertFalse(GitHubHook.signed("other",body,sig));
  }
}
