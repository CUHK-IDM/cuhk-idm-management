package com.shimi.gogoscrum.delivery;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** GitHub.com only. Credentials, response bodies and upstream error messages never go to clients. */
@Service
public class GitHubClient {
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String NAME = "[a-z0-9][a-z0-9-]{0,38}/[a-z0-9_.-]{1,100}";
  private static final Pattern LINK = Pattern.compile(
      "(?i)^https?://github[.]com/(" + NAME + ")/commit/([a-f0-9]{7,40})/?(?:[?#].*)?$");
  record Link(String repo, String ref) {}
  record Repo(long project, String name, long id, long installation, boolean restricted) {}
  private record Token(String value, Instant until) {}
  static class Failure extends RuntimeException {
    final String state;
    final long delay;
    Failure(String state, long delay) {
      super(state);
      this.state = state;
      this.delay = delay;
    }
  }

  static boolean valid(String name) {
    return name != null && name.matches(NAME) && !name.endsWith("/.") && !name.endsWith("/..");
  }

  static Link parse(String url) {
    if (url == null) return null;
    var match = LINK.matcher(url);
    if (!match.matches()) return null;
    String repo = match.group(1).toLowerCase(Locale.ROOT);
    return valid(repo) ? new Link(repo, match.group(2).toLowerCase(Locale.ROOT)) : null;
  }

  private final HttpClient http;
  private final JsonNode config;
  private final Map<String,Token> tokens = new ConcurrentHashMap<>();
  private final Map<Long,Instant> cooldown = new ConcurrentHashMap<>();
  private record Check(Instant until, String error) {}
  private final Map<Repo,Check> publicChecks = new ConcurrentHashMap<>();
  private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(GitHubClient.class);

