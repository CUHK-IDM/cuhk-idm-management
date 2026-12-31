// Isolated database only. Fixtures never use real Bailian or Management credentials.
import assert from "node:assert/strict";
import fs from "node:fs";
import { randomUUID } from "node:crypto";
import { client } from "./client.mjs";

assert.equal(process.env.DELIVERY_FIXTURE, "isolated");
const host = process.env.DELIVERY_HOST || "http://127.0.0.1:18080";
assert.equal(new URL(host).hostname, "127.0.0.1");
const [admin] = JSON.parse(fs.readFileSync(".local/accounts.json"));
const { pid } = JSON.parse(fs.readFileSync(".local/baseline.json"));
const pm = client(),
  dev = client();
await pm.login(admin.username, admin.password);
const { id } = await pm.call("/projects", {
  code: "MGL",
  name: "百炼启动回归",
  description: "隔离测试",
});
const project = "/projects/" + id,
  api = "/developer/v1",
  tokens = api + "/personal-tokens";
const [user] = await pm.call("/users/batch", {
  projectId: id,
  rows: [{ username: "teststartup", nickname: "启动开发者", roles: ["DEV"] }],
});
const pwd = randomUUID();
await dev.login(user.username, user.password);
await dev.call(
  "/users/my/pwd",
  { oldPassword: user.password, newPassword: pwd },
  "PUT",
);
await dev.call("/projects", undefined, "GET", 401);
await dev.login(user.username, pwd);
const grant = {
  name: "启动配置测试",
  expiresAt: new Date(Date.now() + 3600000).toISOString(),
  scopes: ["startup:read"],
  projectIds: [id],
};
await pm.call(tokens, { ...grant, projectIds: [pid] }, "POST", 403);
await dev.call(tokens, grant, "POST", 403);
await pm.call(project + "/workflow/member-api", {enabled:true, revision:(await pm.call(project + "/me")).settings.permission_revision}, "PUT");
const read = await dev.call(tokens, grant);
const old = await pm.call(tokens, {
  ...grant,
  scopes: ["requirements:read", "files:read"],
});
const path = project + "/startup/bailian";
async function check(auth, status, route = path) {
  const res = await fetch(host + api + route, {
    headers: auth ? { Authorization: "Bearer " + auth.accessToken } : {},
  });
  assert.equal(res.status, status, route + " HTTP " + res.status);
  assert.match(res.headers.get("cache-control"), /no-store/);
  return res.json();
}
await check(null, 401);
await check(old, 403);
await check(read, 403, "/projects/" + pid + "/startup/bailian");
await check(read, 403, project + "/requirements/MGL-1?view=design");
const info = await check(read, 200, "/me");
assert.deepEqual(info.projects[0].capabilities, ["readBailianStartup"]);
await check(read, 404);
const meta = { projectId: id, targetType: "PROJECT_FILE" };
const dir = (await pm.call(project + "/knowledge")).folders.find(
  (f) => !f.parent_id && f.name === "05 部署运维",
);
assert(dir);
async function upload(who, content) {
  const name = "MissGEL.env";
  const ticket = await who.call(
    "/files/token?fileName=" +
      name +
      "&projectId=" +
      id +
      "&targetType=PROJECT_FILE",
  );
  const body = new FormData();
  body.set("path", ticket.path);
  body.set("targetFileName", ticket.targetFileName);
  body.set("file", new Blob([content]), name);
  const fullPath = await who.call("/files/upload", body);
  return who.call("/files", {
    ...meta,
    parent: { id: dir.id },
    name,
    fullPath,
    urlPrefix: "/lfs",
    type: "OTHER",
    size: content.length,
    storageProvider: "LOCAL",
    folder: false,
  });
}
const fake = {
  KB_WORKSPACE: "demo-space",
  KB_CHAT_ID: "aid-demo",
  DASHSCOPE_API_KEY: "demo-only-" + randomUUID(),
};
const content =
  "\uFEFF# test\r\n" +
  Object.entries(fake)
    .map(([k, v]) => k + '="' + v + '"')
    .join("\r\n");
for (const [u, v] of [
  [dev, content],
  [pm, content + "\nOTHER_VAR=extra"],
  [pm, content + "\nKB_WORKSPACE=duplicate"],
]) {
  const bad = await upload(u, v);
  const rejected = await check(read, 422);
  assert(!JSON.stringify(rejected).includes(fake.DASHSCOPE_API_KEY));
  await u.call("/files/" + bad.id, undefined, "DELETE");
}
const trusted = await upload(pm, content);
assert.deepEqual(await check(read, 200), fake);
const sessionPath = host + project + "/knowledge/startup/bailian";
const browserRead = () =>
  fetch(sessionPath, { headers: { cookie: dev.cookie() } });
const fileRead = () =>
  fetch(host + "/lfs" + trusted.fullPath, {
    headers: { cookie: dev.cookie() },
  });
const download = await browserRead();
assert.equal(download.status, 200);
assert.match(
  download.headers.get("content-disposition"),
  /attachment; filename="MissGEL.env"/,
);
assert.match(download.headers.get("cache-control"), /no-store/);
assert.equal(
  await download.text(),
  Object.entries(fake)
    .map(([k, v]) => k + "=" + v + "\n")
    .join(""),
);
assert.equal((await fileRead()).status, 200);
const replace = (who, data, status) => {
  const form = new FormData();
  form.set("file", new Blob([data]), "MissGEL.env");
  form.set("id", trusted.id);
  form.set("previous", trusted.fullPath);
  return who.call(sessionPath.slice(host.length) + "/replace", form, "POST", status);
};
await replace(dev, content, 403);
await replace(pm, content + "\nKB_WORKSPACE=duplicate", 422);
assert.deepEqual(await check(read, 200), fake);
const next = { ...fake, KB_CHAT_ID: "aid-updated" };
await replace(pm, content.replace(fake.KB_CHAT_ID, next.KB_CHAT_ID), 200);
await replace(pm, content, 409);
assert.deepEqual(await check(read, 200), next);
assert.equal((await browserRead()).status, 200);
assert.equal((await fileRead()).status, 403);
assert.notEqual((await fetch(sessionPath, { redirect: "manual" })).status, 200);
await upload(pm, content);
await check(read, 409);
const mid = (await pm.call(project + "/people")).find(
  (m) => m.user_id === String(user.id),
).member_id;
const revision = (await pm.call(project + "/me")).settings.permission_revision;
await pm.call(
  project + "/members/" + mid + "/roles",
  { revision, roles: ["GUEST"] },
  "PUT",
);
await check(read, 403);
assert.equal((await browserRead()).status, 403);
assert.equal((await fileRead()).status, 403);
assert.equal((await check(read, 200, "/me")).projects.length, 0);
await dev.call(tokens + "/" + read.tokenId, undefined, "DELETE");
await check(read, 401);
console.log(
  "Bailian startup: isolated scoped download, file trust, ambiguity, format, guest and revocation OK",
);
