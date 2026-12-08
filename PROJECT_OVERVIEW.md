# CSC1004 ChatRoom 项目总览

## 项目简介

这是一个 Java 多人聊天室，提供 **Swing 桌面客户端**和**浏览器客户端**。两种客户端接入同一台 Java 服务器，能够互相收发公共聊天室消息、查看在线用户和搜索历史。服务器使用 SQLite 保存消息、用户和消息接收记录。

项目使用 JDK 22 和 SQLite JDBC。网页部分为原生 HTML、CSS、JavaScript，无 npm 依赖或前端构建步骤。系统面向课程演示，不是用于互联网生产环境的安全聊天服务。

## 架构概览

```mermaid
flowchart LR
    Swing[Swing 桌面客户端] <-->|TCP 1009 / Java Message| Server[Server：聊天室核心]
    Browser[浏览器客户端] <-->|HTTP API / SSE 8080| Web[WebServer]
    Web <--> Hub[ChatHub 接口]
    Hub <--> Server
    Server --> DB[HistoryDB：SQLite JDBC]
    DB --> SQLite[(History.db)]
    Web --> Static[src/web 静态资源]
```

`Server` 是业务中心，负责用户、广播和两种客户端之间的消息互通。Swing 客户端通过 TCP 和 Java 对象序列化协议接入；网页客户端通过 HTTP JSON API 发送请求，通过 SSE 接收服务端推送。`ChatHub` 将网页接口与服务器核心连接起来。两种客户端在服务器内部汇合，使用同一套在线用户状态和历史数据。

## 目录结构

```text
CSC1004_ChatRoom/
├─ src/
│  ├─ Server.java          TCP 服务、管理窗口、聊天室业务和消息广播
│  ├─ Client.java          Swing 桌面客户端
│  ├─ WebServer.java       HTTP 静态资源、JSON API、SSE 和网页会话
│  ├─ ChatHub.java          网页服务调用的聊天室接口
│  ├─ HistoryDB.java       SQLite 数据库访问与旧记录导入
│  ├─ Message.java         桌面 TCP 协议中的消息对象
│  ├─ MessageType.java     消息类型常量
│  ├─ ChannelType.java     桌面客户端页面状态
│  ├─ Json.java            网页 API JSON 编解码
│  └─ web/                 浏览器客户端 HTML、CSS、JavaScript
├─ lib/
│  └─ sqlite-jdbc-*.jar    SQLite JDBC 驱动
├─ out/artifacts/
│  ├─ Server.jar           服务器可执行包
│  ├─ Client.jar           桌面客户端可执行包
│  └─ lib/                 服务器运行所需 JDBC 驱动
├─ docs/                   网页登录界面截图
├─ Build.cmd               编译并打包脚本
└─ README.md               使用说明
```

运行服务器会在服务器 JAR 旁创建 `History.db`。数据库和聊天历史属于运行数据，不应作为源码或发布包的一部分提交；仓库忽略规则用于排除聊天记录、数据库、临时诊断文件、备份和本机启动脚本。

## 模块职责

### Server

`Server.java` 启动 Swing 管理窗口并监听 TCP `1009`。接受每个桌面客户端连接后，为连接创建 `ClientHandler` 和处理线程。服务器负责分配或找回用户编号、更新在线状态、广播普通消息及系统通知、处理历史和搜索请求，并把管理员窗口输入的内容广播给用户。

服务器同时实现 `ChatHub` 所声明的操作，供 `WebServer` 调用。因此网页发送消息时仍进入同一个广播和持久化流程。

### Client

`Client.java` 是原有 Swing 桌面端。它通过 TCP 连接 `Server`，使用 `ObjectInputStream` 和 `ObjectOutputStream` 传递 `Message`。登录后点击 **Group** 进入群聊，再发送消息；桌面端还保留在线用户列表、历史搜索和管理员公告显示等原有交互。

### WebServer 与浏览器端

`WebServer.java` 使用 JDK 的 `com.sun.net.httpserver.HttpServer`，默认监听 HTTP `8080`，服务 `src/web/` 资源并处理 `/api/` 路由。浏览器用 JSON 请求登录、退出、加载消息、搜索和发送；`/api/stream` 使用 SSE 推送聊天消息及在线列表变化。HTTP 服务为每个请求分配一个虚拟线程。

网页登录生成随机会话 ID，并通过 `HttpOnly`、`SameSite=Lax` Cookie 关联会话。网页会话只保存在内存中，服务器重启后网页用户需要重新登录。

### HistoryDB 与 SQLite

`HistoryDB.java` 管理一个 SQLite JDBC 连接，负责建表、写入和查询。数据库创建索引，并对读写方法使用 `synchronized`，避免多处理线程同时操作同一个连接。主要表如下：

| 表 | 保存内容 |
| --- | --- |
| `messages` | 消息正文、发送者、发送者编号、毫秒时间戳，按自增 ID 排序 |
| `receivers` | 消息对应成功写出的接收者编号；外键关联消息，删除消息时级联删除 |
| `users` | 用户编号、昵称、首次出现时间和退出时间 |
| `schema_meta` | 数据库迁移元信息，例如旧聊天记录是否导入 |

当同目录存在旧文件且数据库尚未标记导入时，服务器尝试将 `History.txt` 按旧格式导入数据库，并用 `schema_meta` 标记只执行一次。数据库损坏或权限问题可能影响持久化；部分数据库写入失败会记录到服务器窗口，消息广播本身尽可能继续。

