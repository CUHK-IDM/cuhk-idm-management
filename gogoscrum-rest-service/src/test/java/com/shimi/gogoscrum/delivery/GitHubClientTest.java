package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.GitHubClient.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.http.HttpHeaders;
import java.nio.file.*;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GitHubClientTest {
  static final ObjectMapper json = new ObjectMapper();
  static final String SHA = "0123456789abcdef0123456789abcdef01234567";

  @Test void privateLinksRedactedAcrossOutputTypes() {
    for (String path : List.of("/commit/abcdef0", "/pull/2", ".git", "/tree/main", "/blob/main/readme")) {
      var row = new HashMap<String,Object>();
      row.put("id","33");
      row.put("author_id","4");
      row.put("url","https://GitHub.com/Org/Repo"+path+"?x=1#diff");
      row.put("title","sensitive");
      row.put("github_repo","org/repo");
      row.put("github_ref","abcdef0");
      assertEquals("org/repo",OutputVisibility.repository(row.get("url")));
      OutputVisibility.redact(row);
      assertEquals(Map.of("id","33","author_id","4","restricted",true),row);
    }
    assertNull(OutputVisibility.repository("https://github.com.example.org/org/repo"));
    assertNull(OutputVisibility.repository("旧记录"));
  }

  @Test void onlyGithubCommitCoordinates() {
    assertEquals(new Link("org/my.repo","abcdef0"),parse("https://GitHub.com/Org/my.repo/commit/aBCdEf0?x=123#diff"));
    for (String url : List.of("https://github.com.example.org/o/r/commit/abcdef0",
        "https://github.com:9090/o/r/commit/abcdef0","https://github.com/o/../commit/abcdef0",
        "https://user@github.com/o/r/commit/abcdef0","https://github.com/o/r/commit/main",
        "https://github.com/o/r/commit/abcdef0/patch","https://github.com/o/r/pull/1",
        "https://github.com/o/%2e%2e/commit/01234567")) assertNull(parse(url));
  }

  @Test void summaryIsMinimalAndChecksSha() throws Exception {
    var raw = json.readTree("""
        {"sha":"0123456789abcdef0123456789abcdef01234567","author":null,
         "commit":{"author":{"name":"Test","email":"private"},"message":"修正筛选\\nbody",
         "committer":{"date":"2026-01-12T02:15:00Z"}},
         "stats":{"total":7,"additions":4,"deletions":3},"files":[{"patch":"diff"}]}
        """);
    var data = metadata(raw,"0123456");
    assertEquals("修正筛选",data.get("message").asText());
    assertEquals("Test",data.get("author").asText());
    assertEquals("",data.get("login").asText());
    assertEquals(7,data.get("total").asInt());
    assertFalse(data.toString().matches(".*(private|body|diff|email).*"));
    assertThrows(Failure.class,()->metadata(raw,"abcdef0"));
  }

  @Test void transientRetriesContinueAfterFourthFailureAndRespectCooldown() {
    var outage = new Failure("UNAVAILABLE",30);
    assertEquals(30,GitHubCommits.retrySeconds(outage,1));
    assertEquals(240,GitHubCommits.retrySeconds(outage,4));
    assertEquals(480,GitHubCommits.retrySeconds(outage,5));
    assertEquals(1800,GitHubCommits.retrySeconds(outage,1000));
    assertEquals(3900,GitHubCommits.retrySeconds(new Failure("LIMIT",3900),9));
    assertEquals(21600,GitHubCommits.retrySeconds(new Failure("MISSING",0),1));
    assertEquals(3600,GitHubCommits.retrySeconds(new Failure("AUTH",0),1));
  }

  @Test void concurrentPublicReadersShareSuccessAndOutage() throws Exception {
    var calls = new java.util.concurrent.atomic.AtomicInteger();
    GitHubClient client = new GitHubClient("","") {
      @Override JsonNode request(String path,String credential,JsonNode body,long scope) {
        calls.incrementAndGet();
        if (path.endsWith("offline")) throw new Failure("UNAVAILABLE",30);
        return json.valueToTree(Map.of("id",456,"full_name","org/repo","visibility","public","private",false));
      }
    };
    var repo = new Repo(123,"org/repo",456,0,false);
    var offline = new Repo(123,"org/offline",457,0,false);
    try (var workers = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
      var tasks = new ArrayList<java.util.concurrent.Future<?>>();
      for(int i=0;i<20;i++) tasks.add(workers.submit(() -> {
        client.authorize(repo,7);
        var failure = assertThrows(Failure.class,()->client.authorize(offline,7));
        assertEquals("UNAVAILABLE",failure.state);
        assertTrue(failure.delay>0);
      }));
      for (var t : tasks) t.get();
    }
    assertEquals(2,calls.get());
  }

  @Test void retryAfterTakesPrecedence() {
    var headers = HttpHeaders.of(Map.of("Retry-After",List.of("80")),(k,v)->true);
    assertEquals(80,failure(429,headers).delay);
    assertEquals("LIMIT",failure(403,headers).state);
    assertEquals(0,failure(404,headers).delay);
    assertEquals("AUTH",failure(401,headers).state);
    assertTrue(failure(503,headers).delay > 0);
  }

  @Test void scopedAppAndVerifiedReader(@TempDir Path dir) throws Exception {
    var key = KeyPairGenerator.getInstance("RSA").generateKeyPair().getPrivate().getEncoded();
    Path pem = dir.resolve("test.pem");
    Files.writeString(pem,Base64.getEncoder().encodeToString(key));
    Path settings = dir.resolve("config.json");
    json.writeValue(settings.toFile(),Map.of("clientId","test","privateKeyFile",pem.toString(),
        "projects",Map.of("123",Map.of("org/repo",456)),
        "users",Map.of("7",Map.of("id",9,"login","alice"),"8",Map.of("id",10,"login","alice"))));
    class Fake extends GitHubClient {
      int tokens;
      boolean revoked;
      Fake() throws IOException { super(settings.toString(),""); }
      @Override JsonNode request(String path,String auth,JsonNode body,long scope) {
        assertEquals(456,scope);
        if (path.startsWith("/app/")) {
          assertEquals("/app/installations/456/access_tokens",path);
          assertEquals(3,auth.split("[.]").length);
          assertEquals("read",body.at("/permissions/contents").asText());
          assertEquals("repo",body.at("/repositories/0").asText());
          return json.createObjectNode().put("token","test"+(++tokens))
              .put("expires_at",Instant.now().plusSeconds(3600).toString());
        }
        if (auth.equals("test1")) throw new Failure("AUTH",0);
        assertEquals("test2",auth);
        if (path.equals("/repos/org/repo")) return json.createObjectNode()
            .put("id",321).put("full_name","org/repo").put("private",true);
        if (path.equals("/repos/org/repo/collaborators/alice/permission"))
          return json.valueToTree(Map.of("user",Map.of("id",9),"permission",revoked?"none":"read"));
        assertEquals("/repos/org/repo/commits/0123456?per_page=1",path);
        return json.valueToTree(Map.of("sha",SHA,"commit",Map.of("message","ok")));
      }
    }
    Fake client = new Fake();
    var repo = client.inspect(123,"org/repo");
    assertTrue(repo.restricted());
    assertEquals(2,client.tokens);
    assertEquals(SHA,client.fetch(repo,"0123456").get("sha").asText());
    client.authorize(repo,7);
    assertThrows(Failure.class,()->client.authorize(repo,8));
    assertThrows(Failure.class,()->client.authorize(repo,77));
    assertThrows(Failure.class,()->client.verify(new Repo(999,"org/repo",321,456,true)));
    assertThrows(Failure.class,()->client.verify(new Repo(123,"org/repo",999,456,true)));
    client.revoked = true;
    assertThrows(Failure.class,()->client.authorize(repo,7));
    assertEquals(2,client.tokens);
  }
}
