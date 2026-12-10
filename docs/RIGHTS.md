# 使用与许可

[项目首页](../README.md) · [团队来源](TEAM.md)

见信为三人协作的课程项目，原作者与提交记录保留在 Git 历史中。

本项目已公开源码，暂未采用开源许可证。如需将代码用于其他项目或修改后重新发布，请先联系项目维护者确认授权。第三方依赖遵循各自的许可证。

界面中的主题背景、头像和表情包含参考素材及 AI 辅助制作的图像。第三方素材的使用范围以原始授权为准。

## 第三方组件

| 组件 | 使用位置 | 许可与来源 |
|---|---|---|
| SQLite JDBC 3.47.2.0 | 服务端访问 SQLite | [Apache License 2.0](notices/sqlite-jdbc-3.47.2.0-LICENSE.txt)、[Zentus 许可声明](notices/sqlite-jdbc-3.47.2.0-LICENSE.zentus.txt) |
| Eclipse Temurin 17.0.20.1+1 | Windows 包中的 Java 运行环境 | 随包 `runtime/legal/` 保留各模块许可；[Temurin 项目](https://adoptium.net/temurin/)、[对应 JDK 源码](https://github.com/adoptium/jdk17u/tree/79597447bd94) |
| JUnit 5 | 自动测试 | Maven 测试依赖，未随便携包分发 |

Java 运行环境由 jlink 构建，包含 GPLv2、Classpath Exception 及模块相关声明。SQLite JDBC 和 Java 的许可文件随原交付包保留。第三方组件的条款分别适用于相应组件。
