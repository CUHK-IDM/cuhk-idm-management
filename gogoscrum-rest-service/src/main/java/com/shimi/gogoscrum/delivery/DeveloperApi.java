package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;
import static com.shimi.gogoscrum.delivery.DeveloperSecurity.grant;
import static com.shimi.gogoscrum.delivery.PersonalTokens.hash;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.shimi.gsf.core.exception.BaseServiceException;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import org.jsoup.Jsoup;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.util.HtmlUtils;

@RestController
@RequestMapping("/developer/v1")
@Transactional(isolation = Isolation.READ_COMMITTED)
public class DeveloperApi {
  static final String P = "/projects/{p}", R = P + "/requirements/{code}", T = P + "/tasks/{code}";
  static final ObjectMapper JSON =
      new ObjectMapper()
          .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
          .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  private final Delivery d;
  private final Access access;
  private final TaskFlow flow;
  private final RequirementApi requirements;
  private final TaskApi tasks;
  private final TaskOutputs outputs;
  private final MemberApi members;
  private final DeveloperFiles files;
  private final ResourceApi resources;

  public DeveloperApi(
      Delivery d,
      Access access,
      TaskFlow flow,
      RequirementApi requirements,
      TaskApi tasks,
      TaskOutputs outputs,
      MemberApi members,
      DeveloperFiles files, ResourceApi resources) {
    this.d = d;
    this.access = access;
    this.flow = flow;
    this.requirements = requirements;
    this.tasks = tasks;
    this.outputs = outputs;
    this.members = members;
    this.files = files;
    this.resources = resources;
  }

  static ApiProblem missing() {
    return new ApiProblem(404, "NOT_FOUND", "", "记录不存在或不可见");
  }

  static ApiProblem stale(String msg) {
    return new ApiProblem(409, "CONFLICT", "", msg);
  }

  static void valid(boolean ok, String path, String msg) {
    if (!ok) throw new ApiProblem(422, "INVALID_FIELD", path, msg);
  }

  @GetMapping("/me")
  public Map<String, Object> me() {
    var g = grant();
    var user = PersonalTokens.current();
    var projects = new ArrayList<Map<String, Object>>();
    for (String project : g.projects()) {
      long p = num(project);
      var w = access.who(p);
      if (!access.developer(w)) continue;
      var info = d.one("SELECT name,code FROM project WHERE id=?", p);
      var caps = new ArrayList<String>();
      if (g.has("requirements:read") && access.seesRequirements(w)) {
        caps.add("readRequirement");
        if (g.has("design:write") && (w.pm() || w.product())) caps.add("saveDraftAsOwner");
        if (g.has("tasks:create") && (w.pm() || w.product())) caps.add("createTasks");
        if (g.has("files:read")) caps.add("readAttachment");
      }
      if (g.has("tasks:read")) caps.add("readTask");
      if (g.has("startup:read") && "MGL".equals(info.get("code"))) caps.add("readBailianStartup");
      if (g.has("technology:read")) caps.add("readTechnology");
      if (g.has("technology:write") && access.managesMembers(w)) caps.add("importTechnology");
      if (g.has("progress:write")) caps.add(w.pm() ? "addProgress" : "addProgressAsParticipant");
      if (g.has("tasks:complete")) caps.add(w.pm() ? "completeTask" : "completeTaskAsParticipant");
      if (g.has("files:write") && (caps.contains("saveDraftAsOwner") || g.has("progress:write")))
        caps.add("uploadFile");
      projects.add(
          Map.of(
              "projectId",
              project,
              "projectCode",
              info.get("code"),
              "name",
              info.get("name"),
              "roles",
              w.roles(),
              "capabilities",
              caps));
    }
    return Map.of(
        "userId",
        "" + d.uid(),
        "username",
        user.getUsername(),
        "displayName",
        Objects.toString(user.getNickname(), user.getUsername()),
        "tokenId",
        "" + g.tokenId(),
        "expiresAt",
        PersonalTokens.time(g.expires()),
        "scopes",
        g.scopes(),
        "projects",
        projects);
  }

