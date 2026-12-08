# CSC1004 ChatRoom：项目说明与架构

本文根据当前 `src/` 源码整理，记录截至 2026-12-08 的实现情况。仓库保留源码和最终 Client/Server JAR；聊天历史、测试/诊断文件、编译中间产物和本机启动脚本不会提交。修改源码后需要重新编译打包才能生效。

## 1. 项目定位

这是一个使用 **Java Swing 图形界面、TCP Socket 和 Java 对象序列化**实现的桌面多人聊天室。一个服务器接收多个客户端连接，集中管理在线用户、广播消息和保存聊天记录。

项目没有 Web 前端、HTTP 接口、数据库或第三方框架，也没有 Maven、Gradle 构建文件。客户端和服务器都是带窗口的独立 Java 程序，主要用于演示网络通信、线程、事件处理和文件读写。

这里的“登录”是提交一个昵称并领取本次连接的用户 ID，不是带密码验证的账号登录。当前只有一个公共聊天室，没有多个房间或普通用户之间的私聊功能。

## 2. 目录与模块

```text
CSC1004_ChatRoom/
├─ src/                         Java 源码和清单（提交）
├─ out/artifacts/
│  ├─ Client.jar                客户端可执行包（提交）
│  ├─ Server.jar                服务器可执行包（提交）
│  └─ History.txt               聊天记录（忽略）
├─ README.md                    项目说明（提交）
├─ .gitignore                   Git 忽略规则（提交）
├─ .idea/                       IDEA 项目配置
├─ CSC1004_ChatRoom.iml         IDEA 模块配置
├─ History.txt                  本地聊天记录（忽略）
└─ Start-*.cmd                  本机启动脚本（忽略）
```

编译输出、诊断/测试文件、重复 JAR 和备份 JAR 也由 `.gitignore` 排除。

修复前的服务器包另存为相邻的 `Server.jar.before-path-fix`。`out/` 被 `.gitignore` 忽略，因此共享源码时不能假定构建产物也会自动共享。

## 3. 整体架构

```mermaid
flowchart LR
    A[客户端 A：Swing 窗口] <-->|TCP / Message 对象| S[Server：监听 1009]
    B[客户端 B：Swing 窗口] <-->|TCP / Message 对象| S
    S --> H[每个连接一个 ClientHandler 线程]
    H --> U[在线用户 Users]
    H --> M[历史 History / 接收者 Receiver]
    H --> G[SendAll 广播]
    G --> F[FOUT 追加记录]
    F --> D[(History.txt)]
    D --> R[FIN 启动时读取]
    R --> M
```

这是直接的客户端—服务器架构。业务逻辑、网络处理和窗口更新集中在 `Client` 与 `Server` 两个大类中，没有进一步分成控制器、服务层、仓储层。理解和维护时应以这些实际类为边界。

### 3.1 客户端 Client

`Client` 继承 `JFrame`，实现 `ActionListener` 和 `KeyListener`。主要职责包括：

- 创建消息区、公告栏、输入框以及 Send、Group、Search、Cmd 等按钮。
- 解析用户输入的 `主机:端口`，创建 Socket 和对象输入/输出流。
- 发送登录请求、普通消息及查询请求。
- 在接收循环里根据 `Message.type` 更新窗口与客户端状态。

关键方法：`sendMessage()` 解释输入，`Send()` 序列化并发送对象，`printMessage()` 格式化聊天内容，两个事件回调处理按钮及键盘。

### 3.2 服务器 Server 与 ClientHandler

`Server` 同样继承 `JFrame`，服务器窗口兼任管理员控制台。启动时监听 TCP `1009`，加载历史记录，再循环接受客户端。

每次接受连接后，服务器构造一个 `ClientHandler`，建立对象流并分配随机 ID，随后创建一个线程运行其 `run()` 方法。该线程反复读取请求，执行登录、广播、查询或用户列表操作。异常断开时移除在线用户、记录退出时间、广播退出通知并关闭 Socket。

`SendAll()` 是公共广播入口，依次执行：写文件、把类型设为 `DELIVERY`、加入内存历史、在服务器窗口显示、向在线客户端发送、记录成功写出的接收者 ID。

### 3.3 线程模型

| 执行位置 | 主要任务 |
| --- | --- |
| 服务器 main 线程 | 初始化、读历史、接受连接；构造连接处理器时也执行握手 |
| 每个 ClientHandler 线程 | 读取对应客户端请求并处理业务 |
| 客户端 main 线程 | 构造窗口、等待连接成功、持续读取服务器消息 |
| Swing 事件分发线程（EDT） | 按钮与键盘事件，包括当前实现中的连接、发送操作 |

