# API 接口文档

## 项目技术选型和自动同步

网页会话使用 `/api/projects/{p}/resources/{env}`，环境为 prod、test 或 dev。系统管理员或项目经理可用 `POST /technologies/preview` 上传 multipart 字段 file 解析选型表。预览不保存，返回标准化条目。资源 GET 额外返回 technologyCategories。管理员确认后，PUT 当前资源并提交 revision 和 data，选型列表位于 data.technologies。成功保存立即更新正式成员可见视图，版本冲突返回 409。旧客户端显式传 publish=false 仍可保留私有草稿。预算、试算输入、私有备注及隐藏字段不会随保存公开。

个人令牌使用[开发者手册](developer-api/开发者手册.md)第 2.5 节的技术选型接口，读取和导入分别校验令牌范围与项目权限。上传预览和保存共用同一解析器。

## 项目开关、成员与删除

以下接口使用网页登录会话和站点 API 前缀。个人令牌不能调用管理操作。路径中的项目、账号、需求及任务 ID 按十进制字符串传递。

| 入口 | 操作 |
| --- | --- |
| `PUT /projects/{p}/workflow/testing` 或 `/projects/{p}/workflow/member-api` | 系统管理员或项目经理提交 `{"enabled":true,"revision":0}`。revision 取项目 me 的 settings.permission_revision，发生冲突后重新读取。两项默认关闭。 |
| `GET /projects/{p}/member-candidates` | 系统管理员或项目经理读取可加入的现有账号。 |
| `POST /projects/{p}/enroll` | 提交已有 userId，或提交 username、password 和可选 nickname。注册及加入项目在同一事务内完成，默认授予开发角色，新账号首次登录必须修改密码。 |
| `GET /projects/{p}/removal/{kind}/{id}` | 仅系统管理员。kind 为 requirements 或 tasks。返回 name、tasks、version，先展示永久删除范围。 |
| `DELETE /projects/{p}/removal/{kind}/{id}?version=...` | 仅系统管理员。携带上一步的 version。范围或版本变化时需重新预览并确认。删除需求同时永久删除全部关联任务。 |

关闭测试后，开发任务可直接完成，待测试、测试中和待归档任务回到执行中。保留既往用例和测试记录，禁用测试操作。个人开发者接口的权限、任务完成及拆解参数见[开发者手册](developer-api/开发者手册.md)。

## 个人令牌与开发者接口

对外接口使用独立前缀 `/api/developer/v1`。调用前先到头像 → 个人设置 → 开发者令牌，创建当前项目的个人访问令牌。项目内帮助和可复制模板按权限展示。网页登录接口继续使用会话和 CSRF 校验。

[开发者手册](developer-api/开发者手册.md) · [OpenAPI 3.1](developer-api/openapi.json) · [工具提示词](developer-api/提示词.md) · [录入示例](developer-api/README.md)

[完整 HTTP 请求、脚本及线上代理配置](developer-api/联调与上线.md)

## 项目选项与代码仓库

- 新项目只接受 SPRINT。PUT /projects/{p}/design-review 由项目经理或管理员提交 `{"enabled":true,"revision":0}`，revision 取 /projects/{p}/me 的 settings.permission_revision。默认关闭，省略评审人和需求、设计截止时间，负责人在网页提交设计后直接归档。已送审的记录走完原评审，开发者接口只保存草稿。
- 项目管理人员可 GET /projects/{p}/github/repository-references，POST 同一路径登记 `{"repository":"https://github.com/owner/repo.git"}` 或 DELETE 同一路径加 ?repository=owner%2Frepo 移除。待授权地址只供管理人员查询，不启动采集。原 POST /projects/{p}/github/repositories 通过 GitHub 授权校验后自动移除相同待授权地址。

## 删除前检查

