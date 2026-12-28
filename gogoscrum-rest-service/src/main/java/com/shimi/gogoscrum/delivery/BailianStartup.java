package com.shimi.gogoscrum.delivery;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** One trusted project file. Never expose arbitrary knowledge files to developer tokens. */
@RestController
public class BailianStartup {
  private final DeveloperFiles files;
  private final Access access;
  private final BailianPublisher publisher;

  public BailianStartup(DeveloperFiles files, Access access, BailianPublisher publisher) {
    this.files = files;
    this.access = access;
    this.publisher = publisher;
  }

  // A browser download uses the member's session. No token or secret in the URL.
  @Transactional
  @GetMapping("/projects/{p}/knowledge/startup/bailian")
  public ResponseEntity<byte[]> download(@PathVariable long p) {
    access.formal(p);
    Config config = read(files, p);
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"MissGEL.env\"")
        .header("X-Content-Type-Options", "nosniff")
        .contentType(MediaType.APPLICATION_OCTET_STREAM)
        .body(config.bytes());
  }

  static final int LIMIT = 8192;
  private static final Map<String, String> FIELDS =
      Map.of(
          "KB_WORKSPACE", "[A-Za-z0-9][A-Za-z0-9-]{0,62}",
          "KB_CHAT_ID", "aid-[A-Za-z0-9_-]{1,128}",
          "DASHSCOPE_API_KEY", "[A-Za-z0-9_.-]{10,512}");
  private static final Pattern LINE =
      Pattern.compile("([A-Z_]+)\\s*=\\s*([\"']?)([a-zA-Z0-9_.-]+)\\2");

  record Config(String KB_WORKSPACE, String KB_CHAT_ID, String DASHSCOPE_API_KEY) {
    byte[] bytes() {
      return ("KB_WORKSPACE=" + KB_WORKSPACE + "\nKB_CHAT_ID=" + KB_CHAT_ID
          + "\nDASHSCOPE_API_KEY=" + DASHSCOPE_API_KEY + "\n").getBytes(StandardCharsets.UTF_8);
    }
    @Override public String toString() { return "BailianStartup[redacted]"; }
  }

  private static ApiProblem invalid() {
    return new ApiProblem(422, "STARTUP_INVALID", "", "请项目经理核对 MissGEL.env 的来源、格式和三项百炼配置");
  }

  static Config parse(String data) {
    var values = new HashMap<String, String>();
    for (String raw : data.replaceFirst("^\\uFEFF", "").lines().toList()) {
      String line = raw.strip();
      if (line.isEmpty() || line.startsWith("#")) continue;
      var m = LINE.matcher(line);
      if (!m.matches()) throw invalid();
      String key = m.group(1), value = m.group(3);
      if (!FIELDS.containsKey(key)
          || !value.matches(FIELDS.get(key))
          || value.matches("(?i).*replace.*|(?i)(?:aid-|ws-|sk-)?x{4,}")
          || values.putIfAbsent(key, value) != null) throw invalid();
    }
    if (!values.keySet().equals(FIELDS.keySet())) throw invalid();
    return new Config(values.get("KB_WORKSPACE"), values.get("KB_CHAT_ID"), values.get("DASHSCOPE_API_KEY"));
  }

  static Config read(DeveloperFiles files, long p) {
    Source source = source(files, p);
    Config config = contents(source);
    files.d.log("BAILIAN_CONFIG_READ", source.id());
    return config;
  }

  record Source(long id, String path, Path target) {}

  static Source source(DeveloperFiles files, long p) {
    var d = files.d;
    if (!d.any("SELECT 1 FROM project WHERE id=? AND deleted=0 AND code='MGL'", p))
      throw DeveloperApi.missing();
    var rows = d.db.queryForList("""
        SELECT f.id,f.full_path,f.storage_provider,
          (u.enabled=1 AND (u.admin=1 OR m.role='OWNER' OR EXISTS (
             SELECT 1 FROM project_member_role r WHERE r.member_id=m.id AND r.role='PM'
          ))) AS trusted
        FROM file dir LEFT JOIN file f ON f.project_id=dir.project_id AND f.parent_id=dir.id
          AND f.target_type='PROJECT_FILE' AND f.folder=0 AND BINARY f.name='MissGEL.env'
        LEFT JOIN user u ON u.id=f.created_by_user_id
        LEFT JOIN project_member m ON m.user_id=u.id AND m.project_id=f.project_id
        WHERE dir.project_id=? AND dir.folder=1 AND dir.parent_id IS NULL
          AND dir.target_type='PROJECT_FILE' AND BINARY dir.name='05 部署运维'
        LIMIT 2
        """, p);
    if (rows.size() > 1)
      throw new ApiProblem(409, "STARTUP_AMBIGUOUS", "", "部署运维目录或启动配置重名，请项目经理处理");
    if (rows.isEmpty() || rows.getFirst().get("id") == null) throw DeveloperApi.missing();
    var row = rows.getFirst();
    String path = Objects.toString(row.get("full_path"), "");
    String folder = "projects/" + p + "/project_file";
    if (!"1".equals(String.valueOf(row.get("trusted")))
        || !"LOCAL".equals(row.get("storage_provider"))
        || !path.matches("/" + folder + "/[a-zA-Z0-9_-]+\\.env")) throw invalid();
    try {
      var target = files.base.resolve(path.substring(1));
      if (!target.getParent().toRealPath().equals(files.base.toRealPath().resolve(folder))) throw invalid();
      return new Source(Delivery.num(row.get("id")), path, target);
    } catch (IOException e) {
      throw invalid();
    }
  }

  static Config contents(Source source) {
    if (!Files.isRegularFile(source.target(), LinkOption.NOFOLLOW_LINKS)) throw invalid();
    try (var in = Files.newInputStream(source.target(), LinkOption.NOFOLLOW_LINKS)) {
        byte[] bytes = in.readNBytes(LIMIT + 1);
        if (bytes.length > LIMIT) throw invalid();
        return parse(new String(bytes, StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw invalid();
    }
  }

  @GetMapping("/projects/{p}/knowledge/startup/bailian/state")
  public Map<String, Object> state(@PathVariable long p) {
    var who = access.read(p);
    Delivery.allow(access.managesMembers(who));
    return Map.of("state", publisher.state(p));
  }

  @PostMapping("/projects/{p}/knowledge/startup/bailian/replace")
  @Transactional
  public void replace(@PathVariable long p, @RequestParam long id, @RequestParam String previous,
      @RequestParam MultipartFile file) {
    Delivery.allow(access.managesMembers(access.read(p)));
    if (file.isEmpty() || file.getSize() > LIMIT) throw invalid();
    var d = files.d;
    d.one("SELECT id FROM project WHERE id=? FOR UPDATE", p);
    Source old = source(files, p);
    if (old.id() != id || !old.path().equals(previous))
      throw new ApiProblem(409, "STARTUP_CHANGED", "", "配置已更新，请刷新后再替换");
    String name = UUID.randomUUID() + ".env";
    Path next = old.target().resolveSibling(name);
    String path = old.path().substring(0, old.path().lastIndexOf('/') + 1) + name;
    try {
      byte[] bytes = parse(new String(file.getBytes(), StandardCharsets.UTF_8)).bytes();
      if (next.getFileSystem().supportedFileAttributeViews().contains("posix"))
        Files.createFile(next, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
            java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")));
      else Files.createFile(next);
      TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override public void afterCompletion(int status) {
          try {
            if (status == STATUS_ROLLED_BACK) Files.deleteIfExists(next);
            if (status == STATUS_COMMITTED) {
              if (!d.any("SELECT 1 FROM file WHERE full_path=?", old.path()))
                Files.deleteIfExists(old.target());
              publisher.refresh(p);
            }
          } catch (IOException | RuntimeException ex) {
            BailianPublisher.warn("cleanup");
          }
        }
      });
      Files.write(next, bytes, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
      if (d.db.update("""
          UPDATE file SET full_path=?,size=?,updated_time=NOW(),updated_by_user_id=?
          WHERE id=? AND project_id=? AND full_path=? AND target_type='PROJECT_FILE'
          """, path, bytes.length, d.uid(), id, p, previous) != 1)
        throw new ApiProblem(409, "STARTUP_CHANGED", "", "配置已更新，请刷新后再替换");
      d.log("BAILIAN_CONFIG_REPLACE", id);
      d.signal(p, "KNOWLEDGE", id);
    } catch (IOException e) {
      throw new ApiProblem(503, "STARTUP_STORE", "", "保存未完成，原配置已保留");
    }
  }
}
