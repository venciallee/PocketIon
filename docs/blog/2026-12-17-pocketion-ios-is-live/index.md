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

![DEMO · POCKETION ON iOS — 18-second hands-on walkthrough: dispatch a task, check model effort and permissions, and follow live execution right from your phone.](./assets/pocketion-demo.mp4)

## What You Can Actually Do Away From Your Desk

Most mobile developer tools feel like shrunken desktop web pages. PocketIon was built natively in Swift 6 on top of a shared Kotlin Multiplatform core so it opens fast, scrolls smoothly, and focuses strictly on the moments where your agent needs you.

### 1. Follow Progress on Dynamic Island & Approve Commands in One Tap

Start a refactor or test run on your computer, lock your screen, and walk away. Live Activities keep the current step visible in your Dynamic Island and on your Lock Screen. The moment your agent pauses to ask before running a terminal command, you can inspect the exact command and tap **Allow** right from your phone.

![FIG 01 · LIVE APPROVALS — Track task steps, test counts, and approve or steer pending terminal commands inline.](./assets/chat-approval.png)

![FIG 02 · DYNAMIC ISLAND — Glance at active agent progress and pending approvals without even opening the app.](./assets/dynamic-island.png)

### 2. Review Real Code Diffs With One Thumb

Before an agent moves on to the next step, you can open **Changed files** to inspect line-by-line additions and deletions with clean mobile syntax highlighting—no horizontal pinch-zooming required.

![FIG 03 · MOBILE DIFF REVIEW — Syntax-highlighted file diffs formatted for comfortable one-handed review on iPhone.](./assets/diff-review.png)

### 3. Switch Models, Thinking Effort, and Automations on the Go

Need extra reasoning depth for a tricky concurrency bug, or want to check whether last night's scheduled dependency audit succeeded? Switch models and thinking effort mid-conversation, or toggle scheduled and PR-triggered **Automations** directly from your phone.

![FIG 04 · MODELS & THINKING EFFORT — Switch between frontier models and tune thinking effort from Low to Max on the fly.](./assets/model-picker.png)

![FIG 05 · AUTOMATIONS HUB — Monitor nightly audits, flaky-test reports, and always-on PR triage rules from anywhere.](./assets/automations.png)

## Try It in 10 Seconds (Zero Setup Required)

You don't even have to pair a computer to check out the UI. Right after installing PocketIon, tap **Get Started → Try Offline Demo** on the welcome screen to explore a full sample workspace—complete with active runs, command approvals, code diffs, automations, and plugins—with zero network activity.

When you're ready to connect your real machine, open **Antigravity → Remote Control** on your desktop and scan the QR code. PocketIon stays **100% client-only**: it runs no third-party relay servers, collects no analytics, and stores pairing credentials strictly in your iPhone's **iOS Keychain**.

## What's Coming Next

Shipping iOS v0.0.1 is just the first milestone. Right now we're focused on:

1. **Android & Apple Watch releases** — finishing final polish and signing pipelines so you can approve commands from Android phones and straight from your wrist.
2. **Even faster history & reconnects** — smoother cold opens on huge sessions and seamless recovery when switching between Wi-Fi and 5G.
3. **Personal Dev Agent** — evolving from a clean remote controller into a lightweight on-device companion that summarizes noisy diffs and turns quick voice notes into structured tasks.

If you give PocketIon a try, I'd genuinely love to hear what breaks or what you wish it did next—open an issue on GitHub, check the [Support page](/support), or drop a review on the App Store.

*Disclaimer: PocketIon is an independent, unofficial open-source (MIT) client and is not affiliated with, endorsed by, or sponsored by Google LLC.*

<!-- lang:zh-CN -->
## 正式上架了

距离发第一篇介绍文章过去 9 天，**PocketIon iOS 版终于通过苹果审核，正式上架 App Store 了**（免费、MIT 完全开源，目前已在非中国大陆地区开放下载）。直接在 [PocketIon 官网首页](/) 就能跳转 App Store 下载，也可以去 GitHub 仓库看源码和更新日志。