- `GET /api/projects/{p}/teams/{id}/deletion-blockers` 按小组维护权限校验，列出该项目小组内尚未进入 DONE 阶段的工作。
- `GET /api/projects/{p}/sprints/{id}/deletion-blockers` 仅项目经理可查本项目未结束的非待办池迭代。返回全部关联需求、任务、项目事件以及仍有内容的节点展示提示。
- 结果为数组，kind 区分 TASK、REQUIREMENT、EVENT、STORY。工作项包含编号、名称、负责人和状态。清单为空时仍须调用原删除接口，服务端重新检查约束。
- `GET /api/projects/{p}/options` 增加 projectCode 供新建需求说明编号规则，未提前分配流水号。

## 项目资源

- 资源卡片状态为待采购、采购中或已到位，不再要求运行情况与核验日。成员投影包含应用场景 scene、推荐模板 template、静态部署路径 deployedRoutes。每行代表一条公开路径，最多 12 行，节点间以 → 或 -> 分隔，每行 2 至 6 个节点。节点可用全角竖线区分名称和说明，页面合并相同上游节点。
- 可选文本 promptBody 为当前环境的开发要求，最多 4000 字。随资源版本保存和公示。任务页只读取 prod 的最新公示版本，缺省时使用默认模板。
- GET /api/projects/{p}/resources/{env} 读取当前成员可见的最新公示快照。env 限 prod、test、dev。正式成员和系统管理员可读。
- 项目经理和管理员可传 draft=true 加载最新编辑版本与最近 30 条版本记录，可用 version 指定历史版本。POST 同路径下 /preview，传 data 返回成员可见投影。所有请求均按项目校验。
- PUT 同路径传 revision、publish 和 data。首次 revision 为 0，后续提交使用最新管理版本号。每次保存生成新版本，冲突返回 409，publish 为 true 才通知成员并更新公示。project_resource_version 按项目和环境分区保存历史快照。

## V3 迭代与帮助手册

- GET /api/projects/{p}/milestones 返回 nodes、stories、attachments 和服务器日期 today。附件元数据通过 event_id 或 sprint_id 关联节点，文件内容按需读取。正式成员及系统管理员可读。按节点类型和字符串 ID 关联图文，时间线优先使用 actual_day，否则使用 plan_day。
- POST /api/projects/{p}/milestones/{sprint或event}/{id} 接收 multipart 表单。revision 初始为 0，summary、demoUrl 可选。重复传入 keep 保留指定图片，未列出的旧图会删除。images 为新增图片，合计最多 6 张。仅真实 PM 和 ASSISTANT 可写。版本冲突返回 409。
- 同一表单支持 hidden（撤下或恢复）、event（JSON part，包含事件资料和可选 clearActual）以及 plan（JSON part，包含 start、end 两个 ISO 日期，限项目经理修改未结束的迭代）。向 /milestones/event/0 提交 event 可连同图片一起新增事件。成功返回字符串 id。节点变更与图文在同一事务中提交。撤下不删除原始事件或迭代，普通读者无法在大事记接口读取已撤下节点、图文或照片。
- 项目总览与迭代共用事件 ID。事件请求的 notes 是选填详细说明，最多 2000 字，与节点概览 summary 分开保存。
- 节点表单可用 files 追加附件。keepFiles 传要保留的旧附件 ID（逗号分隔），空串清空旧附件，省略时保留全部旧附件。新旧合计最多 3 个，每个不超过 5 MB。支持 PDF、JPG、PNG、UTF-8 的 TXT 和 MD。上传、移除与节点更新在同一事务内完成。
- GET /api/projects/{p}/milestones/attachments/{file} 校验项目、成员与节点可见性，按原文件名下载，禁止缓存。成员端在浏览器中按文件类型预览，MD 与 TXT 以纯文本显示。
- GET /api/projects/{p}/milestones/photos/{photo} 校验项目及查看权限，返回禁止缓存的图片。POST /api/sprints/{id}/close 保留 planned_end_date 并记录 closed_at。事件新增 SIGNING，创建和更新可用 actualDate 补录发生日期，未传时保留完成状态。
- GET /api/projects/{p}/help-scope 返回身份、菜单、操作权限及 participates、tests、designs、reviews。手册另按 case-targets 判断是否显示新增用例教程。项目身份接口 can 中新增 manageSprints、curateMilestones。

