package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;
import static com.shimi.gogoscrum.delivery.GitHubClient.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Only committed, non-withdrawn outputs of a bound project can schedule a lookup.
 * Never hold a task lock, or even a database connection, during HTTP requests. */
@Service
public class GitHubCommits {
  private final Delivery d;
  private final GitHubClient github;
  private final TransactionTemplate tx;
  private final AtomicBoolean busy = new AtomicBoolean();

  public GitHubCommits(Delivery d, GitHubClient github, TransactionTemplate tx) {
    this.d = d;
    this.github = github;
    this.tx = tx;
  }

  static Repo repo(Map<String,Object> row) {
    return new Repo(num(row.get("project_id")), row.get("repo").toString(),
        num(row.get("repository_id")), num(row.get("installation_id")),
        Boolean.TRUE.equals(row.get("is_private")) || "1".equals(String.valueOf(row.get("is_private"))));
  }

  static final String JOIN = """
      FROM github_repository_binding b
      JOIN task_output o ON o.project_id=b.project_id AND o.github_repo=b.repo
      JOIN issue i ON i.id=o.issue_id AND i.project_id=b.project_id
      JOIN project p ON p.id=b.project_id AND p.deleted=0
      LEFT JOIN issue_progress x ON x.id=o.progress_id
      LEFT JOIN github_commit_lookup l ON l.binding_id=b.id AND l.ref_key=o.github_ref
      """;

  // Transient outages recover indefinitely. Probe bad links and credentials much less often.
  static long retrySeconds(Failure failure, int attempts) {
    return switch (failure.state) {
      case "LIMIT" -> Math.max(1, failure.delay);
      case "AUTH", "DENIED" -> 3600;
      case "MISSING" -> 21600;
      default -> Math.max(failure.delay, Math.min(1800L, 30L << Math.clamp(attempts - 1, 0, 6)));
    };
  }

  @Async("asyncExecutor")
  @Scheduled(fixedDelay = 3000, initialDelay = 4000)
  public void sync() {
    if (!ScheduledJobOwner.active()) return;
    if (!busy.compareAndSet(false,true)) return;
    try {
      var jobs = d.db.queryForList("SELECT DISTINCT b.*,o.github_ref " + JOIN + """
          WHERE x.withdrawn_at IS NULL AND o.github_ref IS NOT NULL
            AND (l.binding_id IS NULL OR l.retry_at<=NOW()
                 OR (l.retry_at IS NULL AND l.state<>'READY'))
          ORDER BY b.id, o.github_ref LIMIT 8
          """);
      for (var job : jobs) process(job);
      for (var job : d.db.queryForList("""
          SELECT b.*,q.sha github_ref FROM github_capture q
          JOIN github_repository_binding b ON b.id=q.binding_id
          JOIN github_feed f ON f.binding_id=b.id AND f.branch=q.branch
          LEFT JOIN github_commit_lookup l ON l.binding_id=b.id AND l.ref_key=q.sha
          WHERE q.state='QUEUED' AND (l.binding_id IS NULL OR l.retry_at<=NOW())
          ORDER BY q.id LIMIT 6
          """)) process(job);
    } finally {
      busy.set(false);
    }
  }

  private void process(Map<String,Object> job) {
    long id = num(job.get("id"));
    String ref = job.get("github_ref").toString();
    // Recover after a restart, and prevent another instance from submitting the same job.
    Integer attempt = tx.execute(status -> {
      if (!d.any("SELECT 1 FROM github_repository_binding WHERE id=? FOR UPDATE",id)) return null;
      d.db.update("""
          INSERT IGNORE INTO github_commit_lookup(binding_id,ref_key,state,retry_at)
          VALUES(?,?,'PENDING',NOW())
          """,id,ref);
      int claimed = d.db.update("""
          UPDATE github_commit_lookup SET state='PENDING',attempts=attempts+1,retry_at=NOW()+INTERVAL 2 MINUTE
          WHERE binding_id=? AND ref_key=? AND state<>'READY' AND (retry_at IS NULL OR retry_at<=NOW())
          """,id,ref);
      if (claimed == 0) return null;
      return d.db.queryForObject("SELECT attempts FROM github_commit_lookup WHERE binding_id=? AND ref_key=?",
          Integer.class,id,ref);
    });
    if (attempt == null) return;
    try {
      JsonNode meta = ref.length()==40 && d.any(
          "SELECT 1 FROM github_commit_cache WHERE binding_id=? AND sha=?",id,ref)
          ? null : github.fetch(repo(job),ref);
      String sha = meta == null ? ref : meta.get("sha").asText();
      tx.executeWithoutResult(status -> {
        if (!d.any("SELECT 1 FROM github_repository_binding WHERE id=? FOR UPDATE",id)) return;
        if (meta != null) d.db.update("""
            INSERT INTO github_commit_cache(binding_id,sha,metadata) VALUES(?,?,?)
            ON DUPLICATE KEY UPDATE sha=sha
            """,id,sha,meta.toString());
        d.db.update("""
            UPDATE github_commit_lookup SET state='READY',sha=?,retry_at=NULL
            WHERE binding_id=? AND ref_key=?
            """,sha,id,ref);
      });
    } catch (Failure ex) {
      long delay = retrySeconds(ex, attempt);
      d.db.update("""
          UPDATE github_commit_lookup SET state=?,retry_at=TIMESTAMPADD(SECOND,?,NOW())
          WHERE binding_id=? AND ref_key=?
          """,ex.state,delay,id,ref);
    }
  }
}
