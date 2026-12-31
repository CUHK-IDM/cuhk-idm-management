package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/projects/{p}/resources/{env}")
public class ResourceApi {
  private final Access access;
  private final Delivery d;
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Pattern SECRET = Pattern.compile(
      "(?i)BEGIN [A-Z ]*PRIVATE KEY|github_pat_|gh[pousr]_[a-z0-9]{12,}|AKIA[A-Z0-9]{16}|Bearer\\s+[a-z0-9._-]{8,}|(?:password|passwd|密码|token|secret|accesskey|api[_-]?key|signature|签名|私钥)\\s*[=:：]|://[^/\\s]+@|(?:https?://[^\\s]+[?#])|(?:javascript|data|file):");
  public ResourceApi(Access access, Delivery d) {
    this.access = access;
    this.d = d;
  }

  private boolean manager(long p, String env) {
    require(Set.of("prod","test","dev").contains(env), "未知环境");
    var w = access.readOutputs(p);
    return w.admin() || w.realPm();
  }

  // Do not publish raw snapshots. Procurement, capacity inputs and private notes remain manager-only.
  private static ObjectNode strings(JsonNode src, String... keys) {
    var result = JSON.createObjectNode();
    for (String k : keys) if (src.path(k).isTextual()) result.put(k,src.get(k).textValue());
    return result;
  }

  private static ObjectNode memberView(JsonNode data) {
    var pub = strings(data,"setup","verify","proxy","guide","deployedRoutes","template","promptBody");
    pub.put("scene", data.path("demand").path("scene").asText("管理系统"));
    var cards = pub.putArray("cards");
    for (var c : data.path("cards")) {
      if (!c.path("visible").asBoolean(false)) continue;
      var card = strings(c,"id","type","name","need","state","summary");
      var fields = card.putArray("fields");
      for (var f : c.path("fields")) {
        if (f.path("shared").asBoolean(false)) {
          var visible = strings(f,"label","actual","unit");
          if (!"已到位".equals(c.path("state").asText()) && visible.path("actual").asText("").isBlank()) {
            visible.put("goal",f.path("goal").asText(""));
          }
          fields.add(visible);
        }
      }
      cards.add(card);
    }
    var services = pub.putArray("services");
    for (var s : data.path("services")) services.add(strings(s,"name","version","mode","note"));
    var technologies = pub.putArray("technologies");
    for (var t : data.path("technologies")) technologies.add(strings(t,TechnologyCatalog.FIELDS));
    return pub;
  }

  static void inspect(JsonNode n, int depth) {
    require(depth < 9,"资料层级过多");
    if (n.isTextual()) {
      require(n.textValue().length()<=5000,"单项说明过长");
      require(!SECRET.matcher(n.textValue()).find(),"不能保存凭据、带参数的链接或危险协议，请脱敏后重试");
    }
    if (n.isObject()) n.fieldNames().forEachRemaining(k -> require(
        k.length()<=80 && !Set.of("__proto__","constructor","prototype").contains(k),"字段名无效"));
    for (var child : n) inspect(child,depth+1);
  }

  // Only validate literals. Never resolve DNS or contact a user-supplied server.
  static boolean publicIp(String value) {
    if (value.matches("(?i)[23][0-9a-f]{3}:[0-9a-f:]{1,34}")) {
      try {
        return java.net.InetAddress.getByName(value) instanceof java.net.Inet6Address ip
            && !ip.getHostAddress().startsWith("2001:db8:");
      } catch (java.net.UnknownHostException invalid) { return false; }
    }
    if (!value.matches("(?:0|[1-9][0-9]{0,2})(?:[.](?:0|[1-9][0-9]{0,2})){3}")) return false;
    int[] n = Arrays.stream(value.split("[.]")).mapToInt(Integer::parseInt).toArray();
    int a = n[0], b = n[1], c = n[2];
    return a > 0 && a < 224 && a != 10 && a != 127 && b <= 255 && c <= 255 && n[3] <= 255
        && !(a == 100 && b >= 64 && b <= 127) && !(a == 169 && b == 254)
        && !(a == 172 && b >= 16 && b <= 31) && !(a == 192 && (b == 168 || b == 0 && (c == 0 || c == 2)))
        && !(a == 198 && (b == 18 || b == 19 || b == 51 && c == 100)) && !(a == 203 && b == 0 && c == 113);
  }

