# PDF 文件显示与管理系统

一个 B/S 架构的 PDF 管理与在线阅读系统：**上传入库 → 分类打标 → 全文检索 → 在线阅读 → OCR → 书签批注 → 版本回溯 → 权限与日志**，一条链路全部打通。

课程设计项目 · 3 人团队 · 本人担任组长，负责后端开发与全部设计文档

## 技术栈

| 层次 | 技术选型 |
| --- | --- |
| 后端框架 | Spring Boot 3.2.5、MyBatis-Plus 3.5.7 |
| 数据库 | H2 2.2（文件模式，开箱即用）/ MySQL 8，11 张表 |
| PDF 处理 | Apache PDFBox 2.0.31（元数据解析、文本抽取、渲染） |
| 前端 | 原生 HTML / CSS / JavaScript，PDF.js 4.4.168 本地渲染（不依赖外网 CDN） |
| OCR | Tesseract（chi_sim + eng），异步任务 + 进度轮询 |
| 构建 | Maven，JDK 17+ |

## 功能一览

**账号与权限**
- 角色三级：Admin / DocAdmin / GeneralUser，下载、打印、编辑三项权限在「权限矩阵」页面配置，改完立即生效
- 登录密码错 5 次锁定 5 分钟；同一账号只保留最新会话，旧 Token 自动失效
- 下载 / 打印 / 编辑在服务端做二次校验，越权返回 3001 并落日志；系统内最后一个管理员不会被降级

**上传与解析**
- 拖拽批量上传，只收 PDF；单文件 200MB、批量 1000MB、一次最多 20 个
- 按 MD5 查重，重复文件直接提示已存在的文档编号
- 2MB 分片上传，断点可续传
- 入库即解析页数与文档元数据并抽取全文；无文字的扫描件自动排队进入 OCR
- 损坏的 PDF 单独标记为异常，不进入正常列表

**分类、标签与检索**
- 分类最多 3 级，同级重名拒绝，有子分类或挂有文档时不允许删除
- 标签支持改名、合并；单文档最多挂 10 个标签
- 检索可叠加分类（含子分类）、标签（AND/OR）、关键词（AND/OR）、时间、上传人、大小区间，结果可多字段排序，全文命中会给出页码、次数与高亮片段

**阅读器**
- 翻页 / 跳页 / 双击缩放 / 旋转 / 适应宽度 / 全屏，缩略图与文档目录跳转
- 阅读进度保存在浏览器本地；从列表进阅读器再返回，原筛选条件不丢
- 书签与批注按用户隔离，批注按页面坐标落点，草稿每 30 秒自动保存
- 打印指定页码、指定份数

**OCR**
- 按页异步识别，可指定起止页，前端轮询进度并可取消，已完成的页保留
- 结果可导出 txt，同时并入全文索引

**版本与归档**
- 上传新版本必须填写变更说明，版本号自增；历史版本可在线预览、下载，不可删除
- 版本回溯生成新的版本记录，旧文件全部保留
- 归档文档禁止下载与打印，支持批量下载（打包 zip）与批量归档 / 解除归档

**日志**
- 记录操作人、动作、对象、时间和 IP，可按时间段与动作筛选、按动作统计、导出 CSV
- 普通用户只能查看自己的操作记录

## 目录结构

```
pdf--viewer-scu/
├─ pom.xml
├─ sql/
│  └─ pdf_manager.sql              MySQL 建库脚本（11 张表）
├─ samples/                        测试用 PDF（正常 / 英文 / 损坏 / 重复副本 / 演示文档）
├─ docs/screenshots/               界面截图（webp）
└─ src/
   └─ main/
      ├─ java/com/course/pdfmanager/
      │  ├─ common/                统一返回、错误码、PDF 工具、上下文
      │  ├─ config/                拦截器、MyBatis-Plus、跨域等配置
      │  ├─ controller/            登录、文档、分类、标签、书签、OCR、日志等接口
      │  ├─ service/               业务逻辑
      │  ├─ dao/                   Mapper
      │  ├─ entity/ dto/           实体与传输对象
      │  └─ interceptor/           登录态与权限拦截
      └─ resources/
         ├─ application.yml
         ├─ schema-h2.sql          H2 建表（与 MySQL 版结构一致）
         └─ static/                index / home / reader 三个页面 + css + js
```

