# 脚本入口

在仓库根目录运行脚本，先阅读其参数与目标环境。运行日志和临时产物放 `output/`；实际凭据只放本地环境配置。

| 用途 | 脚本 |
| --- | --- |
| 后端启动、隔离验收及镜像冒烟 | `start-backend.ps1`、`test-backend.ps1`（可加 `-DockerMaven`）、`smoke-backend-image.ps1` |
| 生产原子部署（CI/CD 调用） | `deploy-production.sh`（配合 `.github/workflows/deploy-production.yml`，自动备份与可选 OSS 备份归档、增量合并 Flyway 迁移、健康探活与失败自动回滚） |
| OSS 源素材同步、静态发布与迁移探针 | `prepare-oss-assets.ps1`（支持 `-SyncFromOss` 从 `workpanel/asset-sources/` 拉取源素材）、`oss-resources.ps1`；见 [存储与回滚](../docs/oss-storage.md) |
| Flutter 自动化验收与专项联调 | `test-flutter.ps1`、`test-calendar-live.ps1`、`test-home-todos-live.ps1` |
| 备份与异地 OSS 归档 | `backup-backend.ps1`（支持 `-UploadToOss` 将 PostgreSQL `.dump` 与 `ai-forget-journal-*.sql` 归档至私有 OSS `workpanel/backups/`） |
| 独立本地展示环境 | `start-stage-demo.ps1`（供 `verify-ai-work-corpus.py` 等专项环境使用） |
| 年度场景库准备 | `prepare-annual-database.py`；见 [年度数据说明](../docs/annual-scenario-rebuild.md) |
| Flutter 缓存与 SQLite 环境修复 | `repair-flutter-pub-cache.ps1`、`prepare-flutter-sqlite.ps1` |
| AI 语料与恢复专项 | `ai-work-acceptance-corpus.py`、`ai-work-deletion-markers.py`、`verify-ai-work-corpus.py`、`verify-ai-work-restarts.py`、`verify-ai-memory-restore.ps1`；语料依赖见 `requirements-ai-work-acceptance.txt` |

说明：
- 历史一次性升级脚本（`upgrade-legacy-lyb-clone.ps1`、`upgrade-ai-work-clone.py`、`repair-annual-customer-task-labels.sql`）、旧注册/场景脚本（`e2e-smoke.ps1`、`verify-scenario-runtime.py`、`test-member-b-live.ps1`）及一次性实验脚本（`evaluate-ai-development.ps1`、`verify-ai-ocr.py`、`verify-ai-work-provider.py`）已清理，需要时从 Git 历史查阅。
- 云资源维护请使用 [Terraform IaC](../infra/terraform/README.md)。
- 移动端素材工具位于 `mobile/tool/`；运行时媒体原件统一存放于 OSS `workpanel/asset-sources/`。