  long resolve(long p, String code, boolean req) {
    grant().check(p, req ? "requirements:read" : "tasks:read");
    var w = access.formal(p);
    allow(access.developer(w));
    String canonical =
        code.replaceFirst(req ? "(?i)-R([1-9][0-9]*)$" : "(?i)-T([1-9][0-9]*)$", "-$1");
    var ids =
        d.db.queryForList(
            "SELECT i.id FROM issue i JOIN project pr ON pr.id=i.project_id WHERE i.project_id=?"
                + " AND (i.type='REQUIREMENT')=? AND CONCAT(pr.code,'-',i.code)=?",
            Long.class,
            p,
            req,
            canonical);
    if (ids.size() != 1) throw missing();
    if (req && !access.seesRequirement(w, flow.requirement(ids.getFirst(), false))) throw missing();
    return ids.getFirst();
  }

  static String plain(Object html) {
    var doc = Jsoup.parseBodyFragment(Objects.toString(html, ""));
    doc.select("script,style").remove();
    doc.select("p,li,tr,div,h1,h2,h3,h4").after("<br>");
    doc.select("td,th").forEach(cell -> cell.appendText(" "));
    return doc.wholeText().strip();
  }

  List<Map<String, Object>> designs(long id) {
    return d.db.queryForList(
        "SELECT id,version,state,content,review_note FROM requirement_design WHERE requirement_id=?"
            + " ORDER BY version DESC",
        id);
  }

  static int next(List<Map<String, Object>> versions) {
    if (versions.isEmpty()) return 1;
    var last = versions.getFirst();
    return (int) num(last.get("version")) + ("DRAFT".equals(last.get("state")) ? 0 : 1);
  }

  String taskSet(long id) {
    return hash(
        d.db
            .queryForList(
                "SELECT id,revision FROM issue WHERE requirement_id=? AND type<>'REQUIREMENT' ORDER"
                    + " BY id",
                id)
            .toString());
  }

  boolean split(Access.Who w, Map<String, Object> r) {
    return grant().has("tasks:create")
        && grant().has("tasks:read")
        && Boolean.TRUE.equals(requirements.actions(w, r).get("split"));
  }

  @GetMapping(R)
  public Map<String, Object> requirement(
      @PathVariable long p, @PathVariable String code, @RequestParam String view) {
    long id = resolve(p, code, true);
    var r = flow.requirement(id, false);
    var w = access.formal(p);
    allow(access.developer(w));
    boolean design = view.equals("design"), plan = view.equals("planning");
    valid(
        design || plan || view.equals("description"), "/view", "请选择 description、design 或 planning");
    if (design) allow(access.writesDesign(w, r));
    if (plan) allow(split(w, r));
    var result = new LinkedHashMap<String, Object>();
    result.put("projectId", "" + p);
    result.put("code", code);
    result.put("title", r.get("name"));
    result.put("sprintId", "" + r.get("sprint_id"));
    result.put("revision", r.get("revision"));
    result.put("status", r.get("requirement_status"));
    result.put("designVersion", r.get("design_version"));
    result.put("description", plain(r.get("description")));
    var actions = new ArrayList<String>();
    if (grant().has("design:write")
        && access.writesDesign(w, r)
        && "DESIGNING".equals(r.get("requirement_status"))) actions.add("saveDraft");
    if (split(w, r)) actions.add("createTasks");
    if (grant().has("files:read")) actions.add("readAttachment");
    result.put("actions", actions);
    var versions = designs(id);
    if (design) {
      result.put("nextDesignVersion", next(versions));
      if (!versions.isEmpty()) {
        var last = versions.getFirst();
        if (!"APPROVED".equals(last.get("state")) && filled(last.get("content")))
          result.put("draft", plain(last.get("content")));
        if (filled(last.get("review_note"))) result.put("reviewNote", last.get("review_note"));
      }
    }
    if (num(r.get("design_version")) > 0)
      versions.stream()
          .filter(v -> "APPROVED".equals(v.get("state")))
          .findFirst()
          .ifPresent(v -> result.put("approvedDesign", plain(v.get("content"))));
    result.put(
        "attachments",
        grant().has("files:read")
            ? files.list(p, id, design, plan || num(r.get("design_version")) > 0)
            : List.of());
    if (plan) {
      result.put("testingEnabled", access.testing(p));
      result.put("taskSetVersion", taskSet(id));
      result.put(
          "existingTasks",
          d.db.queryForList(
              """
SELECT CONCAT(pr.code,'-T',i.code) code,i.name,COALESCE(i.sub_status,g.stage) status FROM issue i
JOIN project pr ON pr.id=i.project_id JOIN issue_group g ON g.id=i.issue_group_id
WHERE i.requirement_id=? AND i.project_id=? AND i.type<>'REQUIREMENT'
""",
              id,
              p));
      var people = new ArrayList<Map<String, Object>>();
      for (var m : members.people(p)) {
        var roles = List.of(m.get("roles").toString().split(","));
        if (!roles.contains("GUEST"))
          people.add(
              Map.of(
                  "id",
                  m.get("user_id"),
                  "name",
                  Objects.toString(m.get("nickname"), ""),
                  "roles",
                  roles));
      }
      result.put("members", people);
      result.put(
          "teams",
          Access.out(d.db.queryForList("SELECT id,name FROM project_team WHERE project_id=?", p)));
      result.put(
          "sprints",
          Access.out(
              d.db.queryForList("SELECT id,name FROM sprint WHERE project_id=? AND backlog=0", p)));
    }
    return result;
  }

