package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;

import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/projects/{p}/knowledge")
@Transactional
public class KnowledgeApi {
  private final Delivery d;

  private final Access access;

  public KnowledgeApi(Delivery d, Access access) {
    this.d = d;
    this.access = access;
  }

  public void checkEditor(long project, Long creator) {
    allow(access.read(project).editsKnowledge(creator));
  }

  public void folder(long p, Long dest, Long moving) {
    Set<Long> visited = new HashSet<>();
    while (dest != null) {
      require(visited.add(dest) && !dest.equals(moving), "不能将目录移入自身或下级目录");
      Object parent =
          d.one(
                  "SELECT parent_id FROM file WHERE project_id=? AND target_type='PROJECT_FILE' AND"
                      + " folder=1 AND id=? FOR UPDATE",
                  p,
                  dest)
              .get("parent_id");
      dest = parent == null ? null : num(parent);
    }
  }

  private static final String SQL =
      """
FROM (
SELECT CAST(f.id AS CHAR) id,IF(f.folder,'FOLDER',COALESCE(f.type,'OTHER')) kind,f.name,f.parent_id,f.size,f.updated_time,
f.updated_by_user_id,f.full_path,f.url_prefix,NULL revision,NULL share_url,NULL access_code,f.created_by_user_id creator_id FROM file f WHERE f.project_id=? AND f.target_type='PROJECT_FILE'
UNION ALL
SELECT CAST(id AS CHAR),'DOC',name,folder_id,size,updated_time,updated_by_user_id,NULL,NULL,revision,NULL,NULL,created_by_user_id FROM doc WHERE project_id=?
UNION ALL
SELECT CAST(id AS CHAR),'LINK',name,NULL,NULL,updated_time,updated_by,NULL,NULL,revision,url,access_code,created_by FROM knowledge_link WHERE project_id=? AND ?=1
) x LEFT JOIN user u ON u.id=x.updated_by_user_id WHERE 1=1
""";

  @GetMapping
  public Map<String, Object> list(
      @PathVariable long p,
      @RequestParam(required = false) Long folderId,
      @RequestParam(defaultValue = "") String keyword,
      @RequestParam(defaultValue = "") String kind,
      @RequestParam(defaultValue = "1") int page,
      @RequestParam(defaultValue = "30") int size,
      @RequestParam(defaultValue = "name") String sort) {
    var who = access.read(p);
    require(page > 0 && size >= 1 && size <= 100, "无效分页");
    var folders =
        d.db.queryForList(
            "SELECT id,parent_id,name FROM file WHERE project_id=? AND target_type='PROJECT_FILE'"
                + " AND folder=1 ORDER BY name,id",
            p);
    String query = SQL;
    var args =
        new ArrayList<Object>(List.of(p, p, p, filled(keyword) || "LINK".equals(kind) ? 1 : 0));
    if (filled(keyword)) {
      query += " AND LOCATE(?,x.name)>0";
      args.add(keyword.trim());
    } else if ("LINK".equals(kind)) query += " AND x.kind='LINK'";
    else if (folderId == null) query += " AND x.parent_id IS NULL";
    else {
      require(folders.stream().anyMatch(f -> num(f.get("id")) == folderId), "目录不存在");
      query += " AND x.parent_id=?";
      args.add(folderId);
    }
    if (filled(kind)) {
      query += " AND x.kind=?";
      args.add(kind);
    }
    int count = d.count("SELECT COUNT(*) " + query, args.toArray());
    query +=
        " ORDER BY (x.kind='FOLDER') DESC,"
            + ("recent".equals(sort) ? "x.updated_time DESC," : "")
            + "x.name,x.id,x.kind LIMIT ? OFFSET ?";
    args.add(size);
    args.add((page - 1L) * size);
    var rows = d.db.queryForList("SELECT x.*,u.nickname " + query, args.toArray());
    for (var row : rows) row.put("canEdit", who.editsKnowledge(row.remove("creator_id")));
    return Map.of("items", Access.out(rows), "folders", Access.out(folders), "total", count,
        "manageBailian", access.managesMembers(who) && d.any("SELECT 1 FROM project WHERE id=? AND code='MGL' AND deleted=0", p));
  }

  public record Change(String name, Long folderId, Integer revision) {}

  @PutMapping("/{kind}/{id}")
  public void move(
      @PathVariable long p,
      @PathVariable String kind,
      @PathVariable long id,
      @RequestBody Change a) {
    var who = access.read(p);
    require(filled(a.name()) && a.name().length() <= 128, "名称长度应为 1 至 128 字");
    d.one("SELECT id FROM project WHERE id=? FOR UPDATE", p);
    boolean doc = "DOC".equals(kind);
    var item = d.one(doc
        ? "SELECT created_by_user_id FROM doc WHERE project_id=? AND id=? FOR UPDATE"
        : "SELECT created_by_user_id FROM file WHERE project_id=? AND id=? AND target_type='PROJECT_FILE' FOR UPDATE", p, id);
    allow(who.editsKnowledge(item.get("created_by_user_id")));
    folder(p, a.folderId(), doc ? null : id);
    if (doc) {
      if (d.db.update(
              "UPDATE doc SET"
                  + " name=?,folder_id=?,category_id=NULL,updated_time=NOW(),updated_by_user_id=?,revision=revision+1"
                  + " WHERE project_id=? AND id=? AND revision=?",
              a.name().trim(),
              a.folderId(),
              d.uid(),
              p,
              id,
              a.revision())
          != 1) throw conflict();
    } else {
      require(
          d.db.update(
                  "UPDATE file SET name=?,parent_id=?,updated_time=NOW(),updated_by_user_id=? WHERE"
                      + " project_id=? AND id=? AND target_type='PROJECT_FILE'",
                  a.name().trim(),
                  a.folderId(),
                  d.uid(),
                  p,
                  id)
              == 1,
          "文件不存在");
    }
    d.log("KNOWLEDGE_EDIT", id);
    d.signal(p, "KNOWLEDGE", id);
  }
}