## V3 知识库权限

- `GET /api/projects/{p}/knowledge` 和 `GET /api/projects/{p}/knowledge/links` 的 items 包含 canEdit。客户端只根据该值展示行操作，写入时服务端依据原记录重新鉴权。
- 正式成员仅可修改自己创建的资料，真实 PM 和系统管理员可管理项目内全部资料。关闭分级不扩大此权限。适用于文档正文、公开状态、重命名、移动、删除及网盘链接。访客只读。无权修改返回 403，有权修改但文档或链接版本过期返回 409。
- 文件与在线文档按 created_by_user_id 判断，网盘链接按 created_by 判断。项目经理代编后创建人不变。文件按 ID 或路径删除均校验归属，默认目录和非空目录保留原有删除限制。

## V3 我的任务与自测

- `GET /api/projects/{p}/my-work` 的 tasks 覆盖待测和测试中任务，当日及逾期待测也进入 todo。completed 按任务去重，返回参与归档任务与实际执行并完成测试的记录，含 archived_at、tested_at、rounds。
- `GET /api/tasks/{id}/tester-options` 在分级模式下允许显式选择 TEST 成员和本任务参与者中的 DEV。自动候选仍排除参与者。建单、编辑、提测和改派均校验。测试人可在 WAIT_TEST 和 TESTING 补充当前快照，只有 TESTING 能写结果。

## V3 测试用例

- `GET /api/projects/{p}/cases` 返回任务下的有效用例及最近结果。支持 sprintId、requirementId 筛选。未获需求权限时不返回需求名，按需求筛选返回 403。
- `GET /api/projects/{p}/case-targets` 返回当前成员可新增用例的任务，含零用例任务，不含已归档、已取消或已有 100 条有效用例的任务。currentRound 表示由当前测试人补充并立即计入本轮。
- `POST /api/tasks/{id}/cases` 继续使用任务用例接口，写入前锁定任务并重新检查角色、阶段和条数。没有单独的项目级无归属用例。旧地址 `tasks?view=cases` 和 `test/...` 跳转到 `cases`。

## V3 增量 · GitHub 成员和提交采集

以下会话接口使用前缀 `/api/projects/{p}/github`，项目经理均指真实角色。

| 方法与相对路径 | 行为 |
|---|---|
| GET /identities | 项目经理、管理员读取已核验映射 |
| PUT /identities/{user} | 同上，按平台用户 ID 提交 login 和可选 previousId。换绑核对旧 GitHub 数字 ID。格式不合法、个人账号不存在、组织账号、账号重复或 GitHub 限流时返回 422 和具体原因 |
| DELETE /identities/{user}?previousId=… | 同上，解除绑定。已登记成果保留 |
| PUT /repositories/{id}/feed | 同上，提交 branch、polling。编辑带 revision，成功后仅此次返回 secret |
| DELETE /repositories/{id}/feed?revision=… | 同上，停止采集，作废原密钥 |
| POST /repositories/{id}/backfill | 同上，按已保存分支将最近 20 条去重入队 |
| GET /captures | 本人提交。unbound=true 同时返回有仓库读取权限的 UNKNOWN。requests 为本人申请，项目经理和管理员可查本项目全部申请。manage=true 仅项目经理、管理员及有小组范围的组长使用，仓库内容另行鉴权。项目经理和管理员在 unbound=true 或 manage=true 时可获取 projectUnlinkedCount（可读的 UNKNOWN 与 PENDING 提交总数），其他情况返回 0 |
| POST /captures/{id}/claim | 正式成员申请绑定该未认领提交的作者。服务端读取 GitHub 作者 ID。经理或管理员 PUT /identities/{user} 提交 login、requestId 后核验账号并重试匹配 |
| DELETE /requests/{id} | 本人撤回或管理者驳回 |
| POST /captures/{id} | 传 revision 和 action。LINK 需 taskId，更正需 reason。IGNORE、RESTORE 仅允许作者操作本人待处理记录 |

