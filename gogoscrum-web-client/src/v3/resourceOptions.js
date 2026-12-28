import { images, regions, kinds, serviceNames } from './resources'
const cores = [1, 2, 4, 8, 16, 32, 64, 128]
const sizes = [20, 40, 50, 80, 100, 128, 200, 256, 500, 512, 1024, 2048]
const proxies = ['OpenResty', 'Nginx', 'Caddy', 'Traefik', 'ALB']
const paths = ['/', '/login', '/admin/', '/api/', '/lfs/', '/assets/', '/admin/assets/']
const providers = ['阿里云', '轻极云', '腾讯云', '华为云', 'AWS', '自建']
const storage = ['系统盘', '数据盘', '数据库', '上传文件', '日志', '对象存储']
const domains = ['app.example.com', 'admin.example.com', 'api.example.com']
const preset = {
  '服务器公网 IP': [],
  项目访问地址: [],
  管理后台地址: [],
  访问方式: ['直接访问', '内网访问', 'VPN', 'SSH 隧道'],
  账号获取方式: ['使用本人账号', '统一身份认证', '向项目经理申请', '无需登录'],
  云厂商: providers,
  服务商: [...providers, '百炼', 'Dify', '自建知识库'],
  地域与可用区: regions.flatMap(([r, , zs]) => [r, ...[...zs].map((z) => r + ' · ' + z)]),
  实例规格: [
    '共享虚拟机',
    '独享虚拟机',
    ...['g8i', 'r8i', 'c8i'].flatMap((t) => ['large', 'xlarge', '2xlarge'].map((n) => 'ecs.' + t + '.' + n))
  ],
  数量: cores,
  vCPU: cores,
  操作系统: images('x86'),
  架构: ['x86_64', 'x86', 'ARM', 'aarch64'],
  独享或共享: ['独享', '共享'],
  项目配额: ['独享', '按容器限额', '按实例分配'],
  磁盘类型: ['ESSD', 'SSD', '高效云盘', '本地盘'],
  挂载用途: storage,
  IOPS: [500, 1000, 3000, 6000, 10000, 20000],
  吞吐量: ['100 MB/s', '200 MB/s', '500 MB/s'],
  计费方式: ['按带宽', '按流量', '包年包月', '按量付费'],
  流量包: ['100 GB', '500 GB', '1 TB', '2 TB'],
  入口与代理: proxies,
  负载均衡: ['ALB', 'NLB', 'CLB', '不使用'],
  域名: domains,
  访问域名: domains,
  加速域名: domains,
  源站: ['应用主机', 'OSS', ...domains],
  DNS: ['阿里云 DNS', 'Cloudflare', 'DNSPod', '云解析'],
  HTTPS: ['已启用', '需配置证书', '自动续签', '待配置'],
  协议: ['HTTPS', 'HTTP/2', 'TLS 1.2 / 1.3', 'HTTP → HTTPS'],
  成员端: paths,
  管理端: paths,
  访问路径: paths,
  读写方式: ['私有读写', '公共读'],
  生命周期: ['30 天', '90 天', '180 天', '长期保留'],
  防护范围: ['主机', '域名', '应用', '数据库'],
  服务: [...serviceNames, 'WAF', '安全中心', '日志审计', 'DDoS 防护'],
  告警接收人: ['项目经理', '运维负责人', '值班组'],
  保留天数: [1, 3, 7, 14, 30, 60, 90],
  恢复目标: ['1 小时', '4 小时', '12 小时', '24 小时'],
  备份位置: storage,
  文档地址: ['项目知识库', '仓库 README', '服务商文档'],
  调用限额: ['1000/日', '5000/日', '10000/日'],
  反向代理: proxies,
  服务路由: paths,
  文件路由: paths,
  代理目标: ['应用 API', '文件服务', '静态站点', '上游服务'],
  转发方式: ['移除路径前缀', '保留路径前缀', '静态文件直出'],
  请求体上限: ['10 MiB', '20 MiB', '50 MiB', '100 MiB'],
  成员端页面: ['/index.html', '/login'],
  管理端页面: ['/admin/index.html', '/admin/'],
  静态目录: paths,
  管理端资源: paths,
  发布方式: ['版本目录切换', '静态站点', '对象存储', 'CDN'],
  缓存策略: ['private, no-cache', 'no-store', '按文件指纹缓存'],
  运行时: ['Java 21', 'Java 17', 'Node.js 24', 'Python 3'],
  容器编排: ['Docker Compose', 'Kubernetes', 'Docker'],
  数据库: ['MySQL', 'PostgreSQL', 'ClickHouse'],
  缓存: ['Redis', '本地缓存'],
  文件: ['本地上传目录', '对象存储'],
  配置: ['已启用', '待配置', '复用已有资源']
}
export const labels = [...new Set([...Object.keys(preset), ...Object.values(kinds).flatMap((v) => v.split(','))])]
export function values(label, cards = []) {
  const saved = cards.flatMap((c) => c.fields.filter((f) => f.label === label).map((f) => f.actual || f.goal))
  const choices =
    preset[label] ||
    (/内存/.test(label)
      ? cores
      : /GiB/.test(label)
        ? sizes
        : /Mbps/.test(label)
          ? [1, 2, 5, 10, 20, 50, 100, 200, 500, 1000]
          : /%/.test(label)
            ? [50, 70, 80, 90, 95, 99]
            : ['已有', '已配置', '待确认', '按需开通'])
  return [...saved, ...choices]
}
export const names = {
  '服务器公网 IP': ['应用服务器公网 IP','网关公网 IP'],
  项目访问地址: ['项目访问地址','测试站点','应用入口'],
  主机: ['应用服务器', '数据库服务器', '构建服务器', '云服务器'],
  域名: ['访问域名', '公开访问入口', '管理端域名'],
  反向代理: ['服务与反向代理', '网关与代理'],
  静态资源: ['静态站点', '双端静态资源'],
  运维: ['应用与数据', '反向代理', '容器服务', '备份策略']
}
export const versions = {
  MySQL: ['8.4', '8.0', '5.7'],
  PostgreSQL: ['17', '16', '15'],
  Redis: ['8', '7', '6'],
  JDK: ['21', '17', '11', '8'],
  Python: ['3.13', '3.12', '3.11'],
  'Node.js': ['24', '22', '20'],
  Docker: ['29', '28', '27'],
  OpenResty: ['1.31', '1.27', '1.25'],
  Vue: ['3', '2'],
  Vite: ['7', '6', '5'],
  'Spring Boot': ['3.5', '3.4', '3.3'],
  'Element Plus': ['2.11', '2.10'],
  'Docker Compose': ['5', '2'],
  React: ['19', '18'],
  Go: ['1.25', '1.24']
}
export const installOptions = {
  setup: ['MySQL → Redis → API → 成员端与管理端', 'Docker Compose 启动依赖后启动应用', '按仓库 README 搭建开发环境'],
  verify: ['npm test', 'bash scripts/verify.sh', 'mvn verify', 'npm run build'],
  guide: ['README.md', 'docs/本地运行手册.md', 'deploy/edge/ACTIONS.md', '项目知识库']
}
export function numbers(k, init) {
  const list = {
    yearly: [1000, 2000, 3000, 5000, 10000, 20000, 50000],
    rate: [0.1, 0.2, 0.5, 1, 2, 5, 10],
    months: [1, 3, 6, 12, 24, 36],
    system: sizes,
    hit: [50, 80, 90, 95, 99, 100],
    bit: [1, 2, 4, 6, 8, 12, 16, 25],
    mem: cores,
    bg: [0, 0.1, 0.25, 0.5, 1, 2, 4],
    freq: [0.1, 0.5, 1, 5, 10],
    iops: preset.IOPS,
    days: preset.保留天数
  }
  return [init, ...(list[k] || [1, 2, 5, 10, 20, 30, 50, 100, 200, 500, 1000, 2000, 5000, 10000, 50000])]
    .filter((x) => x != null)
    .sort((a, b) => a - b)
}
export function branchTree(paths) {
  const roots = []
  for (const path of paths) {
    let level = roots
    for (const key of path) {
      let node = level.find((v) => v.key === key)
      if (!node) {
        const [name, ...notes] = key.split('｜')
        node = { key, name, note: notes.join(' · '), children: [] }
        level.push(node)
      }
      level = node.children
    }
  }
  function weigh(items) {
    return items.reduce((total, node) => {
      node.leaves = weigh(node.children) || 1
      return total + node.leaves
    }, 0)
  }
  weigh(roots)
  return roots
}
