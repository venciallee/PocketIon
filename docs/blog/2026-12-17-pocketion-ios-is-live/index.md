---
slug: pocketion-ios-is-live
date: 2026-12-17
readMinutes: 4
tags: Launch, iOS App Store, Open Source · MIT
author: PocketIon
title: "PocketIon for iOS Is Live on the App Store"
titleZh: "PocketIon iOS 正式上架 App Store：离开电脑，代码继续跑"
subtitle: "From a 2-week side project to App Store approval—approve commands, review diffs, and steer Antigravity right from your pocket."
subtitleZh: "从两周折腾出来的小工具到正式过审上架——手机上看进度、审 Diff、一键审批终端命令，还有离线演示模式开箱即用。"
---

<!-- lang:en -->
## It's Live

Nine days after writing our first post, **PocketIon for iOS is officially live on the App Store**—free, MIT open source, and ready to download in all non-Mainland China regions. You can grab the download link right from the [PocketIon homepage](/) or check out the source code and release notes on our GitHub repository.

Getting through first-time Apple Developer onboarding, multi-target cloud signing, and App Review took a few late nights (and one last-minute rebrand from Pocket AGY to PocketIon). Now that it's out in the wild, anyone using Antigravity on Mac or PC can keep their coding agents moving without being chained to a desk.

![PREVIEW · POCKETION FOR iOS — 26-second App Store preview: approve requests, review code diffs line by line, switch models, and manage automations and plugins on iPhone.](./assets/pocketion-demo.mp4)

## What You Can Actually Do Away From Your Desk

Most mobile developer tools feel like shrunken desktop web pages. PocketIon was built natively in Swift 6 on top of a shared Kotlin Multiplatform core so it opens fast, scrolls smoothly, and focuses strictly on the moments where your agent needs you.

### 1. Approve Commands, Review Diffs & Jump Between Repos

Start a refactor or test run on your computer, lock your screen, and walk away. Live Activities keep the current step visible in your Dynamic Island and on your Lock Screen. When your agent pauses on a terminal command, inspect it and tap **Submit** right from your phone, skim syntax-highlighted file diffs with one thumb, or switch between active repositories in your workspace.

![01 · APPROVE CODE — Inspect pending terminal commands and approve or redirect your agent inline.](./assets/01_approve.png)

![02 · CODE DIFFS — Review line-by-line additions and deletions formatted cleanly for mobile screens.](./assets/02_diff.png)

![03 · MULTI-REPO — Resume active chats across every project and host from one sidebar.](./assets/03_multi_repo.png)

### 2. Switch Models, Run Automations & Manage MCP Plugins

Need extra reasoning depth for a tricky concurrency bug, or want to check whether last night's scheduled dependency audit succeeded? Switch frontier models and thinking effort (`Low` to `Max`) mid-conversation, toggle scheduled and PR-triggered **Automations**, and control your desktop **Plugins** and MCP servers from anywhere.

![04 · AI MODELS — Switch models and tune thinking effort from Low to Max mid-session.](./assets/05_model.png)

![05 · AUTOMATIONS — Monitor nightly audits, flaky-test reports, and always-on PR triage rules.](./assets/04_automations.png)

![06 · PLUGINS & MCP — View installed desktop plugins, MCP servers, and custom agents on the go.](./assets/06_plugin.png)

## Try It in 10 Seconds (Zero Setup Required)

You don't even have to pair a computer to check out the UI. Right after installing PocketIon, tap **Get Started → Try Offline Demo** on the welcome screen to explore a full sample workspace—complete with active runs, command approvals, code diffs, automations, and plugins—with zero network activity.

When you're ready to connect your real machine, open **Antigravity → Remote Control** on your desktop and scan the QR code. PocketIon stays **100% client-only**: it runs no third-party relay servers, collects no analytics, and stores pairing credentials strictly in your iPhone's **iOS Keychain**.

## What's Coming Next

Shipping iOS v0.0.1 is just the first milestone. Right now we're focused on:

1. **Android & Apple Watch releases** — finishing final polish and signing pipelines so you can approve commands from Android phones and straight from your wrist.
2. **Even faster history & reconnects** — smoother cold opens on huge sessions and seamless recovery when switching between Wi-Fi and 5G.
3. **Personal Dev Agent** — evolving from a clean remote controller into a lightweight on-device companion that summarizes noisy diffs and turns quick voice notes into structured tasks.

If you give PocketIon a try, I'd genuinely love to hear what breaks or what you wish it did next—open an issue on GitHub, check the [Support page](https://pocketion.com/support), or drop a review on the App Store.