  private static final String TECH=P+"/resources/{env}/technologies";

  @GetMapping(TECH)
  public Object technology(@PathVariable long p,@PathVariable String env) {
    grant().check(p,"technology:read");
    allow(access.developer(access.formal(p)));
    return resources.technologies(p,env);
  }

  @PostMapping(value=TECH+"/import", consumes="multipart/form-data")
  public Object importTechnology(@PathVariable long p,@PathVariable String env,
      @RequestParam MultipartFile file,@RequestParam int revision,@RequestParam(defaultValue="false") boolean preview,
      @RequestHeader(value="Idempotency-Key",required=false) UUID key) {
    scope(p,"technology");
    byte[] bytes=TechnologyCatalog.bytes(file);
    if(preview) return resources.importTechnology(p,env,revision,bytes,true);
    valid(key!=null,"Idempotency-Key","请传入本次导入的 UUID");
    return write(p,0,key,"technology",hash(env+":"+revision+":"+hash(bytes)),
        () -> resources.importTechnology(p,env,revision,bytes,false));
  }

  @GetMapping(P + "/startup/bailian")
  public BailianStartup.Config bailian(@PathVariable long p) {
    grant().check(p, "startup:read");
    allow(access.developer(access.formal(p)));
    return BailianStartup.read(files, p);
  }

  @GetMapping(R + "/attachments/{fileId}/text")
  public Object attachment(
      @PathVariable long p,
      @PathVariable String code,
      @PathVariable long fileId,
      @RequestParam int revision) {
    grant().check(p, "files:read");
    long id = resolve(p, code, true);
    var r = flow.requirement(id, false);
    TaskFlow.revision(r, revision);
    return files.excerpt(p, id, fileId, access.writesDesign(access.formal(p), r));
  }

