# C：见信客户端界面交接

界面分支：`feat/client-postal-ui`。服务端基线：`codex/file-transfer-integration` / `1198be2`。入口：`com.team.chat.client.ClientMain`。

## 本次界面内容

- 可操作的 Swing 邮局主题：登录、联系人、私聊、群聊、历史查询和文件传输窗口。
- 最终确认的配色、自然纸毛边衔接、指定直角、浅褶皱、狐狸与邮筒、邮票头像、紫色选中卡片和消息气泡。动态文字、输入框及按钮仍是真实控件。
- 登录左侧仅保留“见信”和“一封小小的信，连接你和我。”；聊天页狐狸采用同系暖橙纸色。
- 七个可选图片表情（一个纸城问候表情与六个纸狐表情），以及旧企鹅标记的显示兼容。私聊、群聊和历史记录共用渲染；选择表情时保留文字草稿。
- 按昵称/账号搜索、会话文字草稿、未读提示及等比缩放布局；模拟数据与真实 Socket 网关分开。
- UI、模拟数据与表情持久化测试，以及文字交接与设计记录。预览图、中间设计图和实机截图不上传。

## A、B 使用方法

获取本分支的完整源码并导入 Maven 项目，使用 JDK 17。Eclipse 的 Java Application 主类填写 `com.team.chat.client.ClientMain`，Program arguments 填 `--real`，然后连接 A 的服务器。也可按 README 中的 Maven 命令启动。

新界面与原正式网关共用入口。运行所需的 8 张图片随本分支源码提供，从 classpath 读取，不依赖 C 的磁盘路径，也不需要安装绘图工具。完整运行必须保留下方所列 `src/main/resources` 文件；预览与实机截图不包含在提交中。

不传 `--real` 是本地演示，可直接查看示例对话；演示模式不写数据库、不实际传输文件。真实登录后的内容以服务器数据为准，联系人不会固定为示例中的四个人。头像是客户端内置装饰，暂不是可上传的个人头像。不同电脑字体和系统缩放可能造成细微排版差异，推荐 Windows 下使用相同 JDK 17。

## A、B 还需要做什么

**A：** 用新客户端连接现有 `1198be2` 正式服务器；本次没有修改公共 DTO、网络协议或服务端路由。审查 C 的界面分支后，将它合入选定的下一版联调分支，让所有客户端统一版本。按原有方法准备已注册账号及固定测试群，然后组织多机验收。

**B：** 本次无新增数据库字段或 Repository 接口。联调时核对表情文本标记与普通消息一样保存，重新登录查询历史后内容一致；配合核对文件完成/拒绝/取消状态。

**共同验收：** 两台新客户端间私聊、群聊和图片表情；重新登录查看历史并加载更早；文件接受、拒绝、取消与完成；断线后提示与重新连接。收到服务端回显不代表对方已读。本地测试不代替多机验收。

## 必需运行资源

以下文件由 Java 代码直接加载，属于运行依赖，而非交接文档的配图：

- `src/main/resources/com/team/chat/client/postal/world.png`
- `src/main/resources/com/team/chat/client/postal/mailbox.png`
- `src/main/resources/com/team/chat/client/postal/reference-scene-v6.png`
- `src/main/resources/com/team/chat/client/postal/reference-fox-v5.png`
- `src/main/resources/com/team/chat/client/postal/reference-avatars-v3.png`
- `src/main/resources/com/team/chat/client/postal/reference-surfaces-v4.png`
- `src/main/resources/com/team/chat/client/stickers/fox-v1.png`
- `src/main/resources/com/team/chat/client/stickers/penguin-v1.png`

背景以外的较早版本素材不是运行依赖。当前 PNG 使用内置图像工具制作，文字提示词保留在设计记录中。

## 验证结果

上传准备阶段在 JDK 17 下执行 `mvn --batch-mode --no-transfer-progress -o verify`：234 项测试通过，0 失败、0 错误、0 跳过。覆盖真实 Socket 的注册登录、私聊/群聊、历史分页及表情标记持久化、文件收发和既有业务测试。

另将待提交的 Git 快照导出到独立目录，使用该快照重新编译打包成功；核对快照恰好包含上述 8 张运行图片，没有预览、设计图或实机截图，构建不依赖本地未提交的旧素材。

另已在实际窗口检查登录、聊天、搜索、草稿、表情，以及群聊、历史和文件窗口；检查最小窗口下提示与内容显示。详细设计记录见 [client-reference-skin.md](client-reference-skin.md)。
