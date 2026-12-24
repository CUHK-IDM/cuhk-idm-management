package com.shimi.gogoscrum.delivery;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import org.springframework.context.annotation.*;

// Only on the test classpath. Does not replace application authentication or webhook validation.
@Configuration
@Profile("github-fixture")
public class GitHubFixture {
  @Primary
  @Bean
  GitHubClient isolatedGitHub() throws IOException {
    return new GitHubClient("","") {
      @Override JsonNode request(String path,String credential,JsonNode body,long scope) {
        var node=TaskApi.JSON.createObjectNode();
        if(path.equals("/users/fixture-org")) return node.put("type","Organization").put("id",301).put("login","fixture-org");
        if(path.equals("/users/fixture-dev") || path.equals("/users/fixture-test"))
          return node.put("type","User").put("id",path.endsWith("dev")?411:422).put("login",path.substring(7));
        if(path.equals("/repos/acme/sample"))
          return node.put("id",1234).put("full_name","acme/sample").put("private",false).put("visibility","public");
        if(path.startsWith("/repos/acme/sample/commits?sha=develop"))
          return TaskApi.JSON.createArrayNode().add(node.put("sha","b".repeat(40)));
        if(path.startsWith("/repos/acme/sample/commits/")){
          String sha=path.split("/")[5].split("[?]")[0];
          String message=sha.startsWith("0")?"[OMS-T"+Integer.parseInt(sha.substring(0,6))+"] 实现测试":"待关联的修复";
          node.put("sha",sha);
          node.putObject("author").put("id",sha.startsWith("f")?422:411).put("login",sha.startsWith("f")?"fixture-test":"fixture-dev");
          node.putObject("commit").put("message",message);
          return node;
        }
        throw new Failure("MISSING",0);
      }
    };
  }
}