  @GetMapping(T)
  public Object task(@PathVariable long p, @PathVariable String code) {
    long id = resolve(p, code, false);
    var t = flow.task(id, false);
    var out = new LinkedHashMap<String, Object>();
    out.put("projectId", "" + p);
    out.put("code", code.replaceFirst("(?i)-T?([1-9][0-9]*)$", "-T$1"));
    out.put("name", t.get("name"));
    out.put("status", TaskFlow.status(t));
    out.put("revision", t.get("revision"));
    out.put("description", plain(t.get("description")));
    out.put("criteria", Objects.toString(t.get("criteria"), ""));
    out.put("testingEnabled", !TaskApi.direct(t));
    out.put("completed", "ARCHIVED".equals(TaskFlow.status(t)));
    var actions = new ArrayList<String>();
    if (grant().has("progress:write") && canProgress(p, t)) actions.add("addProgress");
    if (grant().has("tasks:complete")) {
      var permitted = tasks.actions(new TaskApi.Ctx(t, access.formal(p), id, p));
      String reason = permitted.getOrDefault("finish", permitted.get("complete"));
      if ("".equals(reason)) actions.add("completeTask");
      else if (reason != null) out.put("completionBlockedReason", reason);
      else if (permitted.containsKey("start")) out.put("completionBlockedReason", "请先开始任务");
    }
    out.put("actions", actions);
    out.put(
        "milestones",
        d.db.query(
            "SELECT id,name,planned_date,done_at FROM issue_milestone WHERE issue_id=? ORDER BY planned_date,id",
            (rs, n) ->
                Map.of(
                    "id",
                    rs.getString("id"),
                    "name",
                    rs.getString("name"),
                    "plannedDate",
                    rs.getString("planned_date"),
                    "done",
                    rs.getObject("done_at") != null),
            id));
    out.put(
        "outputs",
        outputs.rows(p, id).stream()
            .filter(o -> o.get("url") != null && !"LEGACY".equals(o.get("kind")))
            .map(o -> {
              var result = new LinkedHashMap<String, Object>();
              result.put("kind", o.get("kind"));
              result.put("url", o.get("url"));
              result.put("title", filled(o.get("title")) ? o.get("title") : o.get("kind"));
              if (o.get("submitted_commit") != null) result.put("commit", o.get("submitted_commit"));
              return result;
            }).toList());
    return out;
  }

  boolean canProgress(long p, Map<String, Object> t) {
    return access.executes(access.formal(p), t)
        && Set.of("TODO", "DEV").contains(TaskFlow.status(t));
  }

  static JsonNode parse(byte[] body) {
    if (body.length > 4 * 1024 * 1024) throw new ApiProblem(413, "TOO_LARGE", "", "请按模块分批录入");
    try {
      return JSON.readTree(body);
    } catch (Exception ex) {
      throw new ApiProblem(422, "INVALID_JSON", "", "请检查 JSON 及重复字段");
    }
  }

  static void fields(JsonNode node, String path, String keys) {
    valid(node != null && node.isObject(), path, "需要 JSON 对象");
    var allowed = Set.of(keys.split(" "));
    node.fieldNames().forEachRemaining(k -> valid(allowed.contains(k), path + "/" + k, "不支持此字段"));
  }

  static String text(JsonNode x, String key, boolean required) {
    if (!required && !x.has(key)) return null;
    valid(x.path(key).isTextual() && !x.path(key).asText().isBlank(), "/" + key, "请填写 " + key);
    return x.get(key).asText().trim();
  }

  static boolean flag(JsonNode x, String k) {
    valid(!x.has(k) || x.get(k).isBoolean(), "/" + k, "需要布尔值");
    return x.path(k).asBoolean(false);
  }

  static int version(JsonNode x, String key) {
    var v = x.path(key);
    valid(v.isIntegralNumber() && v.canConvertToInt() && v.asInt() >= 0, "/" + key, "请提供有效版本");
    return v.asInt();
  }

  static Long id(JsonNode x, String key) {
    if (!x.has(key)) return null;
    return identifier(x.get(key), "/" + key);
  }

  static long identifier(JsonNode v, String path) {
    valid(v.isTextual() && v.asText().matches("[1-9][0-9]{0,18}"), path, "ID 必须为十进制字符串");
    return num(v.asText());
  }

  static JsonNode list(JsonNode x, String key, int limit) {
    var a = x.has(key) ? x.get(key) : JSON.createArrayNode();
    valid(a.isArray() && a.size() <= limit, "/" + key, "请传入数组，最多 " + limit + " 项");
    return a;
  }

  static List<Long> ids(JsonNode x, String key, int max) {
    var r = new ArrayList<Long>();
    for (var v : list(x, key, max)) {
      long i = identifier(v, "/" + key);
      valid(!r.contains(i), "/" + key, "ID 重复");
      r.add(i);
    }
    return r;
  }

  static Date date(JsonNode x, String key, boolean required) {
    String value = text(x, key, required);
    return value == null ? null : Date.from(OffsetDateTime.parse(value).toInstant());
  }

