# 校园二手交易平台

软件工程课程项目，包含用户端、管理端和独立 Spring Boot 后端。主要实现商品发布与检索、买卖履约、模拟支付与退款、商品治理与申诉、客服工单、角色权限及审计。

本仓库是精简后的公开源码，不包含本地数据库、真实账号、上传图片、私有凭证、测试资料或已安装的运行环境。

## 项目结构

```text
secondhand-platform/
├── README.md
├── .gitignore
├── .env.example                    # 环境变量示例，无实际密码
├── server/
│   ├── pom.xml                     # 后端依赖及构建配置
│   └── src/main/
│       ├── java/                   # 业务代码与数据库维护命令
│       └── resources/
│           ├── application.yml     # 数据库密码从环境变量读取
│           ├── platform-information.json
│           └── db/                 # 结构契约与 V001—V005 迁移
├── web-app/                        # 用户端
│   ├── src/
│   ├── public/
│   ├── package.json
│   ├── pnpm-lock.yaml
│   └── vite.config.ts、tsconfig*.json、index.html
├── admin-web/                      # 管理工作台，结构同用户端
└── docs/
    ├── 01-需求分析.md
    ├── 02-概要设计.md
    ├── 03-详细设计.md
    └── 公开源码说明.md
```

保留两端各自的 `pnpm-lock.yaml`，用于固定依赖。`server/src/main/resources/db` 是重建数据库结构需要的源码，不是数据库业务数据，不能和 `data` 一起删掉。

## 主要功能

- 用户：注册登录、资料维护、账户安全及预配置恢复码。
- 商品：发布、图片、筛选分页、卖家发布管理。
- 交易：单件下单、模拟支付、卖家确认、发货收货、双方评价及退款。
- 治理：商品抽检、举报复核、下架处罚、卖家申诉及复核恢复。
- 客服：工单、临时会话、材料、上报、优先级及通知。
- 后台：客服、管理员、总管分层权限，人员转交退休、流水审核和审计。

支付和物流为课程模拟；客服助手使用本地规则，不接入外部大模型。当前不依赖 Docker、Redis 或 MinIO。会话保存在后端进程内，重启后需要重新登录，不是 JWT 或多实例会话方案。

## 环境与构建

参考开发环境：JDK 21（编译目标 Java 17）、Maven 3.9.11、Node.js 24、pnpm 11、MySQL 8.0.44。前端使用 Vue 3、TypeScript 和 Vite，具体依赖以各自的构建文件及锁文件为准。

在仓库根目录分别执行：

```powershell
# 后端源码构建；本公开版按要求不包含测试用例
mvn -f server/pom.xml -Dmaven.test.skip=true package

# 用户端
pnpm --dir web-app install --frozen-lockfile
pnpm --dir web-app build

# 管理端
pnpm --dir admin-web install --frozen-lockfile
pnpm --dir admin-web build
```

不提交 `node_modules`、`target`、`dist`。构建时在本机生成即可。

## 配置与运行边界

`.env.example` 只说明变量名称。Spring Boot 不会自动读取根目录的 `.env` 文件；应在 PowerShell、IDEA 或运行环境中设置变量。至少设置 `SECONDHAND_DB_PASSWORD`，本公开版没有数据库密码回退值。

```powershell
$env:SECONDHAND_DB_USER = 'secondhand_app'
# SECONDHAND_DB_PASSWORD 请在自己的本机环境中设置，不写入 Git
```

数据库已由维护流程正确初始化为 V005 后，后端运行参数为：

```powershell
java -jar server/target/secondhand-backend-1.0.0.jar --spring.flyway.enabled=true --spring.flyway.target=5
```

不要对不明来源的已有数据库执行初始化或自动升级，不要关闭结构守卫或修改历史迁移文件。空库、已有库接管和版本升级是不同操作。

现有数据库维护命令仍包含原 Windows 开发目录和专用 MySQL 实例的身份校验。公开版保留这些安全限制，没有改造成跨机器一键安装器；首次部署不能仅靠上述运行命令完成。具体限制见 [公开源码说明](docs/公开源码说明.md)。

已正确配置后，开发模式分别执行 `pnpm --dir web-app dev`、`pnpm --dir admin-web dev`。默认用户端为 `127.0.0.1:5173`，管理端为 `127.0.0.1:5174`，后端为 `127.0.0.1:48080`。

## 账号与公开范围

本仓库不提供现有机器的总管账号密码，不包含业务数据或默认会员。程序在首次缺少 `admin` 时会生成随机总管初始密码并输出到启动终端；启动记录属于敏感本地资料，不能提交到仓库。首次登录后应自行修改密码。

公开版有意不包含 `tests/`、`server/src/test/`、验收记录和负载测试结果，不将源码构建当作功能测试，也不宣称本公开副本已完成异机部署验证。

本次整理未替项目选择或添加开源许可证；发布前请核对保留代码和素材的来源、署名及许可证要求。
