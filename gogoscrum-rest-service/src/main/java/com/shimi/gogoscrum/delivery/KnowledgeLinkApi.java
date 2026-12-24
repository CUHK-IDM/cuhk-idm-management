package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import com.shimi.gsf.util.SnowflakeIdGenerator;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Map;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/projects/{p}/knowledge/links")
@Transactional
public class KnowledgeLinkApi {
  private final Delivery d;

  private final Access access;

  public KnowledgeLinkApi(Delivery d, Access access) {
    this.d = d;
    this.access = access;
  }

  private void checkEditor(long p, long id) {
    var who = access.read(p);
    var link = d.one("SELECT created_by FROM knowledge_link WHERE project_id=? AND id=? FOR UPDATE", p, id);
    allow(who.editsKnowledge(link.get("created_by")));
  }

  record Link(String name, String url, String accessCode, Integer revision) {
    void validate() {
      require(filled(name) && name.length() <= 128, "名称需填写 1 至 128 个字符");
      require(accessCode == null || accessCode.length() <= 64, "提取码最多 64 个字符");
      require(filled(url) && url.length() <= 2048, "请填写网盘分享地址，最多 2048 个字符");
      // A share opens in the browser. Never fetch the URL from the application server.
      try {
        URI uri = new URI(url.strip());
        if (("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
            && uri.getHost() != null && uri.getUserInfo() == null
            && uri.getPort() <= 65535) return;
      } catch (URISyntaxException ignored) {
        // Use the same actionable message for malformed and unsupported addresses.
      }
      require(false, "请填写完整的 http 或 https 分享链接，不要包含登录账号和密码");
    }

    String code() {
      return filled(accessCode) ? accessCode.strip() : null;
    }
  }

  @GetMapping
  public Map<String, Object> list(
      @PathVariable long p,
      @RequestParam(defaultValue = "") String keyword,
      @RequestParam(defaultValue = "1") int page) {
    var who = access.read(p);
    require(page > 0, "无效页码");
    String where = " WHERE l.project_id=? AND LOCATE(?,l.name)>0";
    var rows = d.db.queryForList(
        """
        SELECT CAST(l.id AS CHAR) id,l.name,l.url,l.access_code AS accessCode,l.revision,
               l.updated_time,l.created_by,u.nickname FROM knowledge_link l LEFT JOIN user u ON l.updated_by=u.id
        """ + where + " ORDER BY l.updated_time DESC,l.id DESC LIMIT 30 OFFSET ?",
        p, keyword.strip(), (page - 1L) * 30);
    for (var row : rows) row.put("canEdit", who.editsKnowledge(row.remove("created_by")));
    return Map.of("items", rows, "total",
        d.count("SELECT COUNT(*) FROM knowledge_link l" + where, p, keyword.strip()));
  }

  @PostMapping
  public Map<String, String> create(@PathVariable long p, @RequestBody Link input) {
    var who = access.read(p);
    allow(who.formal() || who.admin());
    input.validate();
    long id = SnowflakeIdGenerator.nextId();
    d.db.update(
        "INSERT INTO knowledge_link(id,project_id,name,url,access_code,created_by,updated_by)"
            + " VALUES (?,?,?,?,?,?,?)",
        id, p, input.name().strip(), input.url().strip(), input.code(), d.uid(), d.uid());
    d.log("LINK_CREATE", id);
    return Map.of("id", Long.toString(id));
  }

  @PutMapping("/{id}")
  public void update(@PathVariable long p, @PathVariable long id, @RequestBody Link input) {
    checkEditor(p, id);
    input.validate();
    if (d.db.update(
        "UPDATE knowledge_link SET name=?,url=?,access_code=?,revision=revision+1,"
            + "updated_time=NOW(3),updated_by=? WHERE project_id=? AND id=? AND revision=?",
        input.name().strip(), input.url().strip(), input.code(), d.uid(), p, id, input.revision()) != 1)
      throw conflict();
    d.log("LINK_UPDATE", id);
  }

  @DeleteMapping("/{id}")
  public void delete(@PathVariable long p, @PathVariable long id, @RequestParam int revision) {
    checkEditor(p, id);
    if (d.db.update("DELETE FROM knowledge_link WHERE project_id=? AND id=? AND revision=?",
        p, id, revision) != 1) throw conflict();
    d.log("LINK_DELETE", id);
  }
}
