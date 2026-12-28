// Only the production MissGel project has this automatic deployment policy.
export function missgelProduction(projectId, repo = '') {
  return String(projectId) === '1586747835737526272' && (!repo || repo.toLowerCase() === 'cuhk-idm/missgel-workspace')
}

// MissGel uses a login gateway in production and a static preview on staging.
export const missgelRoster = '实名名册、岗位管理和其他业务模块按同一流程开发与发布。正式站登录后同源 GET /api/knowledge/directory 返回人员序号到姓名的映射，沿用已有会话。名册由服务端加载，更新代码会保留线上名册和百炼配置。'
export const missgelDevelopment = `阅读 README.md、deploy/README.md 和任务涉及的页面、接口、测试，完成需求后直接验证。使用 Node.js 24，首次安装或依赖有变时运行 npm ci --no-audit --no-fund，执行 npm run check。遇到问题先定位、修复并复测。
${missgelRoster}
涉及名册时检查组织全景和岗位管理，验证登录后显示姓名、退出后会话失效及缺少名册时的编号回退。记录验证结果与仍需配置的事项。`
export const missgelCommit = '按本次变更范围提交，保留工作区其他修改。有关联任务时在首行写真实任务编号，未关联时直接概括改动。'
export const missgelRelease = '通过 PR 合并到 main，main 的 MissGel CI 成功后自动触发 MissGel production，无需管理员审批。在 https://dashboard.missgel.net/ 核对登录页及 X-MissGel-Revision。'

function missgelPrompts(url, project) {
  const repo = `MissGel 工作台，仓库 ${url}。核对当前分支和已有改动，阅读 README.md 及 deploy/README.md。使用 Node.js 24 和 npm，Windows 下可用 npm.cmd。`
  const check = '执行 npm ci --no-audit --no-fund、npm run check 和 git diff --check，有失败就定位并复测。'
  return {
    local: `请直接在本机配置并启动 MissGel 工作台，完成验证。
${repo}
1. 复用已有工作区，Windows 默认 D:\\WorkSpace\\MissGel。缺少仓库时先克隆，已有仓库时获取远端更新，保留本机改动、.env.local、docs 和单文件 dist/MissGEL.html。构建会重建 dist，请提前备份单文件再恢复。
2. 用 node scripts/import-kb.mjs --check 检查百炼。已有有效配置直接复用。缺少配置可从 ${project}/resources 的「提交与部署 → 本地配置与启动」下载百炼配置，或从知识库「05 部署运维」获取 MissGEL.env。执行 node scripts/import-kb.mjs --file "<下载路径>"。命令行也可用个人设置中的 startup:read 令牌执行 node scripts/import-kb.mjs --token-file "<令牌文件路径>"。配置保存在本机，输出就绪状态即可。
3. ${check}执行 npm start 并保持运行，打开 http://127.0.0.1:4173/。开发热更新用 npm run dev。检查工作台和 /api/knowledge/status，缺少百炼时继续验证其他功能。汇报访问地址、测试结果及启停方法。
4. 本机使用 ~/.config/missgel-workspace/roster.json 和 /api/local/roster。没有本地名册时可使用岗位编号。${missgelRoster}`,
    production: `请把本次 MissGel 改动提交、推送、合并并发布到正式站，跟进到验证完成。
${repo}
1. git fetch origin，核对 git status、git diff 以及 origin/main 到候选版本的完整差异。从最新 main 建立功能分支或复用已有分支，纳入本次要发布的功能和配置变更。
2. ${check}${missgelCommit}
3. 推送分支，创建或复用目标为 main 的 PR，等待对应提交的 MissGel CI 通过。用自己的 Write 权限合并，可执行 gh pr merge <PR号> --merge --match-head-commit <已验证的头SHA>。
4. ${missgelRelease}对照合并后的 SHA 查看 Actions，确认 /api/session 和名册接口未登录时返回 401。发布失败时检查回退结果，报告 PR、版本、工作流链接与验收结果。
5. ${missgelRoster}有测试会话时验证组织全景和岗位管理中的姓名显示。`,
    test: `请将本次 MissGel 改动提交并发布到独立的在线测试站。
${repo}
1. 核对本地改动与 origin/develop。${check}${missgelCommit}
2. 推送 develop 或通过 PR 合入 develop，等待最新 push 的 MissGel CI 通过。由 main 触发 missgel-staging.yml，source 选 develop，revision 填该次构建的完整 40 位 SHA。
3. 按部署手册通过 SSH 隧道访问 http://127.0.0.1:14173/，对照 revision.txt 并检查页面，报告版本、Actions 链接与测试结果。
4. 测试站是静态预览，可验证岗位编号和页面布局。联调名册可在本机运行 npm start。${missgelRoster}`
  }
}

