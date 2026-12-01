# Web 端运行、远程 API 配置与静态部署

> Web 端功能需求与权限规则统一见 [产品需求文档](../方案.md)；管理员后台验证记录见 [管理员后台验证](admin-console-validation.md)。

## 本地启动与代理配置

```powershell
Set-Location web
npm.cmd ci
npm.cmd run dev
```

默认访问地址为终端打印地址（`http://127.0.0.1:5173`）。2026-10-26 起本地 `web/vite.config.ts` 默认将 `/api` 代理至 `https://www.panduolawork.asia`（保留 `/api` 路径并设置 `changeOrigin: true`）；如需指向本地后端，在 `web/.env.local`（严禁提交仓库）设置 `VITE_API_TARGET=http://127.0.0.1:8080` 后重启 Vite，环境变量优先于默认目标。

## 静态构建与云端反代说明

```powershell
Set-Location web
npm.cmd run build
```

产物位于 `web/dist/`，前端请求相对路径 `/api`、不内嵌后端地址或密钥。生产部署时按 [云端 systemd 部署](cloud-systemd-deployment.md) 同步更新后端 JAR 与 `server` Flyway 迁移，将 `web/dist/` 上传至服务器新静态目录，参考 [Nginx 示例](../deploy/web/admin-console.nginx.conf) 配置同源 `/api/` 反代至后端 8080 端口，校验 `nginx -t` 后 reload（正式环境须启用 HTTPS）。回滚时切回旧静态目录与配套旧 JAR，保留数据库迁移与已产生审计数据。

## 自动化验证命令

```powershell
Set-Location web
npm.cmd run build
npm.cmd run test:e2e
# 旧 AI 入口回归：npm.cmd run test:e2e:legacy
```

## 历史远程连通性记录（2026-10-26）

- 本机 DNS 查询：`www.panduolawork.asia` 解析为 `39.96.84.51`。
- `curl.exe -I http://www.panduolawork.asia`：HTTP 403，Server 为 Beaver；GET 响应标题为 `Non-compliance ICP Filing`，内容指向阿里云备案拦截页面。
- `curl.exe https://www.panduolawork.asia/api/health`（连接超时 10 秒、总超时 15 秒）：退出码 35，连接被重置，HTTP 状态 000。
- `curl.exe http://www.panduolawork.asia/api/health`：HTTP 403。
- 远程后端连接需以当前生产/测试环境实测为准，不能将本地代理配置完成视为远程后端可用。