独立接收地址为 `POST /api/hooks/github/{仓库绑定ID}`，代理转发到 `/hooks/github/{id}`。仅接收 application/json、ping 和 push。以原始请求字节验证 X-Hub-Signature-256，核对仓库 ID、名称、分支和事件中携带的安装 ID。按 X-GitHub-Delivery 和 SHA 去重，未通过验签返回 403。仅保存队列所需标识，正文不入库。请求上限 5 MiB，每次最多 2048 条。参考 [GitHub 验签说明](https://docs.github.com/en/webhooks/using-webhooks/validating-webhook-deliveries) 和 [push 事件](https://docs.github.com/en/webhooks/webhook-events-and-payloads#push)。

## V3 增量 · GitHub 提交摘要

以下路径以 `/api/projects/{p}/github` 为前缀，沿用登录会话和 CSRF。所有平台 ID 按十进制字符串处理。

| 方法与路径 | 权限和行为 |
|---|---|
| GET /repositories | 真实项目经理或系统管理员查看本项目的绑定列表 |
| POST /repositories | 同上。请求体 `{"repository":"owner/repo"}`。仅允许 GitHub.com 仓库，服务端验证名称、仓库 ID 和可见性，失败返回 422 |
| DELETE /repositories/{id} | 同上。按绑定 ID 与项目 ID 同时匹配，级联清理缓存 |
| POST /repositories/{id}/retry | 同上。重置失败的查询，不绕过正在生效的限流 |
| GET /commits?task={id} | 项目可读成员。省略 task 时查询项目全部成果。按成果 ID 返回 state 和可选 commit。未绑定或撤回的链接不在响应中，私有仓库会复核成员权限 |

状态有 PENDING、READY、AUTH、DENIED、MISSING、LIMIT、UNAVAILABLE。只有 READY 且授权有效时才返回摘要。待处理或失败项返回 `retry` 和 `retryAfter`（建议下次查询的秒数）。任务首次补全由后台独立重试，打开的页面自动刷新。已缓存成果展示前仍核对权限，同一公开仓库的匿名并发复核合并处理。摘要包含 sha、message、author、authorId、login、committer、date 以及可选 additions、deletions、total。响应不含 diff、文件内容和邮箱字段。任务保存和原始成果读取均不依赖此接口。

## V3 增量 · 讨论和成果

以下路径省略网关 /api，ID 用十进制字符串传递。按现有会话及 CSRF 规则调用。令 D 为 `/projects/{p}/discussions`。

| 方法及路径 | 用途 |
|---|---|
| GET D | 按 keyword 查标题和有效回复，按 kind、target 组合反查引用。置顶和更新时间倒序 |
| GET D/references | 当前可选引用，kind 为 REQ、TASK、NODE、EVENT。逐次校验项目和需求阅读权限 |
| POST D | 创建实名话题，传 title、category、body，可选 refs（kind、id 数组）、mentions（用户 ID 数组）、fileIds |
| GET D/{id} | 话题、revision、posts、accepted_id。不可见引用只返回 restricted，已删除回复隐藏正文、引用和附件 |
| POST D/{id}/posts | 提交 body 和可选 parentId、refs、mentions、fileIds。父回复必须在同话题内且未被删除 |
| POST D/{id}/manage | 传 revision、action。accept、delete 还需 postId，删除必填 reason。其他动作有 unaccept、pin、unpin、close、reopen。内容变更时返回 409 |
| GET /projects/{p}/outputs | 正式成员或管理员读取项目有效成果，含任务、迭代、节点、完成人和最近测试轮次 |
| GET /projects/{p}/output-feed | 正式成员与管理员只读。outputs 为有效链接，reports 按已出结论轮次和实际执行人聚合，按报告 id 去重。过滤取消任务和需求 |
| GET /projects/{p}/output-feed/reports/{id} | 同权限，返回已出结论轮次的 case_snapshot 与逐条 results，不含附件与需求 |
| GET /projects/{p}/output-summary | 仅真实项目经理、组长和管理员。返回 sprints、currentSprintId、tasks（含零成果任务，排除需求和已取消任务）、outputs、rounds、executions。以字符串 ID 关联，无测试正文、附件和需求字段 |
| POST /tasks/{id}/progress | PROGRESS 支持 outputs 数组，每项含 url、可选 title 和 kind（OTHER、DEMO、DOC、DESIGN），GitHub 类型由服务端判定。COMMENT 不支持成果 |
| POST /tasks/{id}/complete | 在原参数上增加 outputIds 与 outputs，兼容原 links，合计最多 10 条。/tasks/{id} 及轮次数据均提供 outputs |

访客不可读取项目成果汇总、项目成果列表及项目级 GitHub 摘要。单任务访问继续沿用看板权限。已绑定私库未核验通过时，成果行返回 restricted=true，不下发链接、标题、仓库及提交标识，轮次 links 同步过滤。执行用例按轮次与实际执行人汇总。测试轮次的 output_ids 是逗号分隔的字符串 ID，选定版本以该轮记录为准。

讨论通知 N17、N18、N19 分别表示提及、回复和采纳，target_type 为 DISCUSSION。只有正式项目成员和管理员能发言。删除仅限管理员和真实项目经理，按项目校验后写入删除人、原因及操作记录。

## 第一期：分级权限（默认关闭）

以下接口 ID 使用十进制字符串。项目配置版本取 GET /projects/{p}/teams 返回的 actions.revision；该对象还包含 tiered、canConfigure、canCreate、canSuggest、canReview 和 managedTeams。原共享编辑规则适用于开关关闭时。

| 接口 | 请求与约束 |
| --- | --- |
| PUT /projects/{p}/tiered-permission | 项目负责人提交 enabled、revision |
| PUT /projects/{p}/members/{mid}/scope | 项目负责人提交 revision、teamIds、可选 role（MANAGER 或 DEVELOPER），mid 是成员关系 ID；降级时传空范围 |
| GET /issues/{id}/actions | 返回 canEdit、canAssign、canStart、canSubmit、canDelete、canReopen、canSuggest、canProgress、tiered |
| PUT /issues/{id} | 保留原修订号；开启后变更负责人须提供 reason（最多 500 字），无权改派返回 403，冲突 409 |
| POST /projects/{p}/suggestions | 正式成员提交 title、reason，可携带 issueId 及该卡 revision；返回建议 id |
| GET /projects/{p}/suggestions?state=PENDING | 按管辖范围列出建议；可选 ACCEPTED、REJECTED |
| POST /projects/{p}/suggestions/{id}/accept | 建议 revision、可选 ownerId；返回新 issueId，重复审核返回 409 |
| POST /projects/{p}/suggestions/{id}/reject | 建议 revision、必填 reason；无来源建议由项目负责人处理 |

完整控制器定义见 [OpenAPI JSON](openapi.json)。它由本机运行实例导出，服务器基址已改为同源 `/api`。Spring Security 处理的登录与退出、WebSocket 以及动态动作的细分值以下文为准。可运行的请求见 [client.mjs](../tests/integration/client.mjs) 和 [flow.mjs](../tests/integration/flow.mjs)。

## 1　会话

成员端或管理端使用同源 `/api`，直连本地 `http://127.0.0.1:18080` 时去掉该前缀。以下路径省略前缀。业务请求使用 JSON，ID 使用十进制字符串。用 Cookie 维护会话，不在 URL 传密码。

1. GET `/csrf`，保存 Cookie。POST `/login` 用表单编码传 username、password 和可选 rememberMe。写请求携带最新的 XSRF-TOKEN Cookie 对应的 X-XSRF-TOKEN 请求头。
2. 确认登录响应有 user，再次 GET `/csrf`。若 user.mustChangePassword 为真，调用 PUT `/users/my/pwd`，请求体传 oldPassword 和 newPassword。POST `/logout` 后用新密码登录。
3. 后续请求保留 Cookie 与防伪头。POST `/logout` 结束会话。403 检查项目身份、首登改密与 CSRF。401 重新登录。409 表示并发更新或唯一键冲突。412 表示注册等前置条件不满足。422 表示交付规则不满足，保留输入并按 message 修正。

## 2　成员与权限

启用的 OWNER 和 DEVELOPER 均可处理需求、任务、测试、发布、小组和项目基本信息。知识库修改范围以 V3 知识库权限为准，正式成员可创建资料。GUEST 可读。成员管理、归档、移交和删除项目保留负责人权限，平台账号由系统管理员管理。负责人、验收人和历史岗位均不限制其他正式成员处理业务。

| 方法与路径 | 用途及请求 |
|---|---|
| POST /users/create | 系统管理员单建用户，字段 username、nickname、password |
| POST /users/batch | 批量建立账号，1 至 200 行，返回含一次性密码的数组。不要记录响应体 |
| DELETE 或 POST /users/{id}/enabled | 分别停用或启用。PUT /users/{id}/pwd 用于管理员重置 |
| GET /projects/{p}/teams | 项目成员查询 teams、members、categories。members.id 是成员关系 ID，user_id 为用户 ID |
| POST /projects/{p}/teams，PUT 或 DELETE /projects/{p}/teams/{id} | 项目正式成员新建、改名、删除，名称字段 name |
| POST /teams/{id}/members，DELETE /teams/{id}/members/{u} | 加入或退出小组。加入传 userId 和 main |
| PUT /projects/{p}/members/{mid}/duties | 仅用于旧客户端兼容。写入的历史职责不参与授权 |

```json
{"projectId":"1001","rows":[{"username":"dev01","nickname":"开发示例","team":"研发一组","role":"DEVELOPER"}]}
```

## 3　需求、工作队列和知识库

需求创建调用 POST `/issues`，最少传 projectId、type=REQUIREMENT 和 name。任务和缺陷的 type 分别是 TASK 和 BUG，可用 requirementId 归属于同项目、已排期的需求。详情是驼峰字段，列表、队列和知识库汇总沿用下划线字段。所有长整型 ID 均按字符串传输。

| 请求 | 约束与返回 |
|---|---|
| GET /projects/{p}/requirements | 可选 status、source、priority、sprintId、keyword。返回 total、done、requirement_status、needs_cleanup 等 |
| POST /issues/{id}/plan | 首次传 revision、sprintId、acceptorId、criteria、tasks。已排期后传 revision、sprintId、tasks 即可。此时 sprintId 仅用于新增任务。每行含 name 和可选 ownerId，至少一行 |
| GET /issues/{id}/children | items 为归属工作，history 为历次验收，blocking 返回未关闭的阻断缺陷，versions 返回关联版本 |
| POST /issues/{id}/requirement-acceptance | 正式成员传 revision、passed、note。退回时 note 必填，returnedIds 至少一项 |
| GET /projects/{p}/work-queue?mode=mine | mine 本人未完成、test 测试队列、accept 本人待验收需求、bugs 缺陷、blocked 当前阻塞、all 全部执行工作 |
| GET /projects/{p}/knowledge | folderId 为空取根目录。传 keyword 则全项目按名称匹配，包含网盘链接。kind 过滤资源类型，LINK 表示网盘，sort 取 name 或 recent，page 从 1 开始，size 默认 30。返回 folders、items、total |
| PUT /projects/{p}/knowledge/{kind}/{id} | 传 name、folderId。移动至根目录传 null。DOC 需附 revision。不能移动至其他项目或目录自身的后代 |

### 网盘链接

GET /projects/{p}/knowledge/links 支持 keyword 和 page。按名称匹配，更新时间倒序，每页 30 条，返回 items 与 total。项目内访客也可查看分享地址和提取码。

| 操作 | 请求 |
|---|---|
| POST /projects/{p}/knowledge/links | name、url 必填，accessCode 可选。返回字符串 id |
| PUT /projects/{p}/knowledge/links/{id} | 同创建，另传当前 revision。保存后修订号加一 |
| DELETE /projects/{p}/knowledge/links/{id}?revision=当前值 | 删除项目内的链接记录，网盘文件和原分享设置不变 |

名称最多 128 字符，地址最多 2048 字符，只接受带主机名且不含登录信息的 HTTP 或 HTTPS 地址，提取码最多 64 字符。服务端不访问外部链接。修订冲突返回 409。

### 执行、测试及文件

| 方法与路径 | 说明 |
|---|---|
| GET /projects/{p}，GET /sprints/{sid} | 加载阶段 ID、迭代及卡片。blocked 按未解除的记录计算，releaseIds 为关联版本 ID 数组 |
| GET /projects/{p}/catalog | 工作项概览与可选测试报告，供快捷视图和版本范围选择 |
| POST /issues，GET 或 PUT /issues/{id} | 创建、取详情、完整更新。先读再写，保留 revision、sprint、issueGroup、owner 等现有字段 |
| POST /issues/{id}/move/{groupId}?revision=当前修订号 | 目标为该项目的列 ID，用于从待开始进入处理中。未分配时原子领取，已分配时保留负责人，主小组可为空。修订号过期或缺失会返回 409 |
| GET /projects/{p}/label-conflicts | 列出历史紧急标签与优先级不符、仅有阻塞标签却无对应记录的工作项 |
| GET /issues/{id}/test-options | 正式成员查询测试中卡片的 cases 与 plans，按已指定的计划和用例限制选项 |
| GET /issues/{id}/delivery | 查看当前提交、历史评审、验收、流转、阻塞、可选成功执行及关联版本 |
| POST /issues/{id}/delivery | 成员提交测试，传 revision、note、codeChange。代码变更还需 artifact 和 checksPassed=true，buildNo 可选 |
| POST /issues/{id}/reviews | 旧入口停止接受审批，返回 422。历史记录从 delivery 读取 |
| POST /issues/{id}/acceptances | kind 固定为 QA。传 revision、passed、note。代码变更或缺陷测试通过时传 runId |
| POST /issues/{id}/return | 传 revision、note。正式成员可重开已完成项，需填写原因 |
| POST /issues/{id}/blockers | 新增传 passed=false、note、helperId、untilAt、revision。解除传 passed=true、note、revision |
| POST /testing/cases、/testing/plans、/testing/plans/{testPlanId}/cases | 分别创建用例、计划及关联用例。coreCase 为核心标识。计划可传 sprintId 与 releaseId |
| POST /testing/runs/search | 传 projectId 与 planId 查询单个计划的执行历史。省略 planId 及 planIds 可查全部计划 |
| POST /testing/runs，GET /testing/reports/preview/{计划ID}，POST /testing/reports | 保存执行、生成预览、保存报告。用例、详情、版本和计划必须匹配 |
| POST /docs，GET 或 POST /docs/{id} | 创建、加载或保存文档。更新保留 revision，所在目录用 folderId |
| GET /files/token，POST /files/upload，POST /files | 取得上传参数、上传 multipart 文件、登记文件。获取文件走同源 /lfs/，该路径不加 /api |

```json
{"revision":2,"codeChange":true,"checksPassed":true,"artifact":"OMS 合并请求 #23","note":"核对权限、时区、退款及空结果"}
```

POST `/testing/runs` 从卡片执行时，同时传 issueId 和 issueRound。轮次取自 GET `/issues/{id}/delivery` 的 issue_delivery[0].round_no，身份、项目、阶段、用例版本及计划归属由服务端校验。绑定后不得覆盖或删除。普通计划执行允许两项都不传，保留报告功能。

GET `/issues/{id}/delivery` 的 runs 只返回当前卡片、本轮提测后的有效通过记录。latestExecution 展示最近一次执行，可能为失败。过期、其他卡片、其他轮次或无绑定的记录均不能用来确认代码任务和缺陷。新一轮请从卡片重新执行。

提交测试后自动移入 TEST。测试通过进入 DONE，失败回到 DEV 并开始新轮次。每次操作前重新取当前卡片 revision。测试确认成功的示例为 `{"revision":4,"kind":"QA","passed":true,"runId":"3201","note":"财务样本复测通过"}`。

## 4　版本发布

提交 issues 时，已验收需求会展开为需求本身和全部归属工作，自动去重。只传某个归属任务会被拒绝。无归属的执行工作须已完成。标记可发布和登记上线分别重新执行八项检查。GET `/releases/{id}` 返回未上线版本的 reruns，列出报告生成后重跑的用例及计划、时间。保存时比较实际展开的交付清单，顺序和重复项不影响确认。仅修改展示名称或说明保留原确认。报告、构建、风险或回退准备变更后回到计划中重新检查。

- GET 或 POST `/projects/{p}/releases` 列表或新建。GET 或 PUT `/releases/{id}` 获取或更新。读取的版本字段使用 version_no、owner_id 等下划线名称，写入时采用下方驼峰名称。更新需要当前 revision。
- POST `/releases/{id}/issues` 或 `/releases/{id}/reports` 用 `{"revision":2,"ids":["100","101"]}` 整组替换关联。传空数组清空。修改范围后需重新确认发布清单。
- GET `/releases/{id}/checks` 返回八项检查。POST `/releases/{id}/{action}` 传 revision 与 note。动作 approve、ready、plan、publish、verify、rollback 分别用于确认发布范围、可发布、撤回、登记上线、验证和回退。上线、验证与回退说明必填。
- `POST /releases/{id}/regression` 创建版本专属回归计划，按该版本交付范围收集已绑定核心用例；`GET /releases/{id}` 返回 `regressionTests`。关联报告必须由同项目、同版本的回归计划生成。
- 旧接口兼容，项目导航已移除统计页面。GET `/projects/{p}/metrics` 支持 teamId、sprintId、releaseId、from、to，日期为 YYYY-MM-DD。返回工作项、缺陷、测试、发布及平均时长统计。

```json
{
  "versionNo":"V1.1.0","name":"订单导出体验改进","ownerId":"2001",
  "plannedAt":"2026-12-24T17:00:00","buildNo":"OMS-20261224.1",
  "issues":["3001","3002"],"reports":["4001"],
  "notes":"导出进度与权限校验","risks":"大文件排队","rollbackPlan":"切回上一构建并核对订单总额"
}
```

示例 ID 均为占位值。开发端 WebSocket 路径为 `/ws/{项目ID}/{迭代ID}`，部署端为 `/api/websocket/{项目ID}/{迭代ID}`。连接使用登录 Cookie。收到事件后重新读取相关数据，重连后重新加载看板。

## 四期接口

- `GET/POST/DELETE /issues/{id}/collaborators`：读取、增加和移除协助成员。
- `GET/POST/PUT/DELETE /issues/{id}/milestones`：维护任务时间线节点；`POST .../{mid}/done` 完成节点。
- `GET/POST/PUT/DELETE /projects/{p}/milestone-templates`：管理节点模板。
- `POST /issues/{id}/delay-requests`、`GET /projects/{p}/delay-requests`、`POST /issues/{id}/delay-requests/{rid}/approve|reject`：延期申请和审批。
- `GET /projects/{p}/overview`：项目风险、迭代进度、到期任务、人员负载和需求进度。
- `GET/POST/DELETE /issues/{id}/test-cases`：任务测试用例多对多绑定。

所有写接口都要求当前 revision；跨项目关联返回 422，权限不足返回 403，版本过期返回 409。
