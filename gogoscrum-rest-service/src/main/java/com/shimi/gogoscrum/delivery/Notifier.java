package com.shimi.gogoscrum.delivery;

import com.shimi.gsf.util.SnowflakeIdGenerator;
import java.time.LocalDate;
import java.util.*;
import org.springframework.stereotype.Service;

/**
 * 站内通知。业务代码只调用 emit；当前实现写入 notification 表，并在事务提交后通过 WebSocket 提示刷新。
 * 后续接入邮件或企业微信时只改这里。
 */
@Service
public class Notifier {
  final Delivery d;

  public Notifier(Delivery d) {
    this.d = d;
  }

  public void emit(
      String code, long p, String type, long target, String title, String body, Collection<?> recipients) {
    emit(code, p, type, target, title, body, recipients, false, d.uid());
  }

  /** daily=true 时同一接收人、同一事件、同一目标每天最多一条（定时提醒）。 */
  public void emit(
      String code,
      long p,
      String type,
      long target,
      String title,
      String body,
      Collection<?> recipients,
      boolean daily,
      Long actor) {
    var sent = new HashSet<Long>();
    for (Object r : recipients) {
      if (r == null) continue;
      long u = Delivery.num(r);
      if (actor != null && u == actor && !daily) continue;
      if (!sent.add(u)) continue;
      d.db.update(
          "INSERT IGNORE INTO notification(id,project_id,recipient_id,event_code,target_type,target_id,title,body,actor_id,day_key)"
              + " VALUES(?,?,?,?,?,?,?,?,?,?)",
          SnowflakeIdGenerator.nextId(),
          p,
          u,
          code,
          type,
          target,
          title.length() > 200 ? title.substring(0, 200) : title,
          body == null ? null : body.length() > 1000 ? body.substring(0, 1000) : body,
          actor,
          daily ? java.sql.Date.valueOf(LocalDate.now()) : null);
    }
    if (!sent.isEmpty() && actor != null) d.signal(p, "NOTICE", target);
  }

  public List<Long> pms(long p) {
    return d.db.queryForList(
        "SELECT m.user_id FROM project_member m JOIN project_member_role r ON r.member_id=m.id AND r.role='PM'"
            + " JOIN user u ON u.id=m.user_id AND u.enabled=1 WHERE m.project_id=?",
        Long.class,
        p);
  }

  public List<Long> participants(long issueId) {
    var list =
        new ArrayList<>(
            d.db.queryForList(
                "SELECT owner_id FROM issue WHERE id=? AND owner_id IS NOT NULL", Long.class, issueId));
    list.addAll(
        d.db.queryForList(
            "SELECT user_id FROM issue_collaborator WHERE issue_id=?", Long.class, issueId));
    return list;
  }
}
