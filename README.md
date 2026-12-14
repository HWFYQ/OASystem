# OA 办公自动化系统（OASystem）

**一套基于 Spring Cloud 微服务 + Vue 3 的企业办公自动化平台，把流程、任务、沟通、考勤与研发管理收进同一个工作台。**

![Java](https://img.shields.io/badge/Java-17-ed8b00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.2.0-6db33f?logo=springboot&logoColor=white)
![Spring Cloud](https://img.shields.io/badge/Spring_Cloud-2023.0.0-green)
![Vue](https://img.shields.io/badge/Vue-3.4-42b883?logo=vuedotjs&logoColor=white)
![Vite](https://img.shields.io/badge/Vite-5.2-646cff?logo=vite&logoColor=white)
![Element Plus](https://img.shields.io/badge/Element_Plus-2.6-409eff)
![MySQL](https://img.shields.io/badge/MySQL-8.0-4479a1?logo=mysql&logoColor=white)
![License](https://img.shields.io/badge/演示项目-学习交流-blue)

## 项目简介

> OASystem 是一个覆盖 **普通员工、部门经理、公司领导、系统管理员** 多角色的办公自动化平台，采用前后端分离 + 微服务架构，基于 Spring Cloud + Vue 3 构建，打通通知、邮件、审批、任务、考勤、文件、通讯录、即时通讯等日常办公场景。

平台在基础 OA 能力之上，内置 **研发管理（RDM）** 与 **智能表格（Sheet）** 两大业务板块：前者按 SDLC 七阶段组织研发全过程，后者提供表格视图、字段公式、自动化与计划体检；同时接入大模型能力（智谱 GLM / OpenAI 兼容协议），提供 AI 对话、智能填单、审批助手、知识库问答与发票识别等辅助能力。

## 功能

**日常办公**

- 首页工作台：待办、公告、考勤、任务等数据一屏概览
- 通知公告：发布、已读标记、未读数
- 邮件中心：站内信 + 真实 SMTP 外发双轨，支持多邮箱账号与批量发送
- 流程审批：可配置审批链，支持会签 / 或签 / 依次审批、转办、加签、催办、驳回与审批链可视化
- 任务管理：我发布的 / 我收到的、状态流转、进度评论
- 考勤日程：打卡、记录、统计导出、日程与工作计划
- 文件与笔记：上传、下载、预览、回收站、分类笔记与分享
- 讨论区：发帖、回复、评论、点赞、投票
- 通讯录：外部联系人管理与内部分享
- 即时通讯：会话、联系人、文件传输
- 工资条与薪酬：薪酬档案、Excel 导入、批量发送与自动结算

**研发管理与智能表格**

- 项目台账：需求、缺陷、迭代、版本、设计文档、合并请求、部署运维与结项归档
- 测试管理与任务看板：代码仓库、我的待办、任务进度加权评估
- 项目经营：提成结算、成本中心、合同履约、应收开票回款与经营驾驶舱
- 智能表格：多视图（表格 / 看板 / 甘特）、字段与公式、自动化 DAG、AI 字段与计划体检

**AI 能力**

- AI 助手对话、会话管理与敏感信息脱敏
- 智能填单、合规预审、审批摘要与风险预警
- 制度知识库问答（RAG）、发票识别自动填报销单、语音转写

**数据大屏**

- 运营总览（组织版 / 个人版）、审批专项、考勤专项、AI 使用监控、系统治理多屏切换

## 主要页面展示

### 1. AI 智能助手 · 工具调用（预约线上会议）

![AI 智能助手-工具调用](screenshots/ai-assistant-meeting.png)

### 2. AI 智能助手 · 查待审批与制度问答

![AI 智能助手-查待审批与制度问答](screenshots/ai-assistant-todo.png)

### 3. AI 定时任务

![AI 定时任务](screenshots/ai-scheduled-task.png)

### 4. 流程中心

![流程中心](screenshots/process-list.png)

### 5. 发起流程

![发起流程](screenshots/process-create.png)

### 6. 考勤打卡

![考勤打卡](screenshots/attendance.png)

### 7. 邮件中心

![邮件中心](screenshots/mail.png)

### 8. 即时通讯

![即时通讯](screenshots/im.png)

### 9. 文件管理

![文件管理](screenshots/file.png)

### 10. 会议管理

![会议管理](screenshots/meeting.png)

### 11. 研发项目管理（SDLC 七阶段）

![研发项目管理](screenshots/rdm-project.png)

### 12. 数据大屏

![数据大屏](screenshots/dashboard-screen.png)

## 技术栈

| 类别 | 技术 | 说明 |
| --- | --- | --- |
| 开发语言 | Java 17、JavaScript、Python（文档脚本） | — |
| 后端框架 | Spring Boot 3.2.0、Spring Cloud 2023.0.0 | RESTful 接口与分层架构 |
| 微服务组件 | Spring Cloud Gateway、Spring Cloud Alibaba 2023.0.1.0、Nacos（可选） | 统一路由、鉴权与可选服务发现 |
| 数据访问 | MyBatis-Plus 3.5.5、MySQL 8.0.33、Druid 1.2.20 | 通用 CRUD、分页与连接池 |
| 身份认证 | JJWT 0.11.5 | 无状态令牌登录与角色权限 |
| 接口文档 | Knife4j 4.4.0（OpenAPI 3） | 在线接口调试与文档 |
| AI 能力 | Spring AI、智谱 GLM（OpenAI 兼容） | 对话、Function Calling、RAG、图像识别 |
| PC 前端 | Vue 3.4、Vite 5.2、Vue Router 4、Pinia 2、Element Plus 2.6、Axios | 组合式 API 与按需组件 |
| 数据可视化 | ECharts 5.5、vue-echarts | 工作台、统计与大屏图表 |
| 富文本 / 编辑器 | wangEditor 5、markdown-it | 邮件、公告与文档内容 |
| 移动端 | uni-app（Vue 3）、Vite 5 | H5 / App / 微信小程序多端 |
| 实时通信 | WebSocket、PeerJS | 站内消息与点对点通话 |
| 构建工具 | Maven、npm | 后端多模块聚合构建 |

## 项目结构

```text
OASystem/
├── oa-cloud/                         # 后端 Spring Cloud 多模块工程
│   ├── oa-cloud-gateway/             # 统一网关：路由转发、CORS、鉴权
│   ├── oa-cloud-common/              # 统一返回、异常处理、JWT 工具
│   ├── oa-cloud-api/                 # Feign 远程调用接口层
│   ├── oa-cloud-system/              # 用户、部门、角色权限、菜单、工资条等
│   ├── oa-cloud-attendance/          # 考勤、日程、工作计划
│   ├── oa-cloud-process/             # 流程审批引擎
│   ├── oa-cloud-task/                # 任务管理
│   ├── oa-cloud-notice/              # 通知公告
│   ├── oa-cloud-file/                # 文件管理与笔记
│   ├── oa-cloud-mail/                # 邮件中心（站内信 + SMTP）
│   ├── oa-cloud-discuss/             # 讨论区
│   ├── oa-cloud-address/             # 通讯录
│   ├── oa-cloud-ai/                  # AI 助手与智能应用
│   ├── oa-cloud-im/                  # 即时通讯
│   ├── oa-cloud-screen/              # 数据大屏聚合接口
│   ├── oa-cloud-biz/                 # 业务扩展
│   └── oa-cloud-rdm/                 # 研发管理 + 智能表格
├── oa-web-frontend/                  # PC 前端（Vue 3 + Vite）
│   ├── src/
│   │   ├── api/                      # 接口请求封装
│   │   ├── components/               # 公共组件
│   │   ├── layouts/                  # 页面布局
│   │   ├── router/                   # 路由与权限守卫
│   │   ├── stores/                   # Pinia 状态管理
│   │   ├── styles/                   # 全局样式与主题
│   │   ├── utils/                    # 请求、鉴权等工具
│   │   └── views/                    # 业务页面
│   └── vite.config.js                # 开发代理：/api → 网关
└── oa-mobile/                        # 移动端（uni-app Vue 3）
    ├── src/
    └── vite.config.js
```

## 服务端口

| 服务 | 端口 | context-path | 职责 |
| --- | ---: | --- | --- |
| oa-cloud-gateway | **8080** | — | 统一网关入口 |
| oa-cloud-system | 8081 | `/system` | 用户、组织、权限、工资条、系统设置 |
| oa-cloud-attendance | 8082 | `/attendance` | 考勤、日程、工作计划 |
| oa-cloud-process | 8083 | `/process` | 流程审批 |
| oa-cloud-task | 8084 | `/task` | 任务管理 |
| oa-cloud-notice | 8085 | `/notice` | 通知公告 |
| oa-cloud-file | 8086 | `/file` | 文件管理与笔记 |
| oa-cloud-mail | 8087 | `/mail` | 邮件中心 |
| oa-cloud-discuss | 8088 | `/discuss` | 讨论区 |
| oa-cloud-address | 8089 | `/address` | 通讯录 |
| oa-cloud-ai | 8090 | `/ai` | AI 助手与智能应用 |
| oa-cloud-im | 8091 | `/im` | 即时通讯 |
| oa-cloud-screen | 8092 | `/screen` | 数据大屏 |
| oa-cloud-rdm | 8094 | `/rdm` | 研发管理与智能表格 |

## 快速开始

### 1. 环境要求

- JDK 17、Maven 3.8+
- Node.js 18+
- MySQL 8（默认 `localhost:3306`）
- Nacos 2.x（可选，仅跨服务 Feign 调用时需要）

### 2. 数据库初始化

```sql
CREATE DATABASE oasys DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
```

> 数据库结构与初始化脚本包含演示数据，出于数据安全考虑未纳入本仓库，可联系作者获取后导入 `oasys` 库。
> 各服务默认连接 `jdbc:mysql://localhost:3306/oasys`，账号 `root` / `123456`，请按实际环境修改各自的 `application.yml`。

### 3. 启动后端

```bash
cd oa-cloud
mvn clean install -DskipTests

# 按顺序启动（每个模块一个终端）
# 1) oa-cloud-gateway    :8080
# 2) oa-cloud-system     :8081
# 3) oa-cloud-mail       :8087   ← 邮件功能必须
# 4) oa-cloud-process    :8083   ← 研发管理需要（rdm 会 Feign 调用）
# 5) oa-cloud-rdm        :8094
# 6) 其他业务模块按需启动
```

接口文档（Knife4j）：`http://localhost:8087/mail/doc.html`，其他模块按其端口类推（如研发模块 `http://localhost:8094/rdm/doc.html`）。

### 4. 启动 PC 前端

```bash
cd oa-web-frontend
npm install
npm run dev      # http://localhost:5173，/api 已代理到 localhost:8080
```

### 5. 启动移动端（可选）

```bash
cd oa-mobile
npm install
npm run dev:h5
```

## 默认账号

种子数据内置账号：

| 用户名 | 姓名 | 邮箱 | 角色 |
| --- | --- | --- | --- |
| `admin` | 系统管理员 | admin@company.com | 系统管理员 |
| `zhangsan` | 张三 | zhangsan@company.com | 普通员工 |
| `lisi` | 李四 | lisi@company.com | 部门经理 |

## 说明

- 本项目为学习交流用途的演示项目。
- 仓库不包含数据库脚本、运行时上传文件、日志与构建产物。
