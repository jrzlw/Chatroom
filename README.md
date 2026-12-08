# CSC1004 ChatRoom

这是一个 Java 课程项目。浏览器和 Swing 桌面客户端可以加入同一个公共聊天室，互相收发消息。服务器把聊天记录保存在 SQLite 中，重启后仍可查询。

## 运行

在仓库根目录打开终端，使用 Java 22 启动服务器。保留 `out/artifacts/lib/` 的目录结构，服务器会从这里加载 SQLite JDBC 驱动。

```powershell
java -jar out/artifacts/Server.jar
```

- **浏览器**访问 [localhost:8080](http://localhost:8080/)，输入昵称即可加入。
- **桌面端**在另一个终端运行 `java -jar out/artifacts/Client.jar`。连接 `127.0.0.1:1009`，输入昵称后点 **Group** 进入群聊。登录默认显示在线用户列表，在该页面按发送不会提交消息。

在另一台电脑上使用时，将上述本机地址换成服务器电脑的局域网地址。桌面端固定用 TCP 1009。网页默认用 HTTP 8080，可在启动服务器时通过 JVM 参数 `"-Dchatroom.web.port=9000"` 修改，参数放在 `-jar` 前。

## 聊天与搜索

首次登录会分配五位用户编号。以后可在昵称框输入 `#12345` 这样的编号恢复原来的昵称和编号。同一编号只能有一个在线会话。了解编号的人即可登录，因此请在可信的本机或局域网环境中使用。

网页搜索框可以输入关键词，也可以输入 `from:Alice 关键词`，只查 Alice 发出的匹配消息。服务器窗口直接发送文本会向两端广播。窗口中的 `[logout]:用户ID` 和 `[announce]:用户ID:正文` 命令目前只对桌面连接生效。

## 代码与数据

| 文件 | 职责 |
| --- | --- |
| [Server.java](src/Server.java) | 接收桌面 TCP 连接，管理用户和广播，并实现 `ChatHub` |
| [Client.java](src/Client.java) | Swing 客户端，通过 TCP 发送和接收 Java `Message` 对象 |
| [WebServer.java](src/WebServer.java) | 用 JDK 自带的 HTTP 服务提供网页和 JSON 接口，通过 SSE 推送消息和在线列表 |
| [src/web/](src/web/) | 网页端的 HTML、CSS 和 JavaScript |
| [HistoryDB.java](src/HistoryDB.java) | 通过 JDBC 读写 SQLite，导入旧版文本记录 |

两端发出的消息都进入服务器的广播流程。服务器先尝试写入消息，再分别向桌面端和已连接 SSE 的浏览器推送，最后保存成功写出的接收者。接收记录反映服务器的写入结果。历史在启动时载入内存，当前搜索直接扫描内存中的记录。

从 JAR 启动时，数据库 `History.db` 保存在 `Server.jar` 所在目录。从 IDE 运行时则保存在工作目录。如果数据库尚未导入旧记录，而且同一数据目录存在 `History.txt`，服务器会尝试导入并在数据库中记录完成状态。网页会话只保存在内存中，重启服务器后需要重新登录。

详细的模块和数据结构见 [项目总览](PROJECT_OVERVIEW.md)。

## 重新构建

Windows 下安装 JDK 22 后，在仓库根目录运行：

```powershell
.\Build.cmd
```

脚本默认使用 `C:\Program Files\Java\jdk-22\bin`。如果 JDK 装在其他位置，调整脚本中的 `CHATROOM_JAVA`。构建会更新 `out/artifacts/` 中的两个 JAR 和服务器依赖，网页资源也随 JAR 打包。