当前实现会在多个线程中直接更新 Swing 组件，也会在 EDT 上执行可能阻塞的网络操作。这解释了为什么某些网络异常会表现成“窗口还在，但按钮没有反应”。

## 4. 消息协议与数据模型

两端通过 `ObjectOutputStream.writeObject()` 和 `ObjectInputStream.readObject()` 交换 `Message`。这不是文本协议或 JSON；两端需要兼容的 Java 类定义。`Message` 实现 `Serializable`，`serialVersionUID` 为 `1L`。

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `type` | `int` | 消息类别，决定接收方如何解释对象 |
| `content` | `String` | 聊天正文、昵称、查询条件或提示文字 |
| `sender` | `String` | 聊天消息发送者名称 |
| `id` | `int` | 用户 ID；管理员消息使用 0 |
| `sendTime` | `Date` | 消息时间；用户信息消息中也用于表示退出时间 |

同一个类承担多种请求和响应，因此不同类型的字段含义可能不同。例如 `USER` 消息把用户名放在 `content` 中，`LOGIN_SUCCEED` 用 `id` 返回分配的 ID。

### 消息类型

| 值 | 常量 | 当前用途 |
| --- | --- | --- |
| 1 | `COMMON` | 客户端发出的普通聊天消息 |
| 2 | `REQUEST_ALL_HISTORY` | 请求全部历史 |
| 3、4 | `REQUEST_USER_HISTORY`、`REQUEST_CONTENT_HISTORY` | 已定义，当前未见对应处理分支 |
| 5 | `REQUEST_ONLINE_USER_LIST` | 请求在线用户列表 |
| 6、7 | `START_DELIVERY`、`END_DELIVERY` | 批量结果开始与结束 |
| 8 | `DELIVERY` | 历史消息和实际广播使用的投递类型 |
| 9 | `USER_ONLINE_INFO` | 已定义，当前未见对应处理分支 |
| 10 | `LOGOUT` | 服务器要求客户端退出 |
| 11 | `CLEAR` | 客户端支持清空显示，当前未见服务器发送路径 |
| 12、14 | `LOGIN_SUCCEED`、`LOGIN_REQUEST` | 登录成功响应与登录请求 |
| 13 | `SYSTEM_ANNOUNCE` | 左侧公告信息 |
| 15 | `LAST_RECEIVER` | 查询本人发送消息的接收者；实际遍历所有本人历史消息 |
| 16 | `USER` | 用户信息 |
| 17 | `ADDITION` | 直接追加的说明文字 |
| 18、19 | `SEARCH_BY_USERNAME`、`SEARCH_BY_KEYWORD` | 按用户名、关键词查询 |
| 20 | `SEARCH_RECEIVER` | 按精确消息内容查询接收者 |

## 5. 从连接到发送消息

```mermaid
sequenceDiagram
    participant C as Client
    participant S as Server / ClientHandler
    participant F as History.txt
    C->>S: TCP 连接并建立对象流
    S-->>C: SYSTEM_ANNOUNCE（分配的 ID）
    C->>S: LOGIN_REQUEST（昵称）
    S-->>C: LOGIN_SUCCEED（ID）
    S->>F: 保存用户进入通知
    Note over S: 广播进入通知，再加入在线用户表
    C->>S: REQUEST_ONLINE_USER_LIST
    S-->>C: 用户列表与批量结果边界消息
    Note over C: 用户点击 Group
    C->>S: REQUEST_ALL_HISTORY
    S-->>C: START_DELIVERY、历史消息、END_DELIVERY
    C->>S: COMMON（聊天正文）
    S->>F: 追加聊天记录
    S-->>C: DELIVERY（同时广播给其他在线用户）
```

**登录成功不等于已经切换到群聊页面。** 登录后客户端设置 `channel = ONLINE_USER_LIST`。Send 按钮和回车事件都先判断 `channel != 0`，满足时直接返回，不发送任何内容，也不弹提示。

点击 **Group** 后，`channel` 才变成 `GROUP_CHAT = 0`，标题变成 `用户名's ChatRoom`，并加载聊天历史。此时可以正常输入和发送。查询结束后如果仍处于查询页面，也要再次点击 Group。

`ChannelType` 表示本地页面状态，并不代表服务器有多个聊天室：

| 状态 | 值 | 说明 |
| --- | --- | --- |
| `GROUP_CHAT` | 0 | 群聊，可通过 Send/回车提交 |
| `ONLINE_USER_LIST` | 1 | 在线用户列表 |
| `SEARCH_RESULT` | 2 | 已定义，但现有查询代码主要使用值 3 |
| `LAST_MESSAGE` | 3 | 接收者查询和其他搜索结果页面 |

`channelOpen` 是另一个显示控制标志：批量投递开始时关闭，结束时若处于群聊则打开。不过 `DELIVERY` 分支始终显示，而服务器普通广播也转成了 `DELIVERY`，所以它并不是严格的页面消息隔离机制。

