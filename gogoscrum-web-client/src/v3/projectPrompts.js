// The deployment sequence is shared. Only service checks are project specific.
export function missgelProduction(projectId, repo = '') {
  return repo ? repo.toLowerCase() === 'cuhk-idm/missgel-workspace'
    : ['1586747835737526272', '1586746246100463616'].includes(String(projectId))
}

export const missgelDevelopment = `按照 README.md 和 deploy/README.md 完成开发，保留已有修改及环境配置。使用 Node.js 24，首次安装或依赖变化时运行 npm ci --no-audit --no-fund。执行 npm run check，在本地核对实际使用效果，说明改动和验证结果。`
export const missgelCommit = '按本次变更范围提交，保留工作区其他修改。有关联任务时在首行写真实任务编号，未关联时直接概括改动。'
export const missgelRelease = '通过 PR 合入 main，跟踪 GitHub Actions 自动构建和发布。在 https://dashboard.missgel.net/ 核对登录页及 X-MissGel-Revision。'


export function projectPrompts(repo, code, projectId, developer = false) {
  const url = repo ? 'https://github.com/' + repo + '.git' : '当前工作区的 origin'
  const automatic = code === 'MGL' && missgelProduction(projectId, repo)
  const mgmt = repo?.toLowerCase() === 'cuhk-idm/cuhk-idm-management'
  const project = 'https://management.cuhkidm.com/projects/' + projectId
  const source = `项目 ${code}，仓库 ${url}。先核对远端和工作区，保留已有修改，按 README 和仓库脚本操作。不要输出或提交凭据。`
  const credential = developer ? `也可用个人设置中 startup:read 权限的令牌，通过 node scripts/import-kb.mjs --token-file "<本机令牌路径>" 导入。仅访问 https://management.cuhkidm.com/api/developer/v1/projects/${projectId}/startup/bailian。` : ''
  const setup = code === 'MGL' ? `使用 Node.js 24 和 npm。保留 .env.local 和 dist/MissGEL.html，构建前备份单文件并在构建后恢复。运行 npm ci --no-audit --no-fund 和 npm run check。
先用 node scripts/import-kb.mjs --check 检查本机配置，已有配置禁止覆盖。缺少配置时从 ${project}/resources 的「提交与部署」下载百炼配置，或从知识库「05 部署运维」下载 MissGEL.env，执行 node scripts/import-kb.mjs --file "<下载路径>"。${credential}
执行 npm start，验证 http://127.0.0.1:4173/ 和 /api/knowledge/status。未配置百炼时先启动其余模块。`
    : mgmt ? '使用 develop、Node 24、JDK 21、MySQL 8.4、Redis、Maven 3.9。Windows 如有 .local/native.ps1，按本地手册构建并执行 .local/native.ps1 -Action start。否则使用 Bash，首次执行 bash scripts/setup-local.sh，之后执行 bash scripts/start-local.sh。验证 /login、/admin/、/api/health。'
    : '检查锁文件、运行时版本、依赖和示例配置。用隔离的本地数据库执行迁移，按依赖顺序启动各服务并验证首页和接口。'
  const checks = automatic
    ? '核对 https://dashboard.missgel.net/ 登录页、X-MissGel-Revision 及未登录访问 /api/knowledge/directory 返回 401。'
    : mgmt ? '核对 https://management.cuhkidm.com/login、/admin/、/api/health 及部署版本。'
    : '按仓库部署说明核对正式站、健康检查和线上版本。'
  const release = `推送当前功能分支或 develop，创建或复用指向 main 的 PR。核对全部变更和检查结果，确认分支未变化后合并。
跟踪本次 main 提交对应的 GitHub Actions 自动构建和自动发布。若未触发部署、执行失败或版本不符，明确报告当前阶段、运行链接和原因，不将构建成功当作已上线。部署成功后${checks}`
  return {
    local: `请在本地配置并启动项目。\n${source}\n缺少仓库则克隆，已有仓库仅在工作区干净时快进同步。\n${setup}\n返回访问地址、验证结果和启停命令。`,
    production: `请将本次改动提交、推送并部署到正式环境。\n${source}\n检查 git status、diff 和 git diff --check，执行本地验证。按文件暂存本次改动，有任务编号时提交首行写 [真实任务编号] 和改动摘要。\n${release}\n返回 SHA、PR 和发布记录链接及线上验证结果。遇到检查失败或权限不足时说明阻塞点，不得跳过。`
  }
}
