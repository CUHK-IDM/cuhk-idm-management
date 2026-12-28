# Management 的构建与发布

[查看运行记录](https://github.com/CUHK-IDM/cuhk-idm-management/actions) · [服务器布局](README.md) · [构建配置](../../.github/workflows/management-ci.yml) · [发布配置](../../.github/workflows/management-release.yml)

## 生产预检

在 [Management production](https://github.com/CUHK-IDM/cuhk-idm-management/actions/workflows/management-release.yml) 中选择 main，保留默认的 `check`，不填提交号，不勾选发布确认。批准 production 作业后，受限账号会核对运行中的 JAR、静态链接、Compose 配置、两个 HTTPS 页面和 API，输出当前提交号。预检不上传文件、不切换版本、不重启服务。关闭生产发布时也可预检。

执行 `release` 时还会核实，目标提交必须包含并领先于当前线上提交。如果 main 比生产旧，先在 Git 中合入并验证线上代码。不要用重写历史或强制推送的方式覆盖线上版本。

## 日常操作

1. 本地开发、验证，推送到 `develop`。打开 GitHub 的 Actions → Management CI，点击对应提交。进入任一步可查看日志。失败时先看第一处报错，修复后再推送。
2. CI 在临时 Ubuntu 中配置 Java 21、Node 24、独立 MySQL 8.4 和 Redis 8。运行单元测试、Maven 构建、空库初始化、流程、团队、权限和发布回归，构建两套前端。还用实际压缩包模拟切换和失败回退。未接入浏览器回归，发版前仍需在测试环境验收。
3. 成功的分支推送会生成名为 `management-完整提交号` 的 Artifact，保留 14 天。下载并解开外层 ZIP 可看到 `artifacts.tgz` 和 `artifacts.sha256`。压缩包内含 `app.jar`、`web/`、`web/admin/` 和提交号 `REVISION`。拉取请求只验证，不上传。仓库公开，发布包中不得加入生产配置、数据、证书或密钥。
4. 验收后通过 PR 将 `develop` 合并到 `main`。确认合并后的 main 推送构建通过。不要把 develop 包当作 main 包上线。若产物过期，重新运行该 main 提交原有的 push 构建，或以经过复核的新 main 提交构建。手动运行 CI 只验证。
5. 完成下方首次接入后，在维护窗口备份数据库、上传文件、配置和旧版本，并验证可恢复。审查从当前生产版本到目标版本之间的所有迁移。存在不兼容迁移时走专项维护流程，停写并验证恢复方案，不勾选兼容确认。
6. 在 Actions → Management production → Run workflow 中选择 main，操作选 `release`，填入 main 最新完整 40 位提交号，确认备份与兼容性，提交并由指定人员批准。GitHub 要求手动工作流先存在于默认分支。发布前会复查 main 版本，再下载该提交成功的 push 构建，不在发布机二次编译。
7. 查看发布日志，核验[成员端](https://management.cuhkidm.com/login)、[管理端](https://management.cuhkidm.com/admin/)和[健康检查](https://management.cuhkidm.com/api/health)。在授权测试项目检查登录、看板同步、附件和角色权限。记录版本、CI 与发布运行链接、备份位置和验收结果。切换单个 API 容器期间可能短暂不可用。

## 首次接入生产

生产工作流默认关闭。先由主机维护人核实线上配置，以下内容仅适用于与本仓库 edge 模板一致的主机。禁止直接覆盖共享 OpenResty 或现有 Compose 配置。

- 核对 SSH 入口和主机公钥指纹，检查生效的 server_name、证书、静态根与挂载、/api/ 和 /lfs/ 的反代、API 容器挂载、数据库版本与现有发布记录。公网访问成功只能证明入口可用。
- 接收端要求 Linux、Python 3.10+、Docker Compose v2、curl，主机回环地址的 443 能按正式域名访问本站。运行目录内有 `compose.yml`、普通文件 `.env`（单行未加引号的 `RELEASE=版本名`，由 root 管理）、`releases/旧版本/app.jar`。需有且只有一个正在运行的 api，JAR 只读挂载到 `/srv/app.jar`。站点目录独立，内有 `current` 软链接和 `releases/`，网关容器能访问这两者。发布目录仅允许受信任管理员写入。
- 在隔离测试主机演练后，由管理员把核准版本的 [receive.py](receive.py) 安装为 `/usr/local/sbin/management-release`，root 所有、权限 0755，使用 LF 换行。可以在主机上运行 `printf 'CHECK\n' | /usr/local/sbin/management-release` 做只读核验。将实际绝对路径写入仅 root 可改的 `/etc/management-release.json`，格式为 `{"runtime":"/实际运行目录","site":"/实际站点目录"}`。禁止使用示例路径猜测生产布局。服务器脚本独立维护，推送代码不会自动替换它。
- 建立专用 SSH 账号 `management-deploy` 和独立密钥，禁用密码认证，不加入 docker 组。为此账号设置服务端 ForceCommand 或仅授权一条受限制公钥，禁止转发、终端及普通命令。受限公钥行前缀为 `restrict,command="/usr/bin/sudo -n /usr/local/sbin/management-release"`。用 visudo 校验最小授权 `management-deploy ALL=(root) NOPASSWD: /usr/local/sbin/management-release ""`。密钥和授权文件须由管理员控制。该账号能发布新代码，应视作生产敏感权限。
- 仓库管理员保护 main 和工作流变更，要求 PR 审查与 build 检查。Settings → Environments 创建 `production`，仅允许 main 分支，设置指定审批人并禁止管理员绕过。单人维护时允许发起人审批自己的运行，有第二位维护人后可禁止自审。仅在该环境保存 `MANAGEMENT_DEPLOY_KEY`（专用无交互私钥）与 `MANAGEMENT_KNOWN_HOSTS`（用可信渠道核实过的 management.cuhkidm.com 主机公钥记录）。不使用 root 密码，不把密钥放进普通仓库 Secrets。发布通过域名的 SSH 22 端口连接，若入口改变需先调整工作流和主机公钥记录。
- 完成测试主机真实发布、失败回退演练与生产备份检查后，最后在 Settings → Secrets and variables → Actions → Variables 设置仓库变量 `MANAGEMENT_PRODUCTION_ENABLED=true`。删除此变量可阻止后续新发布通过初检，进行中的发布需另行核实。

## 仓库迁移

当前仓库为 [CUHK-IDM/cuhk-idm-management](https://github.com/CUHK-IDM/cuhk-idm-management)。历史绑定需先核对 GitHub 数字仓库 ID 是否一致。核对通过后，在备份和授权范围内原地更新绑定名称与成果链接，保留绑定 ID、已采集的提交、分支位置和用户映射。不要先解除绑定，避免丢失历史关联。

## 切换和异常恢复

接收端锁定本站，检查运行中的 JAR、包摘要、提交号、路径、可用内存和目录冲突。当前服务继续处理请求，候选服务使用另一个本机端口启动。确认候选健康后，原子切换 current，同时选定静态站点与 API。核对两个 HTML、健康接口和实际转发端口，通过后交接定时任务并停止旧进程。previous 仅用于旧页面引用的静态资源。数据库、Redis 和 OpenResty 在日常发布中保持运行。

切换验证失败会恢复旧链接、.env 和定时任务归属，停止候选进程。旧进程清理失败会报告失败并保留已验证的新版本。数据库、附件不会自动回退。断电或异常中断时核对 RELEASE、COMPOSE_PROFILES、运行中容器挂载、current、private/schedule/active、健康接口与迁移记录。保留旧版和失败目录供排查，同一提交号已有目录时拒绝覆盖，需先由维护人核查并移走未使用目录。

## 性能与发布检查

- 蓝色实例 api 监听回环端口 18988，绿色实例 api_green 监听 18987。current 目录中存在 .green 时选择绿色。服务器上的接收器、Compose 模板与本站 OpenResty 配置配套更新。首次从单实例升级时设置 COMPOSE_PROFILES=blue，保留原 api 和站点。首次部署及手动恢复时，把当前提交号写入 private/schedule/active，使目录和文件分别为 755 和 644。旧版应用若没有调度开关，请避开每日任务执行窗口升级。
- 生产切换需预留至少 900 MiB 可用内存，变更期间两个 JVM 共享数据库与 Redis。不兼容的迁移须另开维护窗口。WebSocket 客户端可能重新连接。通过本机 curl --resolve management.cuhkidm.com:443:127.0.0.1 -i https://management.cuhkidm.com/api/health 核对 X-Management-Slot 与返回值 true。
- 本站与其他域名共用已有的 QUIC 监听和 SSL 入口。按主机情况检查 UDP 443、HTTP/3 与 HTTP/2 回退，禁止重复设置 reuseport。站点配置不改主机默认拥塞控制。首次加载核对登录页及表单，刷新时确认带哈希的 JS 和 CSS 命中浏览器缓存，HTML、API、附件和错误响应不能长期缓存。
- management.timing.log 仅记录请求分类、状态、协议、时延和传输量。total 是入口处理总时间，upstream 是上游响应时间，单位为秒，rtt_us 是可用时的 TCP 往返时间。安装 management-timing.logrotate 到 /etc/logrotate.d/management-timing，按实际日志卷确认路径。运行 nginx -t 后平滑重载，监测 5xx 和耗时变化。此日志无法统计请求到达服务器以前的连接超时。

## 与平台 GitHub 采集的关系

平台的仓库绑定用于把代码提交归属到成员和任务。Actions 由仓库工作流触发，两套配置相互独立。仓库推送、采集成功、构建成功、生产发布成功是四个不同的结果。

参考 [GitHub Actions 概念](https://docs.github.com/en/actions/get-started/understand-github-actions)、[产物](https://docs.github.com/en/actions/concepts/workflows-and-actions/workflow-artifacts)、[手动触发](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/manually-run-a-workflow)和[部署环境](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments)。
