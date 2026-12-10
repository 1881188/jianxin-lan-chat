# 团队协作与项目来源

[项目首页](../README.md) · [保留的最终分支](https://github.com/1881188/jianxin-lan-chat/tree/codex/extended-features) · [提交历史](https://github.com/1881188/jianxin-lan-chat/commits/main/)

见信是三名同学共同完成的 Java 课程项目。团队分别开展服务端、数据库业务和 Swing 客户端工作，通过功能分支整合为最终软件。

## 成员参与

| 成员 | 主要参与内容 |
|---|---|
| A，本仓库维护者 | 服务端运行、双机联调、界面问题反馈与复核、数据库查询结果核对，以及报告和汇报材料整合 |
| B | 数据库结构、仓储与事务、历史和消息接收状态保存，以及后期同机多客户端综合测试 |
| C | Swing 客户端、主题界面、会话展示及交互 |

协议、客户端与服务端对接、功能整合和回归测试由团队协作完成。开发过程中使用了 AI 辅助代码编写与调试、测试设计、界面素材制作和文档整理。

## 功能分支与集成

| 内容 | 原功能分支 | 原 PR | 公开可查看的集成提交 |
|---|---|---|---|
| 群聊客户端 | `feat/group-chat-ui` | #7 | [8293beb](https://github.com/1881188/jianxin-lan-chat/commit/8293bebad1ef8b53cebf1fe629175a370051bfdc) |
| 历史消息查询 | `feat/client-history` | #8 | [eb79414](https://github.com/1881188/jianxin-lan-chat/commit/eb794146996b1a44815ccdc5f5f188ba66713fb3) |
| 文件收发 | `feat/client-file-transfer` | #9 | [5facea3](https://github.com/1881188/jianxin-lan-chat/commit/5facea3cd44a1abfb265e7ccdfabfae3380adf39) |
| 界面、数据保存和连接恢复 | `codex/extended-features` | — | [cf26a75](https://github.com/1881188/jianxin-lan-chat/commit/cf26a75736bf6d52ead6e61a39c86d544e13fc88) |
| 课程交付 Windows 包 | `codex/extended-features` | — | [bb1f59b](https://github.com/1881188/jianxin-lan-chat/commit/bb1f59bd437dd86ef268eb8852f45d974ff20da4) |

原 PR #7、#8、#9 保留为开放状态，对应代码通过表中的集成提交进入最终版本。上述提交保留原作者、时间、父提交和合并关系。

## 联调与验证成果

| 日期 | 环境 | 完成内容 |
|---|---|---|
| 2026-09-20 | 两台 Windows 电脑、同一热点 | 在线用户、跨电脑登录和双向私聊 |
| 2026-11-08 | 双机局域网、接收端实际断开并恢复 Wi-Fi | 自动恢复身份、保留草稿、补收私聊与群消息 |
| 2026-11-19 | 同机服务端及多个客户端 | 注册、好友、备注、群组、离线通知、历史定位、附件及恢复场景 |

三人指团队人数，双机指实际联调设备数量。同机多客户端测试用于检查角色间完整业务流程。[测试结果](TESTING.md)

## 分支与交付版本

`codex/extended-features` 固定保留团队最终提交 `0e4243cf845b156315d8469b06055e9bc524cbe3` 及其可追溯历史。个人仓库的 `main` 在该提交基础上整理文档，应用代码与交付版本一致。

Windows 便携包构建于 `bb1f59bd437dd86ef268eb8852f45d974ff20da4`。[两次提交之间](https://github.com/1881188/jianxin-lan-chat/compare/bb1f59bd437dd86ef268eb8852f45d974ff20da4...0e4243cf845b156315d8469b06055e9bc524cbe3)仅新增报告说明和查询脚本。

<details>
<summary>原团队仓库与 PR 来源地址</summary>

原团队仓库保留为私有，以下地址需要原仓库访问权限。公开分支和集成提交可从本页上方直接查看。

```text
原仓库 https://github.com/YDZ-R/java-chat-system
群聊 PR https://github.com/YDZ-R/java-chat-system/pull/7
历史 PR https://github.com/YDZ-R/java-chat-system/pull/8
文件 PR https://github.com/YDZ-R/java-chat-system/pull/9
```

原 PR 的讨论页面继续保存在团队仓库中。

</details>