## 6. 功能与操作

### 客户端

| 操作/命令 | 效果 |
| --- | --- |
| 输入 `127.0.0.1:1009` 并发送 | 连接同一台电脑上的服务器 |
| 连接后输入昵称并发送 | 登录，无需密码 |
| Group | 进入群聊并获取完整历史 |
| Send | 在群聊状态提交输入 |
| Search | 给输入加上 `[search-by-keyword]:` 并执行查询 |
| `[online-users]` | 查看在线用户 |
| `[search-by-username]:Alice` | 按发送者名称精确匹配历史消息 |
| `[search-by-keyword]:hello` | 按子串或 LCS 相似度查找历史消息 |
| `[print-receiver]:消息正文` | 按正文精确匹配，查看服务器记录的接收者 |
| `[print-receiver]:the-message` | 当前实际返回所有本人历史消息及其接收者，并非仅最后一条 |
| ↹ 按钮 | 切换 Enter 发送或 Ctrl+Enter 发送模式 |

另一组回车组合用于在单行输入框中插入 `↵` 标记，显示消息时再按该标记分行。`Cmd` 按钮只添加 `[command]:` 前缀，源码没有通用 `[command]` 分发实现，不能把它理解为完整命令菜单。

除 Search 按钮直接调用查询逻辑外，通过输入框和 Send/回车提交上述命令时也受 `channel == 0` 限制。

### 服务器管理员

| 输入 | 效果 |
| --- | --- |
| 普通文本 | 作为 Admin 消息向所有在线用户广播 |
| `[logout]:用户ID` | 给指定用户发送退出要求；标准客户端收到后退出程序 |
| `[announce]:用户ID:公告正文` | 向指定用户发送公告，显示在客户端左侧 |

管理员功能直接位于服务器窗口，没有单独的管理员登录系统。

### 搜索算法

`Server.Cmp(a, b)` 在正文 `a` 包含关键词 `b` 时直接匹配；否则使用动态规划求最长公共子序列（LCS），要求：

```text
LCS(a, b) > 0.35 × (a.length + b.length)
```

匹配区分大小写。每条消息的 LCS 计算时间和空间均为 `O(nm)`，其中 `n`、`m` 为两个字符串的长度。搜索扫描全部内存历史，没有索引。

## 7. 数据保存方式

服务器的主要内存结构：

| 结构 | 内容 | 重启后是否保留 |
| --- | --- | --- |
| `History: Vector<Message>` | 聊天和用户进入/退出通知 | 从文件重建 |
| `Receiver: Vector<Vector<Integer>>` | 与历史下标对应的成功写出对象流的用户 ID | 否，读取旧历史时创建空列表 |
| `Users: ConcurrentHashMap<Integer, ClientHandler>` | 当前在线连接 | 否 |
| `used`、`names`、`logoutTime` 数组 | ID 使用情况、用户名、退出时间 | 否 |

接收者列表仅说明服务器发送操作未抛出异常，不是客户端确认收件或已读回执。它不持久化，所以不能在重启后可靠查询过去的接收者。

历史文件每行格式如下：

```text
消息正文$发送者名称$用户ID$yyyy-MM-dd HH:mm:ss
```

`FOUT` 以追加模式写入，每次写后 flush；`FIN` 逐行读取，用 `$` 切分并解析 ID、时间。字段数量不等于 4 的行被跳过；ID 或时间解析异常可能中断服务器初始化。正文、用户名中的 `$` 没有转义处理，因此这类内容可能导致历史恢复不完整。

当前服务器从 JAR 运行时，读写 **该 Server.jar 旁边的 `History.txt`**；从 IDE/class 文件运行时仍使用当前工作目录。两份服务器 JAR 所在目录不同，也会使用不同历史文件。不要同时在同一端口启动它们。

## 8. 启动与构建

### 现有 JAR

现有 JAR 的 class 主版本为 66，对应 Java 22；本机已使用 JDK 22.0.2 验证。项目 IDEA 配置也指定 JDK 22。

1. 先运行 `out/artifacts/Server.jar`，确认出现 `Server Start` 且没有启动错误。
2. 再运行 `out/artifacts/Client.jar`。
3. 发送默认地址 `127.0.0.1:1009`，等待连接成功。
4. 输入昵称并发送，登录成功后点击 **Group**。
5. 输入消息，通过 Send 或当前配置的发送快捷键提交。

也可双击根目录的 `Start-Server.cmd`、`Start-Client.cmd`。脚本固定切换到 `out/artifacts`，并调用本机 `C:\Program Files\Java\jdk-22\bin\java.exe`；换电脑或更换 JDK 安装路径时需调整脚本中的 `CHATROOM_JAVA`。