  public GitHubClient(@Value("${delivery.github.config:}") String path,
                      @Value("${delivery.github.proxy:}") String proxy) throws IOException {
    config = path.isBlank() ? JSON.createObjectNode() : JSON.readTree(Files.readString(Path.of(path)));
    var builder = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4))
        .followRedirects(HttpClient.Redirect.NEVER).version(HttpClient.Version.HTTP_1_1);
    if (!proxy.isBlank()) {
      var uri = URI.create(proxy);
      if (!"http".equals(uri.getScheme()) || uri.getHost() == null || uri.getPort() < 1)
        throw new IllegalArgumentException("GitHub 代理应为 http://主机:端口");
      builder.proxy(ProxySelector.of(new InetSocketAddress(uri.getHost(),uri.getPort())));
    }
    http = builder.build();
  }

  long installation(long project, String repo) {
    return config.path("projects").path(String.valueOf(project)).path(repo).asLong(0);
  }

  private static String b64(byte[] bytes) {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  private String jwt() {
    try {
      var pem = Files.readString(Path.of(config.path("privateKeyFile").asText()))
          .replace("-----BEGIN PRIVATE KEY-----","").replace("-----END PRIVATE KEY-----","")
          .replaceAll("\\s","");
      var key = KeyFactory.getInstance("RSA").generatePrivate(
          new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));
      long now = Instant.now().getEpochSecond();
      var header = b64(JSON.writeValueAsBytes(Map.of("alg","RS256","typ","JWT")));
      var claims = b64(JSON.writeValueAsBytes(Map.of("iat",now-60,"exp",now+540,
          "iss",config.path("clientId").asText())));
      var signer = Signature.getInstance("SHA256withRSA");
      signer.initSign(key);
      signer.update((header+"."+claims).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
      return header+"."+claims+"."+b64(signer.sign());
    } catch (Exception ex) {
      throw new Failure("AUTH",0);
    }
  }

  private synchronized String token(long installation, String repo) {
    String key = installation + "/" + repo;
    var cached = tokens.get(key);
    if (cached != null && cached.until.isAfter(Instant.now())) return cached.value;
    var body = JSON.createObjectNode();
    body.putArray("repositories").add(repo.split("/")[1]);
    body.putObject("permissions").put("contents","read");
    var response = request("/app/installations/"+installation+"/access_tokens",jwt(),body,installation);
    try {
      var token = new Token(response.required("token").asText(),
          Instant.parse(response.required("expires_at").asText()).minusSeconds(90));
      tokens.put(key,token);
      return token.value;
    } catch (RuntimeException ex) {
      throw new Failure("AUTH",0);
    }
  }

  private static long seconds(String value, long fallback) {
    try { return Long.parseLong(value); } catch (NumberFormatException ex) { return fallback; }
  }

  static Failure failure(int status, HttpHeaders headers) {
    if (status == 429 || status == 403 && (headers.firstValue("retry-after").isPresent()
        || "0".equals(headers.firstValue("x-ratelimit-remaining").orElse("")))) {
      long reset = seconds(headers.firstValue("x-ratelimit-reset").orElse(""),0)
          - Instant.now().getEpochSecond() + 2;
      long wait = seconds(headers.firstValue("retry-after").orElse(""),Math.max(reset,60));
      return new Failure("LIMIT",Math.clamp(wait,1,86400));
    }
    return switch (status) {
      case 401 -> new Failure("AUTH",0);
      case 403 -> new Failure("DENIED",60);
      case 404,409,422 -> new Failure("MISSING",0);
      default -> new Failure("UNAVAILABLE",30);
    };
  }

  JsonNode request(String path, String credential, JsonNode body, long scope) {
    long wait = cooldown.getOrDefault(scope,Instant.EPOCH).getEpochSecond() - Instant.now().getEpochSecond();
    if (wait > 0) throw new Failure("LIMIT",wait);
    try {
      var builder = HttpRequest.newBuilder(URI.create("https://api.github.com"+path))
          .timeout(Duration.ofSeconds(10)).header("Accept","application/vnd.github+json")
          .header("X-GitHub-Api-Version","2022-11-28").header("User-Agent","FrontMind-Management");
      if (credential != null) builder.header("Authorization","Bearer "+credential);
      if (body != null) builder.POST(HttpRequest.BodyPublishers.ofString(body.toString()))
          .header("Content-Type","application/json");
      HttpResponse<String> res;
      try {
        res = http.send(builder.build(),HttpResponse.BodyHandlers.ofString());
      } catch (IOException ex) {
        if (body != null || ex instanceof HttpTimeoutException) throw ex;
        // Only retry an idempotent read once after a dropped connection.
        res = http.send(builder.build(),HttpResponse.BodyHandlers.ofString());
      }
      if (res.statusCode() != (body == null ? 200 : 201)) {
        var failure = failure(res.statusCode(),res.headers());
        if (failure.state.equals("LIMIT"))
          cooldown.merge(scope,Instant.now().plusSeconds(failure.delay), (a,b) -> a.isAfter(b) ? a : b);
        LOG.warn("GitHub API status={} state={} retrySeconds={}",res.statusCode(),failure.state,failure.delay);
        throw failure;
      }
      var result = JSON.readTree(res.body());
      if (result == null || (!result.isObject() && !result.isArray())) throw new Failure("UNAVAILABLE",30);
      return result;
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new Failure("UNAVAILABLE",30);
    } catch (IOException ex) {
      LOG.warn("GitHub API transport failure type={}", ex.getClass().getSimpleName());
      throw new Failure("UNAVAILABLE",30);
    }
  }

  private JsonNode get(Repo repo, String suffix) {
    if (!valid(repo.name) || installation(repo.project,repo.name) != repo.installation)
      throw new Failure("AUTH",0);
    String path = "/repos/"+repo.name+suffix;
    if (repo.installation == 0) return request(path,null,null,0);
    for (int attempt=0; ; attempt++) {
      var bearer = token(repo.installation,repo.name);
      try {
        return request(path,bearer,null,repo.installation);
      } catch (Failure ex) {
        if (!"AUTH".equals(ex.state) || attempt > 0) throw ex;
        tokens.remove(repo.installation+"/"+repo.name);
      }
    }
  }

  private Repo lookup(long p, String name) {
    long install = installation(p,name);
    var result = get(new Repo(p,name,0,install,false),"");
    long id = result.path("id").asLong();
    if (id <= 0 || !name.equalsIgnoreCase(result.path("full_name").asText()))
      throw new Failure("MISSING",0);
    boolean restricted = result.path("private").asBoolean(true)
        || !"public".equals(result.path("visibility").asText());
    if (restricted && install == 0) throw new Failure("DENIED",0);
    return new Repo(p,name,id,install,restricted);
  }

  Repo inspect(long p, String name) {
    var repo = lookup(p,name);
    if (repo.installation == 0)
      publicChecks.put(repo,new Check(Instant.now().plusSeconds(120), null));
    return repo;
  }

  void verify(Repo repo) {
    if (installation(repo.project,repo.name) != repo.installation) throw new Failure("AUTH",0);
    if (repo.installation != 0 || repo.restricted) {
      if (!repo.equals(lookup(repo.project,repo.name))) throw new Failure("DENIED",0);
      return;
    }

    // The summary, drawer and multiple viewers can arrive together after expiry.
    // Share only anonymous visibility checks, never a user's private access decision.
    publicChecks.entrySet().removeIf(e -> e.getValue().until.isBefore(Instant.now()));
    Check check = publicChecks.compute(repo, (key, prev) -> {
      if (prev != null && prev.until.isAfter(Instant.now())) return prev;
      try {
        if (!repo.equals(lookup(repo.project,repo.name))) throw new Failure("DENIED",0);
        return new Check(Instant.now().plusSeconds(120),null);
      } catch (Failure ex) {
        return new Check(Instant.now().plusSeconds(Math.max(30,ex.delay)),ex.state);
      }
    });
    if (check.error != null)
      throw new Failure(check.error,Math.max(1,Duration.between(Instant.now(),check.until).toSeconds()+1));
  }

  void authorize(Repo repo, long uid) {
    if (!repo.restricted) {
      verify(repo);
      return;
    }
    var identity = config.path("users").path(String.valueOf(uid));
    String login = identity.path("login").asText("");
    long id = identity.path("id").asLong();
    if (!login.matches("[a-zA-Z0-9-]{1,39}") || id <= 0) throw new Failure("DENIED",0);
    verify(repo);
    var access = get(repo,"/collaborators/"+login+"/permission");
    if (id != access.path("user").path("id").asLong()
        || !Set.of("admin","write","read","maintain","triage").contains(access.path("permission").asText()))
      throw new Failure("DENIED",0);
  }

  private static String firstLine(String value, int max) {
    var line = value.lines().findFirst().orElse("").strip();
    return line.substring(0,line.offsetByCodePoints(0,Math.min(max,line.codePointCount(0,line.length()))));
  }

  // Whitelist fields. In particular, never persist files, patches, signatures, or author emails.
  static JsonNode metadata(JsonNode json, String ref) {
    var sha = json.path("sha").asText("");
    if (!sha.matches("[0-9a-f]{40}") || !sha.startsWith(ref) || !json.path("commit").isObject())
      throw new Failure("MISSING",0);
    var commit = json.path("commit");
    var info = JSON.createObjectNode().put("sha",sha)
        .put("message",firstLine(commit.path("message").asText(""),240))
        .put("author",firstLine(commit.path("author").path("name").asText(""),100))
        .put("login",json.path("author").path("login").asText(""))
        .put("authorId",json.path("author").path("id").asText(""))
        .put("committer",json.path("committer").path("login").asText(""))
        .put("date",commit.path("committer").path("date").asText(""));
    for (String field : List.of("additions","deletions","total")) {
      var value = json.path("stats").path(field);
      if (value.isIntegralNumber()) info.put(field,value.asLong());
    }
    return info;
  }

  JsonNode profile(String login) {
    if (login.length()>39 || !login.matches("[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*")) throw new Failure("MISSING",0);
    var user = request("/users/"+login,null,null,0);
    if (!login.equalsIgnoreCase(user.path("login").asText()) || user.path("id").asLong()<=0) throw new Failure("MISSING",0);
    if (!"User".equals(user.path("type").asText())) throw new Failure("NOT_PERSON",0);
    return user;
  }

  JsonNode recent(Repo repo, String branch, int limit) {
    verify(repo);
    var rows = get(repo, "/commits?sha="+URLEncoder.encode(branch,java.nio.charset.StandardCharsets.UTF_8)+"&per_page="+limit);
    if (!rows.isArray()) throw new Failure("UNAVAILABLE",30);
    return rows;
  }

  JsonNode fetch(Repo repo, String ref) {
    if (!ref.matches("[a-f0-9]{7,40}")) throw new Failure("MISSING",0);
    verify(repo);
    return metadata(get(repo,"/commits/"+ref+"?per_page=1"),ref);
  }
}
