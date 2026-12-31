package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import com.shimi.gogoscrum.user.model.User;
import com.shimi.gsf.util.SnowflakeIdGenerator;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/developer/v1/personal-tokens")
@Transactional
public class PersonalTokens {
  static final Set<String> ALL =
      Set.of(
          "requirements:read",
          "design:write",
          "tasks:read",
          "tasks:complete",
          "tasks:create",
          "progress:write",
          "startup:read",
          "technology:read",
          "technology:write",
          "files:read",
          "files:write");
  private static final SecureRandom RANDOM = new SecureRandom();
  final Delivery d;
  final Access access;

  public PersonalTokens(Delivery d, Access access) {
    this.d = d;
    this.access = access;
  }

  static String hash(byte[] data) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  static String hash(String s) {
    return hash(s.getBytes(StandardCharsets.UTF_8));
  }

  static User current() {
    return (User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
  }

  static String time(Object ms) {
    return Instant.ofEpochMilli(num(ms)).toString();
  }

  public record Input(
      String name, Instant expiresAt, List<String> projectIds, List<String> scopes) {}

  @GetMapping("/options")
  public List<Map<String, Object>> options() {
    var result = new ArrayList<Map<String, Object>>();
    for (var project :
        d.db.queryForList(
            "SELECT p.id,p.name,p.code FROM project p JOIN project_member m ON m.project_id=p.id"
                + " WHERE p.deleted=0 AND m.user_id=? ORDER BY p.name",
            d.uid())) {
      var w = access.who(num(project.get("id")));
      if (!access.developer(w)) continue;
      var row = Access.out(project);
      row.put("scopes", available(w, project.get("code")));
      result.add(row);
    }
    return result;
  }

  Set<String> available(Access.Who w, Object projectCode) {
    var s = new LinkedHashSet<>(List.of("tasks:read", "progress:write", "tasks:complete", "files:write"));
    if ("MGL".equals(projectCode)) s.add("startup:read");
    s.add("technology:read");
    if (access.managesMembers(w)) s.add("technology:write");
    if (access.seesRequirements(w)) s.addAll(List.of("requirements:read", "files:read"));
    if (w.pm() || w.product()) s.addAll(List.of("design:write", "tasks:create"));
    return s;
  }

  @PostMapping
  public Map<String, Object> issue(@RequestBody Input in) {
    String name = TaskFlow.text(in.name(), 80, "令牌名称", true);
    long now = System.currentTimeMillis();
    require(
        in.expiresAt() != null
            && in.expiresAt().toEpochMilli() > now
            && in.expiresAt().toEpochMilli() <= now + Duration.ofDays(90).toMillis(),
        "请选择未来 90 天内的有效期");
    require(
        in.projectIds() != null && !in.projectIds().isEmpty() && in.projectIds().size() <= 100,
        "请选择项目");
    require(
        in.scopes() != null
            && !in.scopes().isEmpty()
            && in.scopes().size() <= ALL.size()
            && in.scopes().stream().allMatch(s -> s != null && ALL.contains(s)),
        "请选择有效权限");
    Set<String> scopes = new LinkedHashSet<>(in.scopes());
    require(!scopes.contains("technology:write") || scopes.contains("technology:read"),"导入技术选型需要同时授权读取技术选型");
    require(
        !scopes.contains("design:write")
                && !scopes.contains("files:read")
                && !scopes.contains("tasks:create")
            || scopes.contains("requirements:read"),
        "需要需求读取权限");
    require(
        Collections.disjoint(scopes, Set.of("progress:write", "tasks:create", "tasks:complete"))
            || scopes.contains("tasks:read"),
        "需要任务读取权限");
    require(
        !scopes.contains("files:write")
            || scopes.contains("design:write")
            || scopes.contains("progress:write"),
        "请指定附件用途");
    for (String project : in.projectIds()) {
      require(project != null && project.matches("[1-9][0-9]{0,18}"), "请选择有效项目");
      var who = access.formal(num(project));
      allow(access.developer(who));
      allow(available(who, d.one("SELECT code FROM project WHERE id=?", who.project()).get("code")).containsAll(scopes));
    }
    byte[] random = new byte[32];
    RANDOM.nextBytes(random);
    String token = "mgp_" + Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    long id = SnowflakeIdGenerator.nextId();
    d.db.update(
        "INSERT INTO"
            + " personal_access_token(id,user_id,session_epoch,name,prefix,digest,project_ids,scopes,expires_ms)"
            + " VALUES(?,?,?,?,?,?,?,?,?)",
        id,
        d.uid(),
        current().getSessionEpoch(),
        name,
        token.substring(0, 10),
        hash(token),
        String.join(",", new LinkedHashSet<>(in.projectIds())),
        String.join(",", scopes),
        in.expiresAt().toEpochMilli());
    return Map.of("tokenId", "" + id, "accessToken", token, "expiresAt", in.expiresAt().toString());
  }

  @GetMapping
  public List<Map<String, Object>> list() {
    var result = new ArrayList<Map<String, Object>>();
    for (var row :
        d.db.queryForList(
            "SELECT id,name,prefix,project_ids,scopes,expires_ms,last_used_ms,revoked,session_epoch"
                + " FROM personal_access_token WHERE user_id=? ORDER BY id DESC",
            d.uid())) {
      var m = new LinkedHashMap<String, Object>();
      m.put("tokenId", "" + row.get("id"));
      m.put("name", row.get("name"));
      m.put("prefix", row.get("prefix"));
      m.put("projectIds", row.get("project_ids").toString().split(","));
      m.put("scopes", row.get("scopes").toString().split(","));
      m.put("expiresAt", time(row.get("expires_ms")));
      if (row.get("last_used_ms") != null) m.put("lastUsedAt", time(row.get("last_used_ms")));
      m.put(
          "state",
          Boolean.TRUE.equals(row.get("revoked"))
                  || "1".equals("" + row.get("revoked"))
                  || num(row.get("session_epoch")) != current().getSessionEpoch()
              ? "revoked"
              : num(row.get("expires_ms")) <= System.currentTimeMillis() ? "expired" : "active");
      result.add(m);
    }
    return result;
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void revoke(@PathVariable long id) {
    allow(
        d.db.update(
                "UPDATE personal_access_token SET revoked=1 WHERE id=? AND user_id=? AND revoked=0",
                id,
                d.uid())
            == 1);
  }

  @PostMapping("/{id}/rotate")
  public Map<String, Object> rotate(@PathVariable long id, @RequestBody Input in) {
    revoke(id);
    return issue(in);
  }
}