## 本地运行

前置：JDK 17+、Maven 3.8+；数据库可选（不装 MySQL 会自动使用 H2 文件库）。

```bash
# 1. 可选：建 MySQL 库（不执行则走 H2）
mysql -u root -p < sql/pdf_manager.sql

# 2. 配置数据库账号，建议用环境变量而不是写进配置文件
export DB_USER=root
export DB_PASSWORD=你的密码        # Windows: set DB_PASSWORD=你的密码

# 3. 启动
mvn spring-boot:run
```

浏览器打开 <http://localhost:8080>。首次启动会幂等创建三个演示账号：

| 账号 | 密码 | 角色 |
| --- | --- | --- |
| admin | Admin123! | 系统管理员 |
| docadmin | Doc12345! | 文档管理员 |
| reader | Read12345! | 普通读者 |

**关于 PDF 渲染资源**：仓库未包含第三方静态资源 `src/main/resources/static/lib/pdfjs/`。从 [PDF.js releases](https://github.com/mozilla/pdf.js/releases) 下载 4.4.168 的发行包，解压后把整个目录放到 `static/lib/pdfjs/`，阅读器即可正常渲染。**OCR 功能**同理，需要本机已安装 Tesseract 并带有 `chi_sim` 语言包，未安装时其余功能不受影响。

## 数据库设计

共 11 张表，按 3NF 拆分：`t_user`、`t_category`、`t_tag`、`t_document`、`t_doc_tag`、`t_doc_version`、`t_bookmark`、`t_annotation`、`t_permission`、`t_operation_log`、`t_ocr_record`。文档与标签通过 `t_doc_tag` 关联表解耦多对多，书签、批注、版本均以文档号外键挂在 `t_document` 下；H2 与 MySQL 两套建表脚本结构保持一致，便于切换。

## 实现要点

- **上传链路**：分片写入临时目录 → 合并 → MD5 比对去重 → 落库 → 解析元数据 → 抽文本入索引，任一步失败都回滚临时文件，避免产生脏数据。
- **OCR 队列**：上传时只做标记入队，实际识别走独立的异步线程池，按页入库并写 `t_ocr_record`，前端靠轮询拿进度，取消时已完成的页保留、未完成的释放。
- **权限校验**：前端隐藏入口只是体验层，真正的拦截放在拦截器 + 服务层二次校验，越权统一抛 3001 并写审计日志。
- **版本不可变**：历史版本文件只追加不覆盖，回溯动作本身也生成一条新版本记录，保证任意时刻都能追到"谁在什么时候把文档改成了什么"。

## 界面截图

| 登录 | 文档列表 |
| --- | --- |
| ![登录页](docs/screenshots/01-login.webp) | ![文档列表](docs/screenshots/02-doc-list.webp) |

| 全文检索（命中片段高亮） | 在线阅读器 |
| --- | --- |
| ![全文检索](docs/screenshots/03-search-result.webp) | ![阅读器](docs/screenshots/04-reader.webp) |

| 分片上传与打标 | 权限矩阵 |
| --- | --- |
| ![上传](docs/screenshots/05-upload.webp) | ![权限矩阵](docs/screenshots/06-permission-matrix.webp) |

## 已知限制

- 单机部署，会话与 Token 存在应用内存里，未做分布式会话。
- 全文检索基于数据库 LIKE 加索引表实现，文档量级到万级以上需要替换为 ES 等方案。
- OCR 依赖本地 Tesseract 进程，未做任务队列的持久化重试。
