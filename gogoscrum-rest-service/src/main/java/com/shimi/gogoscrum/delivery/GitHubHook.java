package com.shimi.gogoscrum.delivery;

import static com.shimi.gogoscrum.delivery.Delivery.*;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
public class GitHubHook {
  private final Delivery d;
  public GitHubHook(Delivery d) { this.d=d; }

  static boolean signed(String secret, byte[] body, String signature) {
    if (signature == null || !signature.matches("sha256=[0-9a-f]{64}")) return false;
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
      return MessageDigest.isEqual(mac.doFinal(body), HexFormat.of().parseHex(signature.substring(7)));
    } catch (java.security.GeneralSecurityException e) {
      throw new IllegalStateException(e);
    }
  }

  @PostMapping(value="/hooks/github/{id}",consumes="application/json")
  @Transactional
  public Map<String,Object> receive(@PathVariable long id,HttpServletRequest req) throws IOException {
    String delivery=req.getHeader("X-GitHub-Delivery"), event=req.getHeader("X-GitHub-Event");
    allow(delivery!=null && delivery.matches("[A-Za-z0-9_-]{1,80}") && ("push".equals(event)||"ping".equals(event)));
    int limit=5*1024*1024;
    require(req.getContentLengthLong()<=limit,"事件太大，请使用补采");
    byte[] body=req.getInputStream().readNBytes(limit+1);
    require(body.length<=limit,"事件太大，请使用补采");
    var rows=d.db.queryForList("""
        SELECT f.secret,f.branch,b.repository_id,b.repo,b.installation_id
        FROM github_feed f JOIN github_repository_binding b ON b.id=f.binding_id WHERE f.binding_id=? FOR UPDATE
        """,id);
    allow(!rows.isEmpty() && signed(rows.getFirst().get("secret").toString(),body,req.getHeader("X-Hub-Signature-256")));
    var config=rows.getFirst();
    JsonNode payload;
    try { payload=TaskApi.JSON.readTree(body); }
    catch(IOException ex) { throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST); }
    allow(payload!=null && payload.path("repository").path("id").asLong()==num(config.get("repository_id"))
        && payload.path("repository").path("full_name").asText().equalsIgnoreCase(config.get("repo").toString()));
    if(payload.has("installation")) allow(payload.path("installation").path("id").asLong(-1)==num(config.get("installation_id")));
    if ("ping".equals(event)) return Map.of("ping",true);
    if (!("refs/heads/"+config.get("branch")).equals(payload.path("ref").asText()) || payload.path("deleted").asBoolean())
      return Map.of("ignored",true);
    var commits=payload.path("commits");
    require(commits.isArray() && commits.size()<=2048,"无效的提交列表");
    if (d.db.update("INSERT IGNORE INTO github_delivery(binding_id,delivery_id) VALUES(?,?)",id,delivery)==0)
      return Map.of("duplicate",true);
    int count=0;
    for(var commit:commits){
      String sha=commit.path("id").asText();
      require(sha.matches("[a-f0-9]{40}"),"无效的提交标识");
      count+=d.db.update("""
          INSERT IGNORE INTO github_capture(binding_id,sha,branch,source,sender_id) VALUES(?,?,?,'PUSH',?)
          """,id,sha,config.get("branch"),payload.path("sender").path("id").asLong());
    }
    d.db.update("UPDATE github_feed SET last_event=NOW() WHERE binding_id=?",id);
    return Map.of("queued",count);
  }
}