*Disclaimer: PocketIon is an independent, unofficial open-source (MIT) client and is not affiliated with, endorsed by, or sponsored by Google LLC.*

<!-- lang:zh-CN -->
## 正式上架了

距离发第一篇介绍文章过去 9 天，**PocketIon iOS 版终于通过苹果审核，正式上架 App Store 了**（免费、MIT 完全开源，目前已在非中国大陆地区开放下载）。直接在 [PocketIon 官网首页](/) 就能跳转 App Store 下载，也可以去 GitHub 仓库看源码和更新日志。

从申请开发者账号、配多 Target 云端签名，到中途临时从 Pocket AGY 改名成 PocketIon 再一路过审，前后折腾了好几个通宵。现在终于可以交给同样在用 Antigravity 的朋友一起用了——出门喝咖啡、坐地铁，也不用一直守在电脑前干等。

![PREVIEW · POCKETION iOS 完整预览 — 26 秒 App Store 实机预览：手机审批命令、逐行审阅 Diff、切换模型与思考深度、管理自动化与 MCP 插件。](./assets/pocketion-demo.mp4)

## 离开电脑后，用它到底能干嘛？

PocketIon 没有走网页套壳的捷径，而是用纯原生 Swift 6 + 共享 Kotlin Multiplatform 内核写的。启动快、手感轻，只保留离开电脑时真正高频的几件事：

### 1. 一键审批命令、单手看 Diff、随时切仓库

在电脑上把重构或测试任务丢给 Agent 后就可以锁屏出门。一旦 Agent 准备跑终端命令停下来等你确认，手机上点开就能看清完整命令并一键放行；想确认到底改了哪几行，点进 **Changed files** 就能看到专为小屏排版的红绿 Diff；多个项目和机器之间也能在侧边栏随时切换续聊。

![01 · 命令审批 — 随时查看进度与待执行的终端命令，手机端一键放行或纠正。](./assets/01_approve.png)

![02 · 代码 Diff — 专为手机屏幕排版的逐行增删视图，单手也能轻松 Review。](./assets/02_diff.png)

![03 · 多仓库管理 — 所有项目与运行中的会话集中在一个侧边栏里，随时接着聊。](./assets/03_multi_repo.png)

### 2. 切模型思考深度、管自动化任务、连 MCP 插件

遇到难啃的并发 Bug 想临时切更高思考深度，或者早上通勤想看看昨晚的依赖巡检跑过没有？直接在对话里切换模型和 Thinking effort（`Low` 到 `Max`），在 **Automations** 页面一键启停定时与 PR 触发的自动化任务，还能随时管理桌面端已装的 **Plugins** 和 MCP 服务。

![04 · 多模型切换 — 对话中途随时切换模型，按需调整 Low 到 Max 思考深度。](./assets/05_model.png)

![05 · 自动化任务 — 随时查看每日巡检、Flaky Test 报告与自动 PR 分诊状态。](./assets/04_automations.png)

![06 · 插件与 MCP — 手机端随时启停桌面端已安装的 MCP 服务与自定义 Agent。](./assets/06_plugin.png)

## 10 秒体验，不用先配电脑

装好之后哪怕手边没电脑，也能先逛一圈完整体验：在欢迎页点击 **Get Started → Try Offline Demo**，就会进入内置的**离线演示模式**，任务进度、命令审批、代码 Diff、Automations 和插件页全部都能点开试玩，零网络请求。

需要连接自己电脑时，在桌面端打开 **Antigravity → Remote Control** 扫一下二维码即可配对。PocketIon 坚持 **100% 纯客户端架构**：不搭任何第三方中转服务器、不做统计埋点，所有凭据仅保存在本机的 **iOS Keychain** 里。

## 接下来做什么

iOS 首个版本上架只是起点，接下来重点推进三件事：

1. **Android 与 Apple Watch 上线**：把最后几轮真机测试和发版流程收尾，尽快让 Android 手机和手表端也能一键审批。
2. **更快的长会话加载与无感重连**：继续优化超大历史会话的秒开体验，以及 Wi-Fi / 5G 切换时的稳定性。
3. **端侧 Personal Dev Agent**：一步步从「远程遥控器」进化成手机里的个人开发搭子——帮你把一堆 Diff 提炼成重点，把路上随口说的想法整理成清晰任务。

欢迎下载体验！用起来遇到任何 Bug 或有想要的交互，直接去 GitHub 提 Issue、看 [支持页](https://pocketion.com/support)，或者顺手给个 Star 和好评支持一下。

*免责声明：PocketIon 是一款独立的第三方开源（MIT）客户端，与 Google LLC 没有任何关联，亦未获得其背书或赞助。*
