# 页面与请求映射

本表用于查找移动端页面对应的现行接口，字段/错误/权限以 [后端契约](../../docs/backend-interface.md)、Controller 及 [OpenAPI](../../docs/openapi.json) 为准；路径简写以 `/api` 为前缀。

| 页面/能力 | 操作 | 请求或边界 | 接入注意 |
| --- | --- | --- | --- |
| 登录/改密/登出 | login/password/logout/me | `/auth/login`、`/auth/password`、`/auth/logout`、`/auth/me` | 已关闭公开注册；员工由指定管理员在 Web 端归档合同后开通 |
| 首页事件纪/公司重点 | list/detail | `/dashboard/company` | 只读展示，最多 10 条置顶 |
| 个人每日事项 | list/create/update/delete | `/personal-todos` | 绝对私有，详见 [个人事项接口](../../docs/personal-todos-interface.md) |
| 任务 | list/detail/create/events/revisions/pins | `/tasks`、`/tasks/received-card`、`/tasks/calendar-summary`、`/tasks/{id}`、`/tasks/{id}/events`、`/tasks/{id}/pin` | 多标签/参与人按现行 DTO 映射，派发表单无完成情况 |
| 任务转派/改期 | transfer/reschedule | `/tasks/{id}/reassignments`、`/tasks/{id}/reschedules` | 版本、理由、审核链、幂等 |
| 日志草稿/提交/24h 修改 | save-draft/submit/update | `PUT /logs/draft`、`POST /logs/{id}/submit`、`PUT /logs/{id}/content` | 业务日唯一、近三日提交、首次提交 24h 内直改 |
| 下属日志与评论 | list/detail/comment | `GET /logs/subordinates`、`GET /logs/subordinates/calendar`、`GET/POST /logs/{id}/comments`、`GET/POST /tasks/{id}/comments` | 仅返回已提交日志，绝不返回他人草稿 |
| 审批 | list/detail/approve/reject/reviewer | `/reviews`、`/reviews/{id}`、`/reviews/{id}/decision`、`/reviews/{id}/reviewer` | 禁止自审、驳回必填理由、版本乐观锁 |
| 客户目录、分享与跟进 | directory/detail/sharing/progress/transfer | `/customers`、`/customers/{id}`、`/customers/{id}/sharing`、`/customers/{id}/progress`、`/customers/imports/*`、`/customers/export` | 按创建创始人审核与授权条目隔离；导出文件接入私有 OSS 24h 临时存储 |
| 组织/成员/资料 | tree/list/profile/revisions | `/organization`、`/organization/people`、`/organization/departments`、`/organization/teams`、`/profiles/{id}`、`PUT /profiles/me` | 公司范围与实时权限校验 |
| 通知与移动推送 | list/read/stream/push | `/notifications`、`/notifications/{id}/read`、`/notifications/read-all`、`/notifications/stream`、`/push/*` | SSE `Last-Event-ID`、事务 outbox、去重 |
| 附件与生成文件 | upload/download | `POST /attachments`、`GET /attachments/{id}`、`GET /generated-files/{id}`、`GET /api/assets/manifest` | 1B–10MB 私有 OSS 存储，每次下载实时重验权限 |
| 统计/导出 | summary/details/export | `/analytics`、`/analytics/details`、`/analytics/export` | 统计与导出同权限范围，产物存私有 OSS 并返回 `X-Generated-File-Id` |
| AI 办事工作台 | capabilities/items/messages/confirm/stream | `/ai/work-*`、`/procedures*` | 详见 [AI 办事 API](../../docs/ai-work-assistant-api.md)，25 次/分钟限流 |
| AI 地图长期记忆与发展分析 | development/memories/preferences/forget | `/ai-maps/development*`、`/ai-memories*` | 权限范围与密钥由服务端控制；个人职业偏好绝对私有 |
| 标签字典 | list/create/revise/archive | `/task-labels` | 与同名客户自动关联 |
| 本地草稿/安全会话 | save/read/clear | 本机 Drift/安全存储 | 不上传密码/API Key |

旧版自助注册（`/auth/register`、`/auth/departments`）、线下活动/交付（`/offline-deliveries*`）、复核资格申请（`/organization/reviewer-application`）、旧 3-Tab AI 作业（`/ai/jobs*`、`/ai-maps/edges`）、意见反馈与日志阅读登记均已下线。
