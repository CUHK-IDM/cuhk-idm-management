package com.shimi.gogoscrum.delivery;

import java.net.URI;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.web.context.annotation.RequestScope;

/** 同一请求内任务、提测快照和汇总共用私库授权结果。跨请求不缓存授权。 */
@Component
@RequestScope
public class OutputVisibility {
  private final GitHubClient github;
  private final Delivery d;
  private final Map<Long,Map<String,GitHubClient.Repo>> bindings = new HashMap<>();
  private final Map<GitHubClient.Repo,Boolean> checked = new HashMap<>();

  public OutputVisibility(GitHubClient github, Delivery d) {
    this.github = github;
    this.d = d;
  }

  static String repository(Object url) {
    try {
      URI uri = URI.create(String.valueOf(url));
      if (!"github.com".equalsIgnoreCase(uri.getHost())) return null;
      String[] parts = uri.normalize().getPath().split("/");
      if (parts.length < 3) return null;
      return (parts[1]+"/"+parts[2].replaceFirst("(?i)\\.git$", "")).toLowerCase(Locale.ROOT);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  public boolean visible(long project, Object url) {
    String name = repository(url);
    if (name == null) return true;
    var repo = bindings.computeIfAbsent(project, p -> {
      var byName = new HashMap<String,GitHubClient.Repo>();
      for (var row : d.db.queryForList("SELECT * FROM github_repository_binding WHERE project_id=? AND is_private=1",p)) {
        var bound = GitHubCommits.repo(row);
        byName.put(bound.name().toLowerCase(Locale.ROOT),bound);
      }
      return byName;
    }).get(name);
    return repo == null || checked.computeIfAbsent(repo, r -> {
      try {
        github.authorize(r,d.uid());
        return true;
      } catch (GitHubClient.Failure e) {
        return false;
      }
    });
  }

  public List<Map<String,Object>> filter(long project, List<Map<String,Object>> rows) {
    for (var row : rows) {
      if (!visible(project,row.get("url"))) redact(row);
      else if (row.get("submitted_commit") != null)
        row.put("submitted_commit", TaskApi.parse(row.get("submitted_commit")));
    }
    return rows;
  }

  static void redact(Map<String,Object> row) {
    // 保留平台内的归属、关联与时间，隐藏链接、标题、仓库名及提交标识。
    row.keySet().retainAll(Set.of("id","issue_id","project_id","author_id","author_name","progress_id",
          "created_at","round_no","conclusion","sprint_id","task_code","task_name","sprint_name"));
    row.put("restricted",true);
  }
}