  static boolean address(String value) {
    try {
      var uri = java.net.URI.create(value);
      return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
          && uri.getHost() != null && uri.getUserInfo() == null && uri.getRawQuery() == null
          && uri.getRawFragment() == null && uri.getPort() != 0 && uri.getPort() <= 65535;
    } catch (IllegalArgumentException invalid) { return false; }
  }

  private static void validate(JsonNode data) {
    require(data!=null && data.isObject() && data.path("cards").isArray() && data.path("services").isArray(),"资料结构无效");
    require(data.path("cards").size()<=150 && data.path("services").size()<=60 && data.toString().length()<=350000,"资源资料过大");
    inspect(data,0);
    TechnologyCatalog.check(data.path("technologies"));
    if (data.has("promptBody")) require(data.path("promptBody").isTextual()
        && data.path("promptBody").textValue().length()<=4000, "开发提示词需为 4000 字以内的文本");
    String routes = data.path("deployedRoutes").asText("").strip();
    if (!routes.isEmpty()) {
      var rows = routes.lines().filter(s -> !s.isBlank()).toList();
      require(rows.size()<=12, "最多记录 12 条部署路径");
      for (String row: rows) {
        String[] nodes=row.split("→|->",-1);
        require(nodes.length>=2 && nodes.length<=6,"每条部署路径需包含 2 至 6 个节点");
        for (String node:nodes) require(!node.isBlank() && node.strip().length()<=80,"请核对部署节点名称");
      }
    }
    var ids = new HashSet<String>();
    for (var c : data.path("cards")) {
      require(c.path("id").asText("").matches("[a-zA-Z0-9_-]{1,64}") && ids.add(c.path("id").asText())
          && !c.path("name").asText("").isBlank() && c.path("fields").isArray() && c.path("fields").size()<=80,"请核对资源名称、编号和字段");
      require(Set.of("必需","可选","待确认","不需要").contains(c.path("need").asText())
          && Set.of("待采购","采购中","已到位").contains(c.path("state").asText()),"请核对到位状态");
      for (var f : c.path("fields")) {
        String label = f.path("label").asText("").strip();
        require(!label.isEmpty(),"字段名称不能为空");
        require(!label.matches("(?i).*(密码|口令|密钥|私钥|password|passwd|token|secret|api[_ -]?key).*"),"请勿登记账号密码或密钥");
        for (String key : List.of("actual","goal")) {
          String value = f.path(key).asText("").strip();
          if (value.isEmpty()) continue;
          if ("服务器公网 IP".equals(label)) require(publicIp(value),"请填写有效的公网 IPv4 或 IPv6 地址");
          if (Set.of("项目访问地址","管理后台地址").contains(label))
            require(address(value),"请填写完整的 HTTP 或 HTTPS 地址，不含凭据、参数或片段");
        }
      }
    }
    for (var s : data.path("services")) require(!s.path("name").asText("").isBlank(),"服务名称不能为空");
  }

  @PostMapping(value="/technologies/preview", consumes="multipart/form-data")
  public JsonNode parse(@PathVariable long p, @PathVariable String env, @RequestParam MultipartFile file) {
    allow(manager(p,env));
    return TechnologyCatalog.parse(TechnologyCatalog.bytes(file));
  }