## 主要流程

### 桌面端消息流程

1. 桌面客户端连接 `127.0.0.1:1009`，与服务器建立 Java 对象流。
2. 用户发送昵称，服务器分配新的五位编号；以 `#12345` 格式输入已有编号时，可以尝试找回原昵称和编号。
3. 客户端点击 **Group**，请求历史消息。
4. 用户发送的 `COMMON` 消息交给服务器广播。
5. 服务器把消息写入 SQLite，再发送给桌面连接和网页在线会话，并记录成功写出的接收者。

### 网页端消息流程

1. 浏览器访问 `http://localhost:8080/` 获取网页资源。
2. 浏览器向 JSON 登录接口提交昵称，服务器返回会话 Cookie 与用户信息。
3. 浏览器加载最近历史和在线用户，并建立 SSE 连接。
4. 发送消息时通过 HTTP POST 交给 `WebServer`，再经 `ChatHub` 进入 `Server` 广播流程。
5. 服务端用 SSE 向浏览器推送新消息，桌面客户端则收到 TCP 对象消息。

## 功能

- 公共聊天室及加入、退出系统通知
- Swing 桌面客户端和浏览器客户端同时在线
- 在线用户列表
- SQLite 聊天历史持久化
- 关键词及发送者历史搜索；网页搜索支持 `from:昵称`
- 五位用户编号找回
- 管理员控制台向两端广播，按编号要求桌面端用户退出或向其发送公告
- 旧 `History.txt` 一次性迁移到 SQLite

## 构建和运行

需要 JDK 22。可在 Windows 项目目录执行：

```powershell
.\Build.cmd
```

构建输出到 `out\artifacts\`。服务器 JAR 需要和 `lib\sqlite-jdbc-*.jar` 依赖放在约定的相邻目录结构中。先启动服务器，再在另一个终端启动桌面客户端。服务器进程同时提供 TCP 和 HTTP 服务。

```powershell
java -jar out\artifacts\Server.jar
java -jar out\artifacts\Client.jar
```

桌面客户端连接服务器本机地址 `127.0.0.1:1009`；浏览器访问 `http://localhost:8080/`。跨设备访问时，浏览器需要连接服务器电脑可达的 IP 和 HTTP 端口，桌面客户端也需在地址框中填写服务器 IP 和 TCP 端口。防火墙及网络路由必须允许相应端口。

网页端口默认为 `8080`，可用 JVM 属性覆盖：

```powershell
java -Dchatroom.web.port=9000 -jar out\artifacts\Server.jar
```

若网页端口被占用，服务器会报告网页服务启动失败；桌面 TCP 服务仍可能运行。TCP 端口当前固定为 `1009`。

## 用户编号与认证边界

账号编号范围为 `10000`–`99999`。首次进入时获得编号；之后输入 `#编号` 可以恢复编号和原昵称。若编号未知或仍处于在线状态，服务器会拒绝找回。

编号不需要密码，也不是秘密凭证。该设计仅适合课程演示；任何知道编号的人都可能以该编号登录。系统没有 TLS、账号密码、登录限流或适用于公网的安全保护，不应直接暴露到互联网。

## 当前限制

- **单机 SQLite。** 所有数据库操作经过一个连接并串行化，适合小型课堂项目，不适合高并发服务。
- **历史读取进内存。** 启动时加载历史，搜索扫描内存；消息量扩大后会增加内存和查询时间。
- **广播有同步成本。** 桌面和网页推送与广播过程关联，慢客户端可能延长一轮广播处理时间。
- **网页会话不持久。** 服务器进程重启会丢失内存会话，但消息和用户记录保存在 SQLite。
- **客户端仍是两种协议。** 桌面端使用 Java 序列化对象，网页端使用 JSON 和 SSE；两者通过服务器业务逻辑互通，不是直接相互通信。
- **Swing 线程与网络处理耦合。** 桌面端和服务器窗口仍把 UI 与网络处理放在同一程序结构中，线程安全和界面响应仍需要注意。
- **编号找回不是安全认证。** 用户昵称和编号不能替代密码身份验证。

## 故障排查

| 现象 | 检查方向 |
| --- | --- |
| Server 启动失败 | 查看服务器窗口的启动错误，检查 TCP `1009` 是否被占用、JDK 与 JDBC 驱动路径是否正确 |
| 浏览器打不开 | 查看服务器是否显示 Web 地址，确认 `8080` 或自定义端口未被占用 |
| 桌面端连不上 | 确认服务器已监听，地址指向服务器而非客户端自身，检查防火墙 |
| 桌面端不能发言 | 登录成功后是否点了 **Group** |
| 浏览器提示编号已在线 | 先从该账号已有的桌面连接或其他浏览器会话退出 |
| 历史记录看起来变了 | 检查是否启动了不同目录下的 `Server.jar`；每个服务器目录会有各自的数据库 |
| SQLite JDBC 驱动缺失 | 确认服务器 JAR 旁存在构建说明要求的 `lib/sqlite-jdbc-*.jar` |

## GitHub 发布内容

源码、README、网页资源、驱动依赖和最终桌面/服务器 JAR 是项目内容。运行时聊天记录 `History.txt`、SQLite 数据库 `History.db`、构建诊断输出、旧 JAR 备份和本机 `Start-*.cmd` 脚本应由 `.gitignore` 排除。发布 JAR 时需同时提供服务器运行所需的 SQLite JDBC 驱动。
