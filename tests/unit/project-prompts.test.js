import { expect, it } from "vitest";
import { projectPrompts } from "../../gogoscrum-web-client/src/v3/projectPrompts.js";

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
