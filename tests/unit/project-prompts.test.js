import { expect, it } from "vitest";
import { projectPrompts } from "../../gogoscrum-web-client/src/v3/projectPrompts.js";
import { aiText } from "../../gogoscrum-web-client/src/v3/resources.js";

it("only offers production for the live MissGel project, even when the private repo name is hidden", () => {
  const id = "1586747835737526272";
  for (const repo of ["", "CUHK-IDM/missgel-workspace"]) {
    const { production, test } = projectPrompts(repo, "MGL", id);
    for (const v of ["--match-head-commit", "MissGel production", "无需管理员", "X-MissGel-Revision", "https://dashboard.missgel.net/", "401"]) {
      expect(production).toContain(v);
    }
    expect(production).not.toMatch(/startup:read|MissGEL\.env|--admin/);
    const { local } = projectPrompts(repo, "MGL", id);
    expect(test).toContain("missgel-staging.yml");
    expect(local).toContain("startup:read");
    expect(local).toContain("/projects/" + id + "/resources");
    for (const text of [local, test, production, aiText({}, "", "", "", true), aiText({}, "MGL-T3", "岗位管理", "", true)]) {
      expect(text).toContain("/api/knowledge/directory");
      expect(text).not.toMatch(/排除.*个人|缺少任务号|缺编号先|固定提交和发布边界|禁止代审/);
    }
    expect(aiText({promptBody: "核对岗位"}, "MGL-T3", "验收", "", true)).toContain("核对岗位");
    expect(aiText({}, "MGL-T3", "验收", "", true)).toContain("[MGL-T3]");
  }
  expect(projectPrompts("", "MGL", "1586747835737526273").production).toBe("");
  expect(projectPrompts("org/another", "MGL", id).production).toBe("");
  expect(projectPrompts("", "OTHER", id).production).toBe("");
  expect(aiText({}, "MGL-T3", "测试", "", true)).toContain("MissGel production");
  expect(aiText({}, "MGL-T3", "测试", "", true)).not.toContain("逐次亲自审批");
  expect(aiText({}, "OMS-T3")).toContain("逐次亲自审批");
});

it("MissGel local setup distinguishes browser downloads, scoped CLI and offline reuse", () => {
  const id = "1234567890123456789";
  const { local, test } = projectPrompts("", "MGL", id);
  for (const value of [
    "05 部署运维",
    "MissGEL.env",
    "下载百炼配置",
    "--file",
    "--check",
    "--token-file",
    "--token-stdin",
    "startup:read",
    "readBailianStartup",
    "个人设置",
    "files:read",
    "401",
    "403",
    "https://management.cuhkidm.com/api/developer/v1/projects/" +
      id +
      "/startup/bailian",
    "/projects/" + id + "/knowledge",
    "/api/knowledge/status",
    "禁止覆盖",
  ])
    expect(local).toContain(value);
  expect(local.indexOf("--check")).toBeLessThan(local.indexOf("--token-file"));
  expect(local).not.toMatch(
    /mgp_|DASHSCOPE_API_KEY=|kb:setup|missgel-workspace\.git/,
  );
  expect(test).not.toMatch(/startup:read|MissGEL\.env/);
  expect(test).toContain("missgel-staging.yml");
});

it("Other projects do not receive the MissGel credential workflow", () => {
  for (const repo of ["", "CUHK-IDM/cuhk-idm-management"]) {
    expect(projectPrompts(repo, "OMS", "456").local).not.toMatch(
      /startup:read|MissGEL\.env|百炼/,
    );
  }
});