  @GetMapping
  public Map<String,Object> read(@PathVariable long p,@PathVariable String env,
      @RequestParam(defaultValue="false") boolean draft,@RequestParam(required=false) Integer version)
      throws JsonProcessingException {
    boolean edit = manager(p,env);
    if (draft || version!=null) allow(edit);
    var response = new LinkedHashMap<String,Object>();
    response.put("editable",edit);
    response.put("technologyCategories",TechnologyCatalog.CATEGORIES);
    response.put("revision",0);
    String sql = "SELECT revision,published,payload,created_at FROM project_resource_version WHERE project_id=? AND env_code=?";
    var rows = version!=null
        ? d.db.queryForList(sql+" AND revision=?",p,env,version)
        : d.db.queryForList(sql+(draft?"":" AND published=1")+" ORDER BY revision DESC LIMIT 1",p,env);
    if (!rows.isEmpty()) {
      var row = rows.getFirst();
      var data = JSON.readTree((String)row.get("payload"));
      response.put("revision",row.get("revision"));
      response.put("updated",row.get("created_at").toString());
      response.put("published",row.get("published"));
      response.put("data",draft ? data : memberView(data));
    } else require(version==null,"版本不存在");
    if(draft) response.put("history",d.db.queryForList(
        "SELECT revision,CAST(published AS UNSIGNED) published,created_at,CAST(author_id AS CHAR) author FROM project_resource_version WHERE project_id=? AND env_code=? ORDER BY revision DESC LIMIT 30",p,env));
    return response;
  }

  // Only older clients explicitly requesting a private draft use publish=false.
  public record Save(Integer revision, Boolean publish, JsonNode data) {}

  Map<String,Object> technologies(long p,String env) {
    var resource=resource(p,env,false);
    var data=(JsonNode)resource.get("data");
    return Map.of("environment",env,"revision",resource.get("revision"),"categories",TechnologyCatalog.CATEGORIES,
        "technologies",data!=null && data.has("technologies") ? data.path("technologies") : JSON.createArrayNode());
  }

  private Map<String,Object> resource(long p,String env,boolean draft) {
    try { return read(p,env,draft,null); }
    catch (JsonProcessingException e) { throw new IllegalStateException(e); }
  }

  Map<String,Object> importTechnology(long p,String env,int revision,byte[] bytes,boolean preview) {
    if(!Objects.equals(revision,resource(p,env,false).get("revision"))) throw conflict();
    var snapshot=resource(p,env,true);
    if(!Objects.equals(revision,snapshot.get("revision")))
      throw DeveloperApi.stale("存在历史未公开版本，请管理人员先在资源页核对并保存");
    var data=(ObjectNode)snapshot.get("data");
    if(data==null) {
      data=JSON.createObjectNode();
      data.putArray("cards");
      data.putArray("services");
    }
    var before=data.path("technologies");
    var incoming=TechnologyCatalog.parse(bytes);
    var after=TechnologyCatalog.merged(before,incoming);
    data.set("technologies",after);
    validate(data);
    int added=after.size()-before.size();
    if(preview) return Map.of("result","PREVIEW","revision",revision,"added",added,
        "matched",incoming.size()-added,"technologies",incoming);
    try { save(p,env,new Save(revision,true,data)); }
    catch (JsonProcessingException e) { throw new IllegalStateException(e); }
    return Map.of("result","TECHNOLOGY_PUBLISHED","environment",env,"revision",revision+1,
        "added",added,"matched",incoming.size()-added,"total",after.size());
  }

  @PostMapping("/preview")
  public JsonNode preview(@PathVariable long p,@PathVariable String env,@RequestBody Save form) {
    allow(manager(p,env));
    validate(form.data());
    return memberView(form.data());
  }

  @PutMapping
  @Transactional
  public Map<String,Object> save(@PathVariable long p,@PathVariable String env,@RequestBody Save form)
      throws JsonProcessingException {
    allow(manager(p,env));
    validate(form.data());
    d.one("SELECT id FROM project WHERE id=? AND deleted=0 FOR UPDATE",p);
    int rev = d.db.queryForObject(
      "SELECT COALESCE(MAX(revision),0) FROM project_resource_version WHERE project_id=? AND env_code=?",Integer.class,p,env);
    if (!Objects.equals(form.revision(),rev)) throw conflict();
    boolean publish=!Boolean.FALSE.equals(form.publish());
    try {
      d.db.update("INSERT INTO project_resource_version(project_id,env_code,revision,published,payload,author_id) VALUES(?,?,?,?,?,?)",
          p,env,rev+1,publish,JSON.writeValueAsString(form.data()),d.uid());
    } catch (org.springframework.dao.DuplicateKeyException e) {
      throw conflict();
    }
    if(publish) d.signal(p,"RESOURCE",p);
    return read(p,env,true,null);
  }
}