  void scope(long p, String operation) {
    var g = grant();
    if(operation.equals("technology")) {
      g.check(p,"technology:read");
      g.check(p,"technology:write");
      var who=access.formal(p);
      allow(access.developer(who) && access.managesMembers(who));
      return;
    }
    boolean design = operation.startsWith("design");
    boolean batch = operation.equals("batch");
    g.check(p, design || batch ? "requirements:read" : "tasks:read");
    if (operation.equals("complete")) {
      g.check(p, "tasks:complete");
      return;
    }
    g.check(p, design ? "design:write" : batch ? "tasks:create" : "progress:write");
    if (batch) g.check(p, "tasks:read");
    if (operation.endsWith("Upload")) g.check(p, "files:write");
  }

  static Object decode(String value) {
    try {
      return JSON.readTree(value);
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  @GetMapping(P + "/receipts/{key}")
  public Object receipt(@PathVariable long p, @PathVariable UUID key) {
    var g = grant();
    if (!g.projects().contains("" + p)) throw missing();
    var w = access.formal(p);
    allow(access.developer(w));
    var rows =
        d.db.queryForList(
            "SELECT * FROM developer_receipt WHERE user_id=? AND project_id=? AND request_id=?",
            d.uid(),
            p,
            key.toString());
    if (rows.isEmpty()) throw missing();
    var row = rows.getFirst();
    String op = row.get("operation").toString();
    scope(p, op);
    if (op.equals("technology")) return decode(row.get("response").toString());
    if (op.endsWith("Upload")) throw missing();
    long object = num(row.get("issue_id"));
    boolean taskOperation = op.equals("progress") || op.equals("complete");
    var item = taskOperation ? flow.task(object, false) : flow.requirement(object, false);
    allow(
        flow.project(item) == p
            && (taskOperation
                ? access.executes(w, item)
                : access.seesRequirement(w, item)
                    && (op.equals("design")
                        ? access.writesDesign(w, item)
                        : access.createsTask(w, null, item))));
    return decode(row.get("response").toString());
  }

  Object write(
      long p,
      long issue,
      UUID key,
      String operation,
      String digest,
      Supplier<Map<String, Object>> action) {
    scope(p, operation);
    String k = key.toString();
    d.db.update(
        """
INSERT INTO developer_receipt(user_id,project_id,request_id,token_id,issue_id,operation,digest)
VALUES(?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE request_id=request_id
""",
        d.uid(),
        p,
        k,
        grant().tokenId(),
        issue,
        operation,
        digest);
    var row =
        d.one(
            "SELECT * FROM developer_receipt WHERE user_id=? AND project_id=? AND request_id=? FOR"
                + " UPDATE",
            d.uid(),
            p,
            k);
    if (num(row.get("issue_id")) != issue
        || !operation.equals(row.get("operation"))
        || !digest.equals(row.get("digest"))) throw stale("相同请求号已用于其他内容");
    if (row.get("response") != null) {
      if (!operation.endsWith("Upload")) return receipt(p, key);
      return decode(row.get("response").toString());
    }
    var result = new LinkedHashMap<>(action.get());
    if (!operation.endsWith("Upload")) {
      result.put("requestId", k);
      result.put("projectId", "" + p);
    }
    if (!operation.endsWith("Upload") && !operation.equals("technology")) {
      var info =
          d.one(
              """
SELECT CONCAT(pr.code,IF(i.type='REQUIREMENT','-','-T'),i.code) code,i.revision,CASE WHEN i.type='REQUIREMENT' THEN i.requirement_status ELSE COALESCE(i.sub_status,g.stage) END status
FROM issue i JOIN issue_group g ON g.id=i.issue_group_id JOIN project pr ON pr.id=i.project_id WHERE i.id=?
""",
              issue);
      result.putAll(info);
    }
    d.db.update(
        "UPDATE developer_receipt SET response=? WHERE user_id=? AND project_id=? AND request_id=?",
        JSON.valueToTree(result).toString(),
        d.uid(),
        p,
        k);
    return result;
  }

  @PutMapping(value = R + "/design/draft", consumes = "application/json")
  public Object design(
      @PathVariable long p,
      @PathVariable String code,
      @RequestHeader("Idempotency-Key") UUID key,
      @RequestBody byte[] body) {
    long issue = resolve(p, code, true);
    return write(
        p,
        issue,
        key,
        "design",
        hash(body),
        () -> {
          var x = parse(body);
          fields(x, "", "revision content changeNote appendFileIds replaceExisting");
          var r = flow.requirement(issue, true);
          allow(access.writesDesign(access.formal(p), r));
          TaskFlow.revision(r, version(x, "revision"));
          require("DESIGNING".equals(r.get("requirement_status")), "当前需求不可编写设计");
          var versions = designs(issue);
          boolean replace = flag(x, "replaceExisting");
          var keep = new LinkedHashSet<Long>();
          if (!versions.isEmpty()) {
            var last = versions.getFirst();
            if ("DRAFT".equals(last.get("state")) && filled(last.get("content")) && !replace)
              throw stale("已有草稿，请核对差异，明确替换后再提交");
            keep.addAll(
                d.db.queryForList(
                    "SELECT file_id FROM requirement_design_file WHERE design_id=?",
                    Long.class,
                    last.get("id")));
            if ("DRAFT".equals(last.get("state"))
                && num(last.get("version")) > 1
                && keep.isEmpty()) {
              keep.addAll(
                  d.db.queryForList(
                      "SELECT f.file_id FROM requirement_design_file f JOIN requirement_design v ON"
                          + " v.id=f.design_id WHERE v.requirement_id=? AND v.version=?",
                      Long.class,
                      issue,
                      r.get("design_version")));
            }
          }
          var added = ids(x, "appendFileIds", 20);
          require(keep.size() + added.size() <= 20, "设计附件最多 20 个");
          if (!added.isEmpty()) grant().check(p, "files:write");
          files.attach(p, issue, added);
          var content =
              "<p>"
                  + HtmlUtils.htmlEscape(text(x, "content", true))
                      .replace("\r", "")
                      .replace("\n", "<br>")
                  + "</p>";
          var saved =
              requirements.draft(
                  issue,
                  p,
                  new RequirementApi.Design(
                      version(x, "revision"),
                      content,
                      text(x, "changeNote", next(versions) > 1),
                      added));
          for (long old : keep)
            d.db.update(
                "INSERT IGNORE INTO requirement_design_file(design_id,file_id) VALUES(?,?)",
                saved.get("id"),
                old);
          requirements.bump(issue);
          return Map.of("result", "DRAFT_SAVED");
        });
  }

  @PostMapping(value = R + "/tasks/batch", consumes = "application/json")
  public Object batch(
      @PathVariable long p,
      @PathVariable String code,
      @RequestHeader("Idempotency-Key") UUID key,
      @RequestBody byte[] body) {
    long issue = resolve(p, code, true);
    return write(
        p,
        issue,
        key,
        "batch",
        hash(body),
        () -> {
          var x = parse(body);
          fields(x, "", "revision designVersion taskSetVersion tasks reopenCompleted");
          var r = flow.requirement(issue, true);
          allow(split(access.formal(p), r));
          TaskFlow.revision(r, version(x, "revision"));
          if (num(r.get("design_version")) == 0
              || version(x, "designVersion") != num(r.get("design_version"))
              || !taskSet(issue).equals(text(x, "taskSetVersion", true)))
            throw stale("设计或任务清单已变化，请重新读取");
          require(
              flag(x, "reopenCompleted") || !"DONE".equals(r.get("requirement_status")),
              "追加任务会重新开启需求，请先确认");
          var refs = new HashSet<String>();
          var created = new ArrayList<Map<String, Object>>();
          var rows = list(x, "tasks", 50);
          valid(!rows.isEmpty(), "/tasks", "至少需要一项任务");
          int total = 0;
          for (var t : rows) {
            String path = "/tasks/" + created.size();
            try {
              fields(
                  t,
                  "",
                  "ref name sprintId ownerId collaboratorIds teamId testerId plannedStart dueTime"
                      + " priority description criteria cases");
              String ref = text(t, "ref", true),
                  name = text(t, "name", true),
                  criteria = text(t, "criteria", true);
              valid(ref.matches("[a-zA-Z0-9_-]{1,64}") && refs.add(ref), "/ref", "任务 ref 无效或重复");
              if (d.any(
                  "SELECT 1 FROM issue WHERE project_id=? AND requirement_id=? AND name=? AND"
                      + " criteria=? AND COALESCE(sub_status,'')<>'CANCELLED'",
                  p,
                  issue,
                  name,
                  criteria)) throw new ApiProblem(409, "DUPLICATE_TASK", "/name", "相同任务已存在");
              var cases = new ArrayList<TaskApi.CaseInput>();
              for (var c : list(t, "cases", 50)) {
                String cp = "/cases/" + cases.size();
                fields(c, cp, "name precondition steps expected importance");
                var steps = new ArrayList<String>();
                for (var s : list(c, "steps", 50)) {
                  valid(
                      s.isTextual() && filled(s.asText()) && s.asText().length() <= 1000,
                      cp + "/steps",
                      "测试步骤不能为空或超过 1000 字");
                  steps.add(s.asText());
                }
                valid(!steps.isEmpty(), cp + "/steps", "测试步骤不能为空");
                cases.add(
                    new TaskApi.CaseInput(
                        null,
                        text(c, "name", true),
                        text(c, "precondition", false),
                        steps,
                        text(c, "expected", true),
                        text(c, "importance", true)));
              }
              total += cases.size();
              require(total <= 500, "本批用例超过 500 条");
              var input =
                  new TaskApi.TaskInput(
                      name,
                      issue,
                      t.has("sprintId") ? id(t, "sprintId") : num(r.get("sprint_id")),
                      id(t, "ownerId"),
                      ids(t, "collaboratorIds", 10),
                      id(t, "teamId"),
                      id(t, "testerId"),
                      date(t, "plannedStart", false),
                      date(t, "dueTime", true),
                      text(t, "priority", false),
                      HtmlUtils.htmlEscape(text(t, "description", true)).replace("\n", "<br>"),
                      criteria,
                      null,
                      cases,
                      null, "DEVELOPMENT");
              long task = tasks.create(p, input, false);
              created.add(
                  Map.of(
                      "ref",
                      ref,
                      "id",
                      "" + task,
                      "code",
                      d.one(
                              "SELECT CONCAT(p.code,'-T',i.code) code FROM issue i JOIN project p"
                                  + " ON p.id=i.project_id WHERE i.id=?",
                              task)
                          .get("code"),
                      "caseIds",
                      d.db.queryForList(
                          "SELECT CAST(id AS CHAR) FROM issue_case WHERE issue_id=? ORDER BY seq",
                          String.class,
                          task)));
            } catch (ApiProblem e) {
              throw new ApiProblem(e.status, e.code, path + e.path, e.getMessage());
            } catch (BaseServiceException e) {
              throw new ApiProblem(e.getStatus().value(), "RULE", path, e.getMessage());
            }
          }
          return Map.of("result", "TASKS_CREATED", "tasks", created);
        });
  }

  @PostMapping(value = T + "/complete", consumes = "application/json")
  public Object complete(
      @PathVariable long p,
      @PathVariable String code,
      @RequestHeader("Idempotency-Key") UUID key,
      @RequestBody byte[] body) {
    long issue = resolve(p, code, false);
    return write(
        p, issue, key, "complete", hash(body),
        () -> {
          var x = parse(body);
          fields(x, "", "revision summary");
          var t = flow.task(issue, true);
          allow(access.executes(access.formal(p), t));
          int revision = version(x, "revision");
          String summary = TaskFlow.text(text(x, "summary", true), 5000, "完成说明", true);
          if (TaskApi.direct(t)) {
            tasks.finishGeneral(issue, new TaskApi.Rev(revision), summary);
            return Map.of("result", "TASK_COMPLETED", "completed", true);
          }
          Long tester = TaskApi.num0(t.get("tester_id"));
          tasks.complete(issue, new TaskApi.Complete(
              revision, summary, List.of(), List.of(), tester, tester == null, List.of(), List.of()));
          return Map.of("result", "SUBMITTED_FOR_TEST", "completed", false);
        });
  }

  @PostMapping(value = T + "/progress", consumes = "application/json")
  public Object progress(
      @PathVariable long p,
      @PathVariable String code,
      @RequestHeader("Idempotency-Key") UUID key,
      @RequestBody byte[] body) {
    long issue = resolve(p, code, false);
    return write(
        p,
        issue,
        key,
        "progress",
        hash(body),
        () -> {
          var x = parse(body);
          fields(x, "", "revision content outputs fileIds milestoneId");
          var t = flow.task(issue, true);
          allow(canProgress(p, t));
          TaskFlow.revision(t, version(x, "revision"));
          var added = ids(x, "fileIds", 20);
          if (!added.isEmpty()) grant().check(p, "files:write");
          files.attach(p, issue, added);
          var links = new ArrayList<TaskOutputs.Input>();
          for (var item : list(x, "outputs", 10)) {
            fields(item, "/outputs", "url title kind commit");
            String url = text(item, "url", true), kind = text(item, "kind", false);
            var uri = java.net.URI.create(url);
            String detected = TaskOutputs.classify(url, kind);
            require(kind == null || Set.of("DEMO","DOC","DESIGN","OTHER").contains(kind) || kind.equals(detected),
                "成果类型与链接不符");
            if ("github.com".equalsIgnoreCase(uri.getHost())) {
              require("https".equalsIgnoreCase(uri.getScheme()) && uri.getPort() == -1 && uri.getRawQuery() == null,
                  "请使用不含参数的 GitHub HTTPS 链接");
              require(!"COMMIT".equals(detected) || GitHubClient.parse(url) != null, "请核对提交链接与 SHA");
            }
            require(
                uri.getRawFragment() == null
                    && !Objects.toString(uri.getQuery(), "")
                        .matches(
                            "(?i).*(token|password|secret|signature|credential|api.?key|access.?key|sig)=.*"),
                "请移除链接中的凭据、签名或片段");
            links.add(new TaskOutputs.Input(text(item, "title", false), url, detected, item.get("commit")));
          }
          Long milestoneId = id(x, "milestoneId");
          long pid =
              tasks.recordProgress(
                  issue,
                  new TaskApi.Progress(
                      "PROGRESS", text(x, "content", true), milestoneId, added, links));

          return Map.of(
              "result",
              "PROGRESS_ADDED",
              "progressType",
              milestoneId == null ? "NORMAL" : "MILESTONE",
              "progressId",
              "" + pid,
              "outputIds",
              d.db.queryForList(
                  "SELECT CAST(id AS CHAR) FROM task_output WHERE progress_id=? ORDER BY id",
                  String.class,
                  pid));
        });
  }

  @PostMapping(R + "/files")
  public Object designFile(
      @PathVariable long p,
      @PathVariable String code,
      @RequestHeader("Idempotency-Key") UUID key,
      @RequestParam MultipartFile file)
      throws java.io.IOException {
    return upload(p, code, key, file, true);
  }

  @PostMapping(T + "/files")
  public Object progressFile(
      @PathVariable long p,
      @PathVariable String code,
      @RequestHeader("Idempotency-Key") UUID key,
      @RequestParam MultipartFile file)
      throws java.io.IOException {
    return upload(p, code, key, file, false);
  }

  Object upload(long p, String code, UUID key, MultipartFile file, boolean design)
      throws java.io.IOException {
    long issue = resolve(p, code, design);
    var item = design ? flow.requirement(issue, false) : flow.task(issue, false);
    allow(
        design
            ? access.writesDesign(access.formal(p), item)
                && "DESIGNING".equals(item.get("requirement_status"))
            : canProgress(p, item));
    if (file.isEmpty() || file.getSize() > 20L * 1024 * 1024)
      throw new ApiProblem(413, "FILE_SIZE", "", "文件不能为空或超过 20 MiB");
    byte[] bytes = file.getBytes();
    String name = TaskFlow.text(file.getOriginalFilename(), 128, "文件名称", true);
    return write(
        p,
        issue,
        key,
        design ? "designUpload" : "progressUpload",
        hash(name + ":" + hash(bytes)),
        () -> files.stage(p, issue, name, bytes));
  }
}
