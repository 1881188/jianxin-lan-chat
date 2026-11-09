# Windows 运行包与交付验证

2026-11-09。统一分支 `codex/extended-features`，界面代码基于 C 的 `8ed7a21`。运行包与源码分开：运行包用于演示和分发，源码用于课程审查与继续开发。每个包的 `VERSION.txt` 记录实际源码提交、是否有未提交修改、构建时是否执行测试，不将跳过测试的打包写成新的全量回归。

## 接收者怎样运行

完整包为 `JianXin-Windows-x64-日期时间-提交号.zip`，附带由 Windows x64 JDK 17 生成的运行环境。右键“全部解压缩”后：

1. 服务器电脑双击 `start-server.cmd`，看到 TCP/UDP 监听信息后保持窗口开启。
2. 每位同学双击 `start-client.cmd`，默认是真实连接。服务器在本机填 `127.0.0.1:5050`，其他电脑填服务器当前 WLAN IPv4；也可自动发现。
3. 新环境没有账号、好友或群；按界面注册、申请并同意好友、创建或加入群。相同账号不可同时登录两端。
4. `start-demo.cmd` 仅预览演示界面，不作为真实消息或数据库证据。

不需要 Eclipse、Maven、Navicat 或单独的数据库服务；也不需要另装 Java（文件名带 `no-runtime` 的开发用小包除外）。包适用 Windows x64，尚不称为跨平台发行包。程序可离线启动，但两台电脑聊天仍需服务器与客户端之间局域网互通。

`app` 内为项目 JAR 与图片资源；`lib` 只收集 Maven 的运行依赖，保留第三方 JAR 内许可证；`runtime/legal` 保留 Java 模块许可说明。`sql/init.sql` 必须随包保留，服务器首次运行创建包内 `data/chat.db`，上传附件保存至相应附件目录。脚本自动切换到解压目录，不依赖当前命令行位置。详细说明在包内 `README.txt`。

公共包不包含现用数据库、账号、聊天记录、上传文件、下载文件、测试输出或开发工具缓存。若升级自己的运行库，先停服，再一起迁移数据库与对应附件目录；不要直接覆盖正在运行的目录。

## A 如何重新打包

在源码根目录的 PowerShell 执行：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/build-distribution.ps1
```

默认先执行 Maven `verify`，再复制运行依赖、应用 JAR、SQL、启动脚本和说明，以 `jlink` 生成 Java 17 环境，输出独立目录与 ZIP。需要 Windows x64 JDK 17 和 Maven；优先采用已有 `.tools` 工具，也支持设置 `JAVA_HOME` 与 Maven PATH。首次构建需要联网下载 Maven 插件/依赖，接收者运行成品包无需 Maven 下载。

`-SkipTests` 仅用于已经有相应测试证据、代码未变的打包复现，构建元数据会明确记录未执行测试。`-WithoutRuntime` 生成另需 Java 17 的小包。默认拒绝未提交改动；`-AllowDirty` 只供试包，元数据标记工作区已修改，不作为定稿交付包。

每次输出独立路径，不覆盖旧包或混入旧依赖；`SHA256SUMS.txt` 覆盖包内文件，ZIP 旁另有 `.sha256` 校验值。`outputs/packages/` 不进入 Git，避免把生成的运行环境与二进制重复存入源码仓库。

运行依赖通过 Maven 官方插件的 [copy-dependencies](https://maven.apache.org/plugins-archives/maven-dependency-plugin-3.8.1/copy-dependencies-mojo.html) 收集，配置 `includeScope=runtime`，包括编译与运行依赖，不包含 JUnit 测试依赖。该目标只在 `distribution` profile 中启用，普通构建流程不变。

## 解压验证做什么

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/test-distribution.ps1 -ArchivePath "输出的ZIP路径"
```

脚本创建独立的临时解压目录，路径含中文和空格，核对 ZIP 与包内文件哈希，检查无数据库或测试依赖。随后从外部目录检查三个 CMD 入口，并使用包内 Java、JAR、SQL 与驱动启动正式服务器入口，TCP/UDP 选择随机端口，不占用正式 5050/5051。

验证包括首次生成十二张表、通过真实 TCP 注册和登录、数据库保存密码摘要、JAR 内十张 PNG 均可解码，以及真实模式 Swing 主界面的构造与绘制。探针源文件放在 `scripts/distribution/DistributionSmoke.java`，仅编译到临时验证目录，不进入运行 ZIP；检查结束只停止本次创建的测试进程。

这些是运行包冒烟检查，不替代双机人工操作、全部功能回归或老师现场演示。已有真实聊天/断网记录继续引用，不为打包重新跑全部人工场景。B/C 拿到成品后只需补一次启动与界面检查，不重新开发接口。

本轮使用上述流程检查通过，三个 CMD 入口及中文/空格路径均正常；应用源码未修改。打包采用 `-SkipTests`，依据已有 19 项定向结果及本次独立运行包检查，未将其说成重新执行全量 JUnit。

## 与报告和截图的关系

31 页报告初稿已完成，最终截图清单见 [报告素材收集](report/final-materials.md)。正式 Word 的启动附录应在最终汇总时区分：源码通过 Eclipse/Maven 启动，运行包双击脚本启动。源码版本统计以最终选定提交为准；已有测试数字按阶段保留，不因打包而相加。