从申请开发者账号、配多 Target 云端签名，到中途临时从 Pocket AGY 改名成 PocketIon 再一路过审，前后折腾了好几个通宵。现在终于可以交给同样在用 Antigravity 的朋友一起用了——出门喝咖啡、坐地铁，也不用一直守在电脑前干等。

![DEMO · POCKETION iOS 实机演示 — 18 秒快速上手：手机派活、调整模型思考深度与安全权限，并实时追踪执行时间线。](./assets/pocketion-demo.mp4)

## 离开电脑后，用它到底能干嘛？

PocketIon 没有走网页套壳的捷径，而是用纯原生 Swift 6 + 共享 Kotlin Multiplatform 内核写的。启动快、手感轻，只保留离开电脑时真正高频的几件事：

### 1. 灵动岛盯进度，终端命令一键审批

在电脑上把重构或测试任务丢给 Agent 后就可以锁屏出门。锁屏实时活动（Live Activities）和灵动岛会一直显示当前步骤；一旦 Agent 准备跑终端命令停下来等你确认，手机上点开就能看清完整命令，一键点 **Allow** 放行或直接纠正方向。

![FIG 01 · 实时任务与命令审批 — 随时查看步骤进度、测试通过数，手机端直接审批终端命令。](./assets/chat-approval.png)

![FIG 02 · 灵动岛实时活动 — 不用一直亮屏守着 App，抬眼就能看清 Agent 跑到哪一步。](./assets/dynamic-island.png)

### 2. 地铁上单手就能看清的代码 Diff

想确认 Agent 到底改了哪几行？点进 **Changed files**，增删高亮、文件列表和语法着色都按手机屏幕重新排过版，单手滑两下就能做完一轮 Code Review。

![FIG 03 · 移动端代码 Diff — 专为小屏排版的代码改动视图，红绿高亮一目了然。](./assets/diff-review.png)

### 3. 随时切模型思考深度，顺手管自动化任务

遇到难啃的并发 Bug 想临时切更高思考深度，或者早上通勤想看看昨晚的依赖巡检跑过没有？直接在对话里切换模型和 Thinking effort，或者在 **Automations** 页面一键启停定时与 PR 触发的自动化任务。

![FIG 04 · 多模型与思考深度 — 对话中途随时切换模型，按需调整 Low 到 Max 思考深度。](./assets/model-picker.png)

![FIG 05 · 自动化任务中心 — 随时查看每日巡检、Flaky Test 报告与自动 PR 分诊状态。](./assets/automations.png)

## 10 秒体验，不用先配电脑

装好之后哪怕手边没电脑，也能先逛一圈完整体验：在欢迎页点击 **Get Started → Try Offline Demo**，就会进入内置的**离线演示模式**，任务进度、命令审批、代码 Diff、Automations 和插件页全部都能点开试玩，零网络请求。

需要连接自己电脑时，在桌面端打开 **Antigravity → Remote Control** 扫一下二维码即可配对。PocketIon 坚持 **100% 纯客户端架构**：不搭任何第三方中转服务器、不做统计埋点，所有凭据仅保存在本机的 **iOS Keychain** 里。

## 接下来做什么

iOS 首个版本上架只是起点，接下来重点推进三件事：

1. **Android 与 Apple Watch 上线**：把最后几轮真机测试和发版流程收尾，尽快让 Android 手机和手表端也能一键审批。
2. **更快的长会话加载与无感重连**：继续优化超大历史会话的秒开体验，以及 Wi-Fi / 5G 切换时的稳定性。
3. **端侧 Personal Dev Agent**：一步步从「远程遥控器」进化成手机里的个人开发搭子——帮你把一堆 Diff 提炼成重点，把路上随口说的想法整理成清晰任务。

欢迎下载体验！用起来遇到任何 Bug 或有想要的交互，直接去 GitHub 提 Issue、看 [支持页](/support)，或者顺手给个 Star 和好评支持一下。

*免责声明：PocketIon 是一款独立的第三方开源（MIT）客户端，与 Google LLC 没有任何关联，亦未获得其背书或赞助。*