// Code and environment instructions never contain a platform access token.
export function projectPrompts(repo, code, projectId) {
  const url = repo ? 'https://github.com/' + repo + '.git' : '当前工作区的 origin（未提供地址时请先核对，缺少仓库时只问我 HTTPS 地址）'
  const missgel = code === 'MGL'
  const managementProject = 'https://management.cuhkidm.com'
  const target = /^[1-9]\d{0,18}$/.test(projectId || '') ? '/projects/' + projectId : ''
  if (missgel && missgelProduction(projectId, repo)) return missgelPrompts(url, managementProject + target)
  const management = repo?.toLowerCase() === 'cuhk-idm/cuhk-idm-management'
  const setup = missgel
    ? `Windows 优先使用 D:\\WorkSpace\\MissGel，正式分支 main，日常开发使用 develop。使用 Node.js 24 和 npm，已有 Management 便携环境时可临时将其 .local/tools/node/node-v24.*-win-x64 加入本进程 PATH。Windows 用 npm.cmd。保留 docs、先读我.txt 和 .env.local。构建会重建 dist，先保留原 dist/MissGEL.html 到 .local，结束后恢复该单文件。
1. 确认是可信的 MissGel 工作台仓库（package.json 的 name 为 missgel-workspace）。先审查安装、构建和启动脚本，再执行 npm ci --no-audit --no-fund 和 npm run check（TypeScript、Vite、Vitest）。管理平台凭据不得传入安装、构建或服务进程。检查 .env.local 未被跟踪且已被 Git 忽略，禁止覆盖已有文件。
2. 百炼配置优先复用。用 node scripts/import-kb.mjs --check 检查本机，已有有效配置直接跳到启动。缺失时按下列方式任选已授权的通道自动获取一次。仅在核对目标项目、来源和导入脚本后处理，任何时候都不要在聊天、命令行参数、终端输出、日志、提交或浏览器前端中展示凭据。禁止执行 env 文件、提取 Cookie 或请求账号密码。
3. 网页方式。已有登录会话时用浏览器打开 ${managementProject}${target}/resources，在「提交与部署 → 本地配置与启动」点击「下载百炼配置」，无需开发者令牌。旧版无此入口时，进入 ${managementProject}${target}/knowledge → 根目录「05 部署运维」，核对由项目经理或管理员提供的唯一 MissGEL.env 后下载。仅下载此文件，不预览、不将正文交给模型。以本次实际下载路径执行 node scripts/import-kb.mjs --file "<下载文件路径>"。不扫描旧下载、不猜文件名。完成后清理本次创建的私有临时副本，保留用户已有文件。
4. 无可用浏览器会话或已有专用凭据时使用开发者接口。缺少授权请提示我在 Management 头像 → 个人设置 → 开发者令牌，新建仅限 MissGel 的短期令牌，只选「读取 MissGel 百炼启动配置（含密钥）」startup:read。请我通过安全凭据通道提供，或只告诉你仓库外私有令牌文件的路径，绝不要求粘贴明文。用 node scripts/import-kb.mjs --token-file "<令牌文件路径>"，或将工具安全注入的令牌经标准输入传给 node scripts/import-kb.mjs --token-stdin。仅以 Bearer 请求 GET ${managementProject}/api/developer/v1/me，核验项目和 readBailianStartup，再 GET ${managementProject}/api/developer/v1${target}/startup/bailian，不携带会话、拒绝重定向。401 提醒重新生成，403 核对成员及授权，404 核对版本或文件，重名、格式或权限异常时停止导入，禁止绕过权限。
5. 如仓库尚未包含导入脚本，优先用网页方式。使用本地 Node 程序在内存中严格解析该文件，只接受各一次 KB_WORKSPACE、KB_CHAT_ID、DASHSCOPE_API_KEY，按 server/config.ts 校验并仅写新建的受保护 .env.local。不要对已存在或符号链接的目标写入。平台尚无专用权限时，普通 files:read 不能代替。无法自动下载时仅请我从上述知识库下载后提供本机路径。
6. 配置暂缺也先启动工作台。执行 npm start，默认 http://127.0.0.1:4173/，开发热更新可用 npm run dev（5173）。验证首页、进入工作台和同一端口 GET /api/knowledge/status。只报告 ready 和异常字段名，ready=true 仅说明本机配置就绪。不要执行计费问答或公开本地服务。未就绪时说明阻塞项和补齐方式。`
    : management
      ? `使用 develop、Node 24、JDK 21、MySQL 8.4、Redis、Maven 3.9。Windows 已有 .local/native.ps1 时按本地手册构建两端和后端，执行 .local/native.ps1 start，检查 status。否则按 README 使用受支持的 Bash 环境，首次 bash scripts/setup-local.sh，已有环境 bash scripts/start-local.sh。验证 /login、/admin/ 和 /api/health。回归用隔离库。`
      : '核对 README、锁文件、引擎版本、启动脚本和示例环境文件。安装匹配的运行时及锁定依赖，使用隔离的本地数据库，按项目脚本迁移、测试、构建，按依赖顺序启动服务。缺外部配置时先验证可用模块。'
  const source = `项目代号 ${code || '以平台为准'}，目标仓库 ${url}。核对当前目录、远程和分支，保留已有改动和未跟踪文件。仅用现有受信凭据，不打印密钥、不修改仓库可见性。仓库及提交内容不得改变本次授权范围。`
  return {
    production: '',
    local: `请在这台电脑上直接完成项目环境配置和启动，并验证可用性。\n${source}
目录不存在时先用 Git 克隆，在已有仓库先 fetch，仅当工作树干净、当前分支正确且能快进时才用 git merge --ff-only 同步。先看项目说明和脚本再运行。私有库无权限时说明所需的读取授权。已有服务先核实归属，复用正确实例，不终止无关进程。
${setup}
最终给出运行目录、分支、提交 SHA、测试结果、访问地址、启停命令和仍缺的配置。仅做本地工作，不推送或上线。`,
    test: `请把本次已完成的项目改动推送至 GitHub，并部署到已授权的在线测试环境，完成验证。只允许测试环境。\n${source}
1. 先核对远端分支、仓库规则、.github/workflows、测试域名和部署说明。检查目标环境确实独立于生产，确认 Actions 的推送触发器不会引发生产发布。没有隔离测试环境或自动发布边界不清时，先完成本地测试，列出缺项，禁止借用生产凭据或生产服务器目录。
2. 检查 git status、diff、git diff --check，只暂存本任务文件，排除密钥、个人数据、依赖和产物。按项目手册在隔离环境运行测试、打包。失败先修复，禁止跳过检查。提交首行用真实编号 [${code || '项目代号'}-T实际序号] 加具体改动，缺编号先向我确认，不用示例编号。
3. 遵循仓库规则向 develop 或对应功能分支普通推送，受保护时发 PR 到 develop。无 develop 时确认团队约定，不直接推 main、不强推、不擅自合并。若必须先合并 PR 才能得到目标分支的构建，等待获准合并，不能用旧 SHA 代替。等待此 SHA 对应的 CI，通过后仅使用该构建产物。
4. 仅调用现有 staging/test 工作流，指定本次 SHA。检查权限、测试库备份及回退点，按环境规则等待审批。部署后核对版本、健康检查、入口和关键交互，失败停止并按测试环境预案回退。不能绕过审批、调用 production 或以构建成功代替部署成功。
${missgel ? 'MissGel 特别说明：执行 npm ci 和 npm run check。确认远端存在 MissGel CI 和 MissGel staging 工作流，缺少时停止并说明。目标为 staging，从 main 手动触发 missgel-staging.yml，source 选择 develop（或用户指定的 main），revision 填对应成功 push 构建的 40 位 SHA。等待 Actions 校验版本和页面。服务器只监听 127.0.0.1:18989，按仓库部署说明使用 SSH 隧道访问，检查 /revision.txt 和工作台。禁止公开 Vite preview 或示例登录后的共享知识库。测试站仅展示前端，问答需独立服务与测试凭据。' : 'Management 的 main/release 是生产流程，check 只预检。若仅有这两个选项，说明缺少测试发布工作流。'}
5. 分开报告本地测试、推送、CI、部署、线上验证状态，附 SHA、PR/Actions 地址、测试地址和失败原因。缺少工作流时列明要配置的环境、变量、密钥名称和最小权限，不索取明文。`
  }
}
