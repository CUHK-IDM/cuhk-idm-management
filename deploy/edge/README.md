# 共用 OpenResty 的独立部署

### 同机部署的 MissGel 百炼配置

仅生产环境将 MISSGEL_BAILIAN_PROJECT 设为 MissGel 的数字项目 ID。默认值 0 关闭同步。先创建 private/missgel-bailian，属主为 API 容器 UID 10001，属组为宿主机 missgel-workspace 的 GID，目录权限 2750。Compose 两个实例都挂载这个专用目录，只有当前活动版本执行同步。挂载配置更新后随正常发布切换，不需要重建数据库。

同步复用启动配置的项目、根目录、文件唯一性、上传人权限和字段校验。输出文件 bailian.env 通过同目录原子替换，权限 0640，MissGel 网关通过 systemd 只读绑定目录。不要挂载整个知识库、单个文件或 Docker 套接字。首次切换前确认文件可读，后续不需要人工写入。目录不存在、文件重名或配置异常时保留旧文件，检查 API 的 MissGel Bailian 日志和知识库同步状态。恢复备份后复核源文件和正式站的配置状态。


本目录供已有 HTTPS 入口的 Linux 服务器使用。站点为 [management.cuhkidm.com](https://management.cuhkidm.com/)。公开仓库只存代码、示例与配置模板。服务器运行所需的环境变量、数据库、用户上传和证书由部署方单独保存。

[GitHub Actions 构建、发布和回退手册](ACTIONS.md) · 推送到 develop 或 main 自动验证和打包，生产切换需单独启用、批准并手动触发。

## 构建产物

使用 Java 21、Maven 3.9、Node 24，在干净的检出目录执行。先按[项目手册](../../docs/V2修改执行手册.md)完成隔离回归，再用 docker 配置重新打包。前端依赖由各自的锁文件固定。

```bash
npm ci
npm test
mvn -B -ntp -f gsf-core-service/pom.xml clean install -Dmaven.test.skip=false
mvn -B -ntp -f gogoscrum-rest-service/pom.xml clean verify -Pdocker -Dmaven.test.skip=false
for app in gogoscrum-web-client gogoscrum-web-admin; do
  npm ci --prefix "$app" --no-audit --no-fund
  npm run build --prefix "$app" -- --mode docker
done
bash deploy/edge/package.sh
```

发布目录为 `.local/edge/<提交号>/`。只传输压缩包及校验文件到受控目录，在服务器验证 `sha256sum -c artifacts.sha256`。将包解到新版本目录，记录 REVISION，确保 app.jar 对容器用户可读。只有 web 目录中的静态资源可以放进站点根目录。

## 首次安装

1. 为子域名添加 A 记录。在原有 OpenResty 内新增该域名专属的虚拟主机。先仅启用 HTTP 的 ACME 验证路径。用 Certbot 的 webroot 模式签发该子域名证书。模板中的目录以 1Panel 默认挂载为例。
2. 将 compose.yml 放在专用运行目录，建立 `releases/<提交号>/app.jar`、`private/files`、`private/logs`。后两个目录授权给容器用户 10001。为服务单独生成随机 MYSQL_ROOT_PASSWORD、MYSQL_PASSWORD、REMEMBER_KEY，连同 RELEASE 和 COMPOSE_PROFILES=blue 写入仅管理员可读的 .env。RELEASE 填目录名。将同一提交号写入只读挂载的 private/schedule/active，容器用户应可读。初始站点不放 .green 标记。
3. 仅在首次空库启动时通过进程环境提供随机 BOOTSTRAP_PASSWORD。执行 `docker compose config --quiet` 和 `docker compose up -d`。核对健康接口及管理员创建后，清除该变量并执行 `docker compose up -d --no-deps --force-recreate api`。首次登录须改密。
4. 将 web 目录作为独立静态版本，站点的 current 软链接指向该版本。部署证书更新钩子 cert-renew.sh，安装完整虚拟主机配置，先做 nginx -t 检查，再平滑重载。仅应用反向代理监听主机回环，数据库和缓存无主机端口。
5. 验证 HTTPS、成员登录、管理登录、未经认证的项目读取返回 401、自助注册关闭。已有团队还应在授权测试项目核对 WebSocket 同步、文件访问和移动端。真实站点的业务数据不用于回归测试。

## 更新和恢复

### 开机检查 Management 网桥

云主机初始化曾清空 Docker 网桥的 IPv4 地址，使反向代理无法访问 API。首次在宿主机以 root 从仓库根目录安装以下文件，应用发布不需要重复安装。

```bash
install -m 0755 deploy/edge/restore_network.py /usr/local/sbin/management-network-restore
install -m 0644 deploy/edge/management-network-restore.{service,timer} /etc/systemd/system/
systemctl daemon-reload
systemctl enable --now management-network-restore.timer
```

计时器每次开机触发一次，在开机约 90 秒且 cloud-final、Docker 等启动任务结束后检查。失败后每 20 秒重试，5 分钟内最多启动 4 次。只从 `cuhkidm-management` 的 `edge` 和 `private` 网络读取网关，补齐缺失的地址。遇到网络标识或路由冲突会停止，不清空网卡、不重启容器。

```bash
systemctl is-enabled management-network-restore.timer
journalctl -u management-network-restore.service -b --no-pager
management-network-restore                  # 只检查。0 正常，2 缺地址，1 检查失败
systemctl start management-network-restore.service   # 需要补地址时手动执行
curl -fsS --max-time 8 https://management.cuhkidm.com/api/health
```

可用 `systemctl disable --now management-network-restore.timer` 取消后续开机检查，保留现有网络配置。

### 应用版本恢复

推送 GitHub 不会自动发布。切换前备份数据库、附件、配置和当前版本号，确保私密备份可恢复。升级与回退按 [Actions 手册](ACTIONS.md) 的双实例切换流程执行。若涉及不兼容的迁移，暂停写入，配套恢复原数据库与附件。不要对生产项目执行带删除卷参数的 Compose 命令。