同机运行无需修改 IP。跨电脑连接时，客户端应填写服务器电脑在相应网络上的可达地址，例如 `服务器局域网IPv4:1009`；`127.0.0.1` 始终指客户端自己。服务器使用 `new ServerSocket(1009)`，没有把监听地址固定为某个旧局域网 IP；跨机器还需要网络路由和防火墙允许该 TCP 端口。

### 从源码编译打包

在项目目录打开 PowerShell，下面的命令把新产物放到独立的 `build` 目录，不覆盖现有 JAR 或聊天记录：

```powershell
$jdk = 'C:\Program Files\Java\jdk-22\bin'
New-Item -ItemType Directory -Force build\classes | Out-Null
$sources = Get-ChildItem src -Filter *.java | Select-Object -ExpandProperty FullName
& "$jdk\javac.exe" -encoding UTF-8 -d build\classes $sources
# 确认编译无错误后再打包：
& "$jdk\jar.exe" --create --file build\Server.jar --main-class Server -C build\classes .
& "$jdk\jar.exe" --create --file build\Client.jar --main-class Client -C build\classes .
```

这两个包会包含全部编译类，但 Main-Class 分别指定 Server、Client，因此启动入口不同。新服务器会使用 `build/History.txt`。现有源码中的清单和 IDEA artifact 配置主要面向服务器，不能仅修改包文件名就把服务器包变成客户端包。

## 9. 最近修复与验证范围

此前双击启动的服务器实际工作目录是 `C:\Windows\System32`，原先相对路径 `History.txt` 因此指向不合适的位置。修复仅调整服务器历史文件定位方式，并在初始化异常时向窗口追加 `Server startup failed: ...`，未修改 IP、端口、消息类型或通信架构。

已更新两处独立的 `Server.jar`，原包保留为 `.before-path-fix` 备份；`Client.jar` 未因该修复而改变。通过临时历史记录副本验证了两个协议客户端登录、消息广播、历史查询，以及在不同工作目录（包括 System32）启动时正确使用 JAR 旁边的历史文件。

这些验证说明上述通信和路径场景通过，不等于所有 GUI 操作、高并发、异常断网或所有命令都已全面测试。最近“登录后不能发送”对应的页面限制仍保留，需要先点击 Group。

## 10. 已知限制与排查顺序

| 现象 | 首先检查 |
| --- | --- |
| 登录成功但 Send/回车无反应 | 是否点击 Group；在线用户/搜索页面会直接忽略发送 |
| 服务器报 Address already in use | 是否已有服务器占用 1009；关闭重复实例 |
| 客户端无法连接 | 服务器是否初始化完成、地址是否正确、端口是否可达 |
| 连接时整个客户端卡住 | EDT 正在进行无显式超时的连接或对象流握手，服务器可能没有继续处理连接 |
| 双击 JAR 打开解压软件或没有窗口 | JAR 文件关联、Java 版本；可用启动脚本查看输出 |
| 历史记录似乎消失 | 是否启动另一目录的 JAR，或改用了 IDE/build 目录 |
| 查询接收者缺失 | 接收者记录不持久化，且不是可靠收件回执 |

从源码还能看出以下工程限制，本文仅记录，没有顺带改造：

- **并发一致性不足。** `Vector` 和 `ConcurrentHashMap` 的单个操作有并发保障，但历史与接收者列表的配套更新不是原子的；多个线程也可能同时写同一个对象输出流。
- **界面与网络耦合。** 工作线程直接修改 Swing 组件，EDT 中包含网络读写及 sleep；既可能卡界面，也有线程可见性问题。
- **连接恢复不足。** 没有自动重连、心跳、连接/握手超时机制；服务器在 accept 循环内构造对象流，异常或迟迟不完成握手的连接可能影响后续接入。
- **身份与安全能力有限。** 昵称不校验唯一性，无密码、TLS 或对象反序列化过滤；服务器对客户端消息里的发送者和 ID 缺乏严格核验，不适合直接作为公网服务部署。
- **ID 管理存在边界。** ID 随机分配并在登录时标记使用，分配与标记之间存在竞争窗口；退出后没有回收 used 标记。
- **存储格式简单。** 没有字段转义、索引、分页、文件轮转或容量限制；历史全部加载到内存，部分解析错误会影响启动。
- **命令行为不完全一致。** `LAST_RECEIVER` 名称与实际遍历行为不同；含额外冒号的参数重组不严谨；Cmd 按钮没有完整对应协议实现。

维护这个项目时，优先区分“启动环境问题”“客户端页面状态问题”和“实际通信异常”。当前架构足以理解和演示一个小型聊天室，但上述限制需要在扩大用途前分别处理。

